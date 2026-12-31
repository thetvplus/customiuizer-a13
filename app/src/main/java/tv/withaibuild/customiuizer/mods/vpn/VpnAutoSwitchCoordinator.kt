package tv.withaibuild.customiuizer.mods.vpn

import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.NetworkDecision
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings as Settings

/** Handler-owned command lifecycle. Only a confirmed session can be stopped. */
internal class VpnAutoSwitchCoordinator(options: Settings.Options, private val backend: Backend) {
    enum class StopResult { STOPPED, NO_LONGER_OWNED, UNAVAILABLE }

    interface Backend {
        fun snapshot(): VpnAutoSwitchPolicy.Snapshot
        /** Null means the command was rejected. An asynchronous client may not have a session yet. */
        fun start(target: Settings.Target): VpnAutoSwitchPolicy.Snapshot?
        fun stop(expected: VpnAutoSwitchPolicy.Session): StopResult
    }

    var policy = VpnAutoSwitchPolicy(options)
        private set
    var status = policy.status
        private set
    val active: Boolean get() = policy.active

    fun configure(updated: Settings.Options, now: Long) {
        if (updated == policy.options) return
        if (updated.configured && policy.options.configured && updated.target == policy.options.target) {
            policy.update(updated, now)
            return
        }
        val next = policy.forOptions(updated)
        policy.owned?.let { owned ->
            // A manual disconnect can precede its updateState callback. Only our own stop permits a handoff.
            if (!updated.autoClose || backend.stop(owned) != StopResult.STOPPED) next.pauseUntilExit()
        }
        policy.relinquish()
        policy = next
    }

    /** Returns one next wake-up delay, never a polling interval. */
    fun reconcile(now: Long, network: NetworkDecision = NetworkDecision.ALLOW): Long? {
        // With both switches off, even a late connection is the user's to keep.
        if (!policy.options.enabled && !policy.options.autoClose) policy.relinquish()
        if (!active) {
            status = VpnAutoSwitchPolicy.Status.READY
            return null
        }
        var action = policy.evaluate(backend.snapshot(), now, network)
        if (action == VpnAutoSwitchPolicy.Action.START) {
            // A synchronous system start can already have failed with a runner to release.
            val started = backend.start(policy.options.target)
            if (started != null) action = policy.evaluate(started, now, network)
            else policy.startFailed()
        }
        if (action == VpnAutoSwitchPolicy.Action.STOP) {
            val owned = checkNotNull(policy.owned)
            val result = backend.stop(owned)
            val current = backend.snapshot()
            // A refusal is not a handoff. Never reclaim a session lost at the locked check.
            if (result == StopResult.UNAVAILABLE && policy.status != VpnAutoSwitchPolicy.Status.FAILED &&
                (!current.known || (!current.protected && owned.same(current.session)))) {
                policy.retryClose(now)
            } else {
                policy.relinquish()
                if (result != StopResult.STOPPED && network == NetworkDecision.EXCLUDE) policy.pauseUntilExit()
                policy.evaluate(current, now, network)
            }
        }
        status = policy.status
        return policy.nextDelay(now)
    }

    fun abandon() {
        policy.relinquish()
    }
}
