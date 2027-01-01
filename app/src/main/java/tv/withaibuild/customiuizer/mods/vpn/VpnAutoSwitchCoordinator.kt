package tv.withaibuild.customiuizer.mods.vpn

import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.Action
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.NetworkDecision
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings as Settings

/** Handler-owned command lifecycle. Only a confirmed session can be stopped. */
internal class VpnAutoSwitchCoordinator(
    options: Settings.Options,
    private val backend: Backend,
    private val watchClientStart: (() -> AutoCloseable?)? = null,
) {
    enum class StopResult { STOPPED, NO_LONGER_OWNED, UNAVAILABLE }

    interface Backend {
        fun snapshot(): VpnAutoSwitchPolicy.Snapshot
        /** Null means the command was rejected. An asynchronous client may not have a session yet. */
        fun start(target: Settings.Target): VpnAutoSwitchPolicy.Snapshot?
        fun stop(expected: VpnAutoSwitchPolicy.Session): StopResult
    }

    @Volatile var policy = VpnAutoSwitchPolicy(options)
        private set
    var status = policy.status
        private set
    val active: Boolean get() = policy.active
    private var startWatch: AutoCloseable? = null

    private fun releaseWatch() {
        startWatch?.close()
        startWatch = null
    }

    fun configure(updated: Settings.Options, now: Long) {
        if (updated == policy.options) return
        if (updated.configured && policy.options.configured && updated.target == policy.options.target) {
            if (updated.networkRules.hasSelection != policy.options.networkRules.hasSelection) {
                policy.observeRoute(NetworkDecision.WAIT)
                releaseWatch()
            }
            policy.update(updated, now)
            return
        }
        releaseWatch()
        val next = policy.forOptions(updated)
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
        if (action == Action.STOP) action = stop(now, network)
        if (action == Action.START) start(now, network)
        if (!policy.awaitingClient) releaseWatch()
        status = policy.status
        return policy.nextDelay(now)
    }

    private fun start(now: Long, network: NetworkDecision) {
        // A handoff and the original timeout can be handled in the same turn.
        releaseWatch()
        if (policy.awaitingClient && !policy.options.networkRules.hasSelection && watchClientStart != null) {
            startWatch = watchClientStart() ?: return policy.startFailed()
        }
        // A synchronous system start can already have failed with a runner to release.
        val started = backend.start(policy.options.target) ?: return policy.startFailed()
        if (policy.evaluate(started, now, network) == Action.STOP) stop(now, network)
    }

    private fun stop(now: Long, network: NetworkDecision): Action {
        val owned = checkNotNull(policy.owned)
        val result = backend.stop(owned)
        val current = backend.snapshot()
        if (result == StopResult.UNAVAILABLE && policy.status != VpnAutoSwitchPolicy.Status.FAILED &&
            (!current.known || (!current.protected && owned.same(current.session)))) {
            policy.retryClose(now)
            return Action.NONE
        }
        // Only our own successful stop can authorize starting a replacement.
        if (result != StopResult.STOPPED && (policy.retiring || network == NetworkDecision.EXCLUDE))
            policy.pauseUntilExit()
        policy.relinquish()
        return policy.evaluate(current, now, network)
    }

    fun abandon() {
        releaseWatch()
        policy.relinquish()
    }
}
