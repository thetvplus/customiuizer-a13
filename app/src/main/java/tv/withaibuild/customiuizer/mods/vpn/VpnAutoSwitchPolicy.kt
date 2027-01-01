package tv.withaibuild.customiuizer.mods.vpn

import java.lang.ref.WeakReference
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings as Settings

/** The VPN handler owns all decisions. Activity callbacks can only flag the current client request. */
internal class VpnAutoSwitchPolicy(options: Settings.Options) {
    var options = options
        private set
    data class Session(val target: Settings.Target, val token: Any) {
        fun same(other: Session?): Boolean = other != null && target == other.target && token === other.token
    }
    // After a handoff the package alone cannot identify a later session. Keep only the
    // original timeout to prevent overlapping commands, even if the same target returns.
    private class PendingStart(val until: Long, var interrupted: Boolean = false, val client: String? = null) {
        @Volatile var clientOpened = false
    }
    private class CloseRetry(val at: Long, val attempt: Int)
    enum class Connection { CONNECTING, CONNECTED, FAILED }
    data class Snapshot(
        val known: Boolean,
        val protected: Boolean = false,
        val session: Session? = null,
        val connection: Connection = Connection.CONNECTED,
    )
    enum class Action { NONE, START, STOP }
    enum class NetworkDecision { ALLOW, EXCLUDE, WAIT }
    enum class Status { READY, CONNECTING, OWNED, EXISTING, PROTECTED, PAUSED, FAILED, UNAVAILABLE, EXCLUDED, WAITING_NETWORK }
    private data class TaskKey(val id: Int, val pkg: String)
    private val tasks = HashMap<TaskKey, WeakReference<Any>>()
    private var overflow = false
    // A failed command waits for another foreground transition. Manual changes wait for all tasks to exit.
    private var blocked: Status? = null
    @Volatile private var pendingStart: PendingStart? = null
    private var idleSince: Long? = null
    private var closeRetry: CloseRetry? = null
    var owned: Session? = null
        private set
    var retiring = false
        private set
    var status = Status.READY
        private set
    val hasTasks: Boolean get() = tasks.isNotEmpty()
    val awaitingClient: Boolean get() = options.target.kind == "app" && pendingStart?.interrupted == false
    val active: Boolean get() = hasTasks || overflow || owned != null || pendingStart != null

    fun forOptions(updated: Settings.Options): VpnAutoSwitchPolicy = VpnAutoSwitchPolicy(updated).also { next ->
        pendingStart?.let { next.pendingStart = PendingStart(it.until, interrupted = true) }
        if (options.configured && updated.configured) {
            tasks.forEach { (key, owner) -> if (key.pkg in updated.apps) next.tasks[key] = owner }
            next.overflow = overflow
            if (blocked == Status.PAUSED) next.pauseUntilExit()
        }
        // A replacement must finish closing the original session with its remaining retry budget.
        if (owned != null) {
            if (updated.autoClose) {
                next.owned = owned
                next.retiring = true
                next.closeRetry = closeRetry
            } else next.pauseUntilExit()
        }
    }

    fun pauseUntilExit() {
        if (hasTasks) blocked = Status.PAUSED
    }

    fun observeRoute(network: NetworkDecision) {
        if (network != NetworkDecision.ALLOW) pendingStart?.interrupted = true
    }

    fun update(updated: Settings.Options, now: Long) {
        require(updated.configured && updated.target == options.target)
        val rearmed = !options.autoClose && updated.autoClose
        if (!updated.autoClose) {
            closeRetry = null
            if (retiring) {
                relinquish()
                pauseUntilExit()
            }
        }
        options = updated
        tasks.entries.removeIf { it.key.pkg !in updated.apps }
        if (tasks.isEmpty()) {
            blocked = null
            if (idleSince == null || rearmed) idleSince = now
        }
    }

    private val idleCloseAt: Long? get() =
        if (owned != null && !hasTasks && !overflow && options.autoClose) idleSince?.plus(options.closeDelayMs) else null

    val deadline: Long get() = pendingStart?.until ?: closeRetry?.at ?: idleCloseAt ?: 0L

    fun nextDelay(now: Long): Long? = deadline.takeIf { it > now }?.minus(now)

    private fun closeDue(now: Long, network: NetworkDecision): Boolean =
        if (retiring || network == NetworkDecision.EXCLUDE) options.autoClose else idleCloseAt?.let { now >= it } == true

    fun retryClose(now: Long) {
        status = Status.UNAVAILABLE
        val retry = closeRetry
        if (retry != null && now < retry.at) return
        // Reads and stop attempts share one budget. Every retry starts with a fresh snapshot.
        val attempts = retry?.attempt ?: 0
        if (attempts == 3) {
            relinquish()
            pauseUntilExit()
        } else closeRetry = CloseRetry(now + (1_000L shl attempts), attempts + 1)
    }

    // Mark this request immediately. A VPN snapshot may already be queued ahead of the next check.
    fun clientResumed(pkg: String): Boolean {
        val start = pendingStart ?: return false
        if (pkg != start.client || start.clientOpened) return false
        start.clientOpened = true
        return true
    }

    fun resumed(pkg: String, user: Int, taskId: Int, taskOwner: Any): Boolean {
        if (!options.configured || user != 0 || taskId < 0 || pkg !in options.apps) return false
        val key = TaskKey(taskId, pkg)
        val retry = blocked == Status.FAILED || blocked == Status.UNAVAILABLE
        if (retry) blocked = null
        if (tasks[key]?.get() === taskOwner) return retry ||
            (blocked == null && (status == Status.UNAVAILABLE || status == Status.WAITING_NETWORK))
        tasks.entries.removeIf { it.key.id == taskId && it.value.get() !== taskOwner }
        if (tasks.size >= Settings.MAX_TASKS && key !in tasks) {
            // Unknown live tasks must never cause a premature automatic disconnect.
            overflow = true
            return false
        }
        tasks[key] = WeakReference(taskOwner)
        // Only evaluate() knows whether an exclusion still requires the same disconnect.
        idleSince = null
        return true
    }

    fun removed(taskId: Int, user: Int, now: Long, taskOwner: Any? = null): Boolean {
        if (user != 0 || !tasks.entries.removeIf { it.key.id == taskId && (taskOwner == null || it.value.get() === taskOwner) }) return false
        if (tasks.isEmpty()) {
            blocked = null
            idleSince = now
        }
        return true
    }

    fun evaluate(snapshot: Snapshot, now: Long, network: NetworkDecision = NetworkDecision.ALLOW): Action {
        if (overflow && !hasTasks) {
            // Extra tasks cannot be tracked safely. Leave the connection alone and release
            // the monitor once the last known task disappears.
            overflow = false
            relinquish()
            status = Status.PAUSED
            return Action.NONE
        }
        val start = pendingStart
        if (start?.clientOpened == true) {
            // Consume the event once so a new task after exit can retry at the original deadline.
            start.clientOpened = false
            start.interrupted = true
            pauseUntilExit()
        }
        observeRoute(network)
        if (!snapshot.known) {
            status = Status.UNAVAILABLE
            if (owned != null) {
                if (closeDue(now, network)) retryClose(now) else closeRetry = null
            } else if (start != null && now >= start.until) {
                if (start.interrupted) pendingStart = null else startFailed()
            } else if (hasTasks && start == null && blocked == null) {
                // An unknown first read may hide a manual connection. A later disconnect is not a trigger.
                blocked = Status.UNAVAILABLE
            }
            return Action.NONE
        }
        if (snapshot.protected) {
            relinquish()
            pauseUntilExit()
            status = Status.PROTECTED
            return Action.NONE
        }
        if (owned != null && !owned!!.same(snapshot.session)) {
            relinquish()
            pauseUntilExit()
        }
        val systemFailure = snapshot.connection == Connection.FAILED && options.target.kind == "system"
        if (start != null) {
            if (snapshot.session != null) {
                if (!start.interrupted && now <= start.until && snapshot.session.target == options.target) owned = snapshot.session
                else pauseUntilExit()
                pendingStart = null
            } else if (start.interrupted) {
                // A stale FAILED state cannot resolve a previous client's start after a handoff.
                if (now >= start.until) pendingStart = null
            } else if (now >= start.until || systemFailure) {
                startFailed()
                return Action.NONE
            }
        }
        if (owned != null) {
            // IKEv2 can publish FAILED and shut down its executor while mVpnRunner is still set.
            if (systemFailure && !retiring) {
                startFailed()
                return Action.STOP
            }
            if (closeDue(now, network)) {
                if (closeRetry?.let { now < it.at } == true) {
                    status = Status.UNAVAILABLE
                    return Action.NONE
                }
                status = if (network == NetworkDecision.EXCLUDE) Status.EXCLUDED else Status.READY
                return Action.STOP
            }
            closeRetry = null
            status = if (snapshot.connection == Connection.CONNECTED) Status.OWNED else Status.CONNECTING
            return Action.NONE
        }
        if (tasks.isEmpty() && !overflow) {
            status = if (pendingStart != null) Status.CONNECTING else Status.READY
            return Action.NONE
        }
        if (snapshot.session != null) {
            blocked = Status.PAUSED
            status = if (snapshot.connection == Connection.FAILED) Status.FAILED else Status.EXISTING
            return Action.NONE
        }
        blocked?.let { status = it; return Action.NONE }
        if (overflow) { status = Status.PAUSED; return Action.NONE }
        if (!options.configured) { status = Status.UNAVAILABLE; return Action.NONE }
        // Keep the triggering tasks. A network handoff can resume them without a new Activity transition.
        if (network != NetworkDecision.ALLOW) {
            status = if (network == NetworkDecision.EXCLUDE) Status.EXCLUDED else Status.WAITING_NETWORK
            return Action.NONE
        }
        status = Status.CONNECTING
        if (pendingStart != null) return Action.NONE
        val target = options.target
        pendingStart = PendingStart(now + Settings.START_TIMEOUT, client = target.id.takeIf { target.kind == "app" })
        return Action.START
    }

    fun startFailed() {
        pendingStart = null
        if (hasTasks) blocked = Status.FAILED
        status = Status.FAILED
    }
    fun relinquish() {
        owned = null
        retiring = false
        pendingStart = null
        closeRetry = null
    }
}
