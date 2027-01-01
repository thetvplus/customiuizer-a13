package tv.withaibuild.customiuizer.mods.vpn

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.os.Handler
import android.os.SystemClock
import io.github.libxposed.api.XposedInterface
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.installHookGroup
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.NetworkDecision
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings as Settings
import java.util.concurrent.atomic.AtomicBoolean

/** Observe primary-user task transitions. Run VPN work on VpnManagerService's own handler. */
internal class VpnAutoSwitchHooks {
    @Volatile private var options: Settings.Options? = null
    @Volatile private var runtime: Runtime? = null
    @Volatile var status = "UNAVAILABLE"
        private set

    private lateinit var backend: VpnAutoSwitchAccess
    private lateinit var handler: Handler

    internal fun refreshNetwork(reply: Runnable): Boolean = runtime?.refreshNetwork(reply) == true

    fun install(loader: ClassLoader) {
        val activity = XposedHelpers.findClass("com.android.server.wm.ActivityRecord", loader)
        val state = XposedHelpers.findClass("com.android.server.wm.ActivityRecord\$State", loader)
        val task = XposedHelpers.findClass("com.android.server.wm.Task", loader)
        val vpn = XposedHelpers.findClass("com.android.server.connectivity.Vpn", loader)
        val resumed = checkNotNull(state.enumConstants) { "ActivityRecord.State is not an enum" }
            .singleOrNull { (it as Enum<*>).name == "RESUMED" }
            ?: error("ActivityRecord.State is missing RESUMED")
        val pkgField = VpnAutoSwitchAccess.field(activity, "packageName")
        val userField = VpnAutoSwitchAccess.field(activity, "mUserId")
        val activityState = VpnAutoSwitchAccess.field(activity, "mState")
        val taskId = VpnAutoSwitchAccess.field(task, "mTaskId")
        val taskUser = VpnAutoSwitchAccess.field(task, "mUserId")
        val vpnUser = VpnAutoSwitchAccess.field(vpn, "mUserId")
        val getTask = activity.getDeclaredMethod("getTask").apply { isAccessible = true }
        val resumeMethod = activity.getDeclaredMethod("setState", state, String::class.java).apply { isAccessible = true }
        val removeMethod = task.getDeclaredMethod("removedFromRecents").apply { isAccessible = true }
        val updateMethod = vpn.getDeclaredMethod("updateState", XposedHelpers.findClass("android.net.NetworkInfo\$DetailedState", loader), String::class.java)
            .apply { isAccessible = true }
        val manager = XposedHelpers.findClass("com.android.server.VpnManagerService", loader)
        val contextField = VpnAutoSwitchAccess.field(manager, "mContext")
        val ready = manager.getDeclaredMethod("systemReady")
        val serviceHandler = VpnAutoSwitchAccess.field(manager, "mHandler")
        installHookGroup(listOf(
            resumeMethod to object : MethodHook() {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val config = options
                    if (config?.configured != true || chain.getArg(0) !== resumed) return chain.proceed()
                    val record = chain.thisObject ?: return chain.proceed()
                    // setState also runs when already RESUMED. Retry only on a real transition.
                    val pkg = ModuleHelper.guarded<String?>(null) {
                        val name = pkgField.get(record) as? String
                        if (name != null && (name in config.apps || config.target.isClient(name)) && userField.getInt(record) == 0 &&
                            activityState.get(record) !== resumed) name else null
                    }
                    val result = chain.proceed()
                    if (pkg != null) ModuleHelper.guarded {
                        if (activityState.get(record) !== resumed) return@guarded
                        val nativeTask = getTask.invoke(record) ?: return@guarded
                        val id = taskId.getInt(nativeTask)
                        if (id < 0 || taskUser.getInt(nativeTask) != 0) return@guarded
                        if (config.target.isClient(pkg)) {
                            val owner = runtime ?: return@guarded
                            if (owner.policy.clientResumed(pkg)) owner.signal()
                            return@guarded
                        }
                        handler.post { ModuleHelper.guarded("VPN.resume") resume@{
                            val latest = options ?: return@resume
                            if (!latest.acceptsResumeFrom(config, pkg)) return@resume
                            current(latest)?.let {
                                if (it.policy.resumed(pkg, 0, id, nativeTask)) it.check()
                            }
                        } }
                    }
                    return result
                }
            },
            removeMethod to object : MethodHook() {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val result = chain.proceed()
                    if (options?.configured != true) return result
                    ModuleHelper.guarded {
                        val removed = chain.thisObject ?: return@guarded
                        if (taskUser.getInt(removed) != 0) return@guarded
                        val id = taskId.getInt(removed)
                        handler.post { ModuleHelper.guarded {
                            runtime?.let {
                                if (it.policy.removed(id, 0, SystemClock.elapsedRealtime(), removed)) it.check()
                            }
                        } }
                    }
                    return result
                }
            },
            updateMethod to object : MethodHook() {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val result = chain.proceed()
                    val value = runtime ?: return result
                    ModuleHelper.guarded {
                        if (vpnUser.getInt(chain.thisObject) == 0) value.signal()
                    }
                    return result
                }
            },
            ready to object : MethodHook() {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val result = chain.proceed()
                    ModuleHelper.guarded("VPN.systemReady") {
                        val service = chain.thisObject ?: return@guarded
                        val context = contextField.get(service) as Context
                        val worker = serviceHandler.get(service) as Handler
                        worker.post { ModuleHelper.guarded("VPN.attach") {
                            if (options == null) attach(context, service, loader, worker)
                        } }
                    }
                    return result
                }
            }
        ))
    }

    // Attach to the actual service only after systemReady has succeeded. The options
    // snapshot is published last so a foreground event never sees a partial backend.
    private fun attach(context: Context, service: Any, loader: ClassLoader, handler: Handler) {
        this.handler = handler
        backend = VpnAutoSwitchAccess(context, service, loader)
        val queued = AtomicBoolean()
        fun reload() {
            val updated = Settings.Options.read(MainModule.mPrefs)
            if (updated == options) return
            options = updated
            runtime?.check(updated)
            if (runtime == null) status = if (updated.enabled) "READY" else "DISABLED"
        }
        ModuleHelper.observePreferenceChange("vpnAutoSettings") { key ->
            if ((key == null || key.startsWith(Settings.STORAGE)) && queued.compareAndSet(false, true)) {
                if (!handler.post {
                    queued.set(false)
                    ModuleHelper.guarded("VPN.reload") { reload() }
                }) queued.set(false)
            }
        }
        reload()
        VpnAutoSwitchBridge.install(context, handler, backend, this)
    }

    private fun current(config: Settings.Options): Runtime? {
        if (options !== config || !config.configured) return null
        runtime?.let { return it }
        return Runtime(config).also {
            it.start()
            runtime = it
        }
    }

    private inner class Runtime(config: Settings.Options) {
        private val context get() = backend.context
        private val coordinator = VpnAutoSwitchCoordinator(config, backend) {
            ModuleHelper.guarded(null) { newMonitor().watchHandoffs() }
        }
        val policy: VpnAutoSwitchPolicy get() = coordinator.policy
        private var networks: VpnNetworkMonitor? = null
        private val currentUser = ActivityManager::class.java.getDeclaredMethod("getCurrentUser")
        @Volatile private var closed = false
        private val queued = AtomicBoolean()
        private val reconcile = Runnable { ModuleHelper.guarded {
            queued.set(false)
            check()
        } }
        private var scheduledDeadline = 0L
        private val timer = Runnable { ModuleHelper.guarded {
            scheduledDeadline = 0L
            check()
        } }
        private val userSwitch = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = ModuleHelper.guarded {
                if (intent.action == "android.intent.action.USER_SWITCHED") {
                    handler.post { ModuleHelper.guarded { close() } }
                }
            }
        }

        private val locationChanged = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = ModuleHelper.guarded {
                if (intent.action == LocationManager.MODE_CHANGED_ACTION) handler.post { ModuleHelper.guarded {
                    if (!closed && networks?.retryRedactedWifi() == true) check()
                } }
            }
        }
        private var watchingLocation = false

        fun start() {
            check(ModuleHelper.registerModuleReceiver(context, "vpnAutoUserSwitch", userSwitch,
                IntentFilter("android.intent.action.USER_SWITCHED"),
                Context.RECEIVER_NOT_EXPORTED))
        }

        fun refreshNetwork(reply: Runnable): Boolean {
            if (networks?.retryRedactedWifi() == true) check()
            // An owned VPN can still be disconnected by the first unredacted Wi-Fi callback.
            return !closed && networks?.awaitInitialIdentity(reply) == true
        }

        private fun newMonitor() = VpnNetworkMonitor(context, handler) { decision ->
            // WAIT or EXCLUDE can be superseded before the queued check runs.
            policy.observeRoute(decision)
            signal()
        }

        private fun releaseNetworks() {
            networks?.close()
            networks = null
            if (watchingLocation) ModuleHelper.unregisterModuleReceiver("vpnAutoLocation")
            watchingLocation = false
        }

        private fun needsRules() = policy.options.configured && policy.active &&
            (policy.hasTasks || policy.options.autoClose || policy.awaitingClient)

        private fun networkDecision(): NetworkDecision {
            val rules = policy.options.networkRules
            val fixed = if (needsRules()) rules.fixedDecision() else NetworkDecision.ALLOW
            if (fixed != null) {
                releaseNetworks()
                return fixed
            }
            val needsIdentity = rules.needsIdentity
            if (watchingLocation != needsIdentity) {
                if (!needsIdentity) ModuleHelper.unregisterModuleReceiver("vpnAutoLocation")
                watchingLocation = needsIdentity && ModuleHelper.registerModuleReceiver(context, "vpnAutoLocation",
                    locationChanged, IntentFilter(LocationManager.MODE_CHANGED_ACTION), Context.RECEIVER_NOT_EXPORTED)
            }
            return ModuleHelper.guarded(NetworkDecision.WAIT) {
                val monitor = networks ?: newMonitor().also { networks = it }
                monitor.decision(rules)
            }
        }

        fun signal() {
            if (!closed && queued.compareAndSet(false, true) && !handler.post(reconcile)) queued.set(false)
        }

        fun check(updated: Settings.Options? = null) {
            if (closed) return
            if (!ModuleHelper.guarded(false) { currentUser.invoke(null) == 0 }) {
                close()
                status = "UNAVAILABLE"
                return
            }
            val startedAt = SystemClock.elapsedRealtime()
            if (updated != null) coordinator.configure(updated, startedAt)
            val next = coordinator.reconcile(startedAt, networkDecision())
            status = coordinator.status.name
            if (!coordinator.active) return close()
            if (!needsRules()) releaseNetworks()
            val deadline = next?.plus(startedAt) ?: 0L
            if (scheduledDeadline == deadline) return
            handler.removeCallbacks(timer)
            scheduledDeadline = deadline
            if (next != null) handler.postDelayed(timer, (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        }

        private fun close() {
            if (closed) return
            closed = true
            if (runtime === this) runtime = null
            handler.removeCallbacks(reconcile)
            handler.removeCallbacks(timer)
            coordinator.abandon()
            releaseNetworks()
            ModuleHelper.unregisterModuleReceiver("vpnAutoUserSwitch")
        }
    }
}
