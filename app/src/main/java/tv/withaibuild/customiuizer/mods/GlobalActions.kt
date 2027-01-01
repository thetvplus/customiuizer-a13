package tv.withaibuild.customiuizer.mods

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.Instrumentation
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.hardware.input.InputManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.os.VibratorManager
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.MiuiMultiWindowUtils
import android.view.Display
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageView
import android.widget.Toast
import io.github.libxposed.api.XposedModuleInterface
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import miui.app.MiuiFreeFormManager
import miui.process.ForegroundInfo
import miui.process.ProcessManager
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.callStaticMethod
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findClass
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findClassIfExists
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findMethodExact
import tv.withaibuild.customiuizer.utils.HookUtils
import java.lang.System.currentTimeMillis
import java.lang.reflect.Modifier
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object GlobalActions {
    internal const val MODULE_PERMISSION = HookUtils.modulePkg + ".permission.MODULE_ACTION"
    internal const val STATUS_BAR_PERMISSION = "android.permission.STATUS_BAR"

    private val mMainHandler by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        Handler(Looper.getMainLooper())
    }

    const val ACTION_PREFIX: String = "tv.withaibuild.customiuizer.mods.action."
    internal const val PREVIEW_ACTIVITY = ACTION_PREFIX + "PreviewActivity"
    const val EVENT_PREFIX: String = "tv.withaibuild.customiuizer.mods.event."

    // Result codes for ordered broadcasts. RESULT_FIRST_USER (1) is used as the sentinel
    // for "no one claimed/handled this action".
    const val ACTION_UNHANDLED: Int = Activity.RESULT_FIRST_USER
    const val ACTION_HANDLED: Int = Activity.RESULT_FIRST_USER + 1

    @JvmStatic
    @JvmOverloads
    fun handleAction(context: Context?, key: String?, skipLock: Boolean = false): Boolean {
        return handleAction(context, key, skipLock, null)
    }

    @JvmStatic
    fun handleAction(context: Context?, key: String?, skipLock: Boolean, bundle: Bundle?): Boolean {
        if (context == null || key.isNullOrEmpty()) return false
        val action = MainModule.mPrefs.getInt(key + "_action", 1)
        if (action <= 1) return false
        if (action >= 85 && action <= 88) {
            if (isMediaActionsAllowed(context))
                sendDownUpKeyEvent(context, action, false)
            return true
        }
        return when (action) {
            2 -> commonSendAction(context, "ExpandNotifications")
            3 -> commonSendAction(context, "ExpandSettings")
            4 -> commonSendAction(context, "LockDevice")
            5 -> commonSendAction(context, "GoToSleep")
            6 -> commonSendAction(context, "TakeScreenshot")
            7 -> commonSendAction(context, "OpenRecents")
            8 -> launchAppIntent(context, key, skipLock)
            9 -> launchShortcutIntent(context, key, skipLock)
            10 -> toggleThis(context, MainModule.mPrefs.getInt(key + "_toggle", 0))
            11 -> commonSendAction(context, "SwitchToPrevApp")
            12 -> commonSendAction(context, "OpenPowerMenu")
            13 -> commonSendAction(context, "ClearMemory")
            14 -> commonSendAction(context, "ToggleColorInversion")
            15 -> commonSendAction(context, "GoBack")
            16 -> commonSendAction(context, "SimulateMenu")
            17 -> commonSendAction(context, "OpenVolumeDialog")
            18 -> commonSendAction(context, "VolumeUp")
            19 -> commonSendAction(context, "VolumeDown")
            20 -> launchActivityIntent(context, key, skipLock)
            21 -> commonSendAction(context, "SwitchKeyboard")
            22 -> commonSendAction(context, "SwitchOneHanded")
            23 -> commonSendAction(context, "ClearNotifications")
            24 -> commonSendAction(context, "ForceClose")
            25 -> commonSendAction(context, "ScrollToTop")
            26 -> showSidebar(context, bundle)
            27 -> commonSendAction(context, "FloatingWindow")
            28 -> commonSendAction(context, "PinningWindow")
            else -> false
        }
    }

    internal fun toggleName(resources: Resources, value: Int): String? {
        val index = resources.getIntArray(R.array.global_toggles_val).indexOf(value)
        if (index < 0) return null
        return resources.getStringArray(R.array.global_toggles).getOrNull(index)
    }

    @JvmStatic
    fun getActionResId(action: Int): Int {
        return when (action) {
            0, 1 -> R.string.notselected
            2 -> R.string.array_global_actions_notif
            3 -> R.string.array_global_actions_eqs
            4 -> R.string.array_global_actions_lock
            5 -> R.string.array_global_actions_sleep
            6 -> R.string.array_global_actions_screenshot
            7 -> R.string.array_global_actions_recents
            11 -> R.string.array_global_actions_back
            12 -> R.string.array_global_actions_powermenu_short
            13 -> R.string.array_global_actions_clearmemory
            14 -> R.string.array_global_actions_invertcolors
            15 -> R.string.array_global_actions_goback
            16 -> R.string.array_global_actions_menu
            17 -> R.string.array_global_actions_volume
            18 -> R.string.array_global_actions_volume_up
            19 -> R.string.array_global_actions_volume_down
            21 -> R.string.array_global_actions_switchkeyboard
            22 -> R.string.array_global_actions_onehanded_left
            23 -> R.string.array_global_actions_clear_notifs
            24 -> R.string.array_global_actions_forceclose
            25 -> R.string.array_global_actions_scrolltotop
            26 -> R.string.array_global_actions_expandsidebar
            27 -> R.string.array_global_actions_floatingwindow
            28 -> R.string.array_global_actions_pinningwindow
            else -> 0
        }
    }

    /**
     * Performs the soft reboot and reports the outcome via the ordered broadcast's
     * result code. Must not depend on the settings process LSPosed bind state.
     *
     * [pm] is the PowerManager instance from which the hidden `mService` field is read.
     */
    @JvmStatic
    fun performFastReboot(receiver: BroadcastReceiver, pm: Any?) {
        performFastReboot(pm, receiver.isOrderedBroadcast, { code -> receiver.resultCode = code })
    }

    @JvmStatic
    internal fun performFastReboot(pm: Any?, isOrdered: Boolean, setResultCode: (Int) -> Unit) {
        val mService = try {
            XposedHelpers.getObjectField(pm, "mService")
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            if (isOrdered) setResultCode(ACTION_UNHANDLED)
            XposedHelpers.log(t)
            return
        }
        if (mService == null) {
            if (isOrdered) setResultCode(ACTION_UNHANDLED)
            return
        }
        if (isOrdered) setResultCode(ACTION_HANDLED)
        try {
            XposedHelpers.callMethod(mService, "reboot", false, null, false)
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            if (isOrdered) setResultCode(ACTION_UNHANDLED)
            XposedHelpers.log(t)
        }
    }

    internal const val SYSTEM_UI_RESTART_TIME = "systemui_restart_time"

    private class RestartReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            ModuleHelper.guarded("GlobalActions.restart") {
                when (intent.action) {
                    ACTION_PREFIX + "RestartSystemUI" -> {
                        // A restart requested from Settings must apply the new preferences immediately.
                        ModuleHelper.guarded("Clear SystemUI restart guard") {
                            Settings.System.putLong(context.contentResolver, SYSTEM_UI_RESTART_TIME, 0L)
                        }
                        Process.killProcess(Process.myPid())
                    }
                    ACTION_PREFIX + "FastReboot" -> {
                        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@guarded
                        performFastReboot(this, pm)
                    }
                    ACTION_PREFIX + "RestartLauncher", ACTION_PREFIX + "RestartSecurityCenter" -> {
                        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return@guarded
                        val pkg = if (intent.action == ACTION_PREFIX + "RestartLauncher") {
                            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                                .resolveActivity(context.packageManager)?.packageName
                            if (home == "com.mi.android.globallauncher") home else "com.miui.home"
                        } else "com.miui.securitycenter"
                        XposedHelpers.callMethod(am, "forceStopPackage", pkg)
                    }
                }
            }
        }
    }

    private fun expandPanel(context: Context, method: String) {
        val token = Binder.clearCallingIdentity()
        try {
            XposedHelpers.callMethod(context.getSystemService("statusbar"), method)
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    private class StatusBarReceiver(private val mStatusBar: Any) : BroadcastReceiver() {
        private val injectInputEvent by lazy {
            InputManager::class.java.getDeclaredMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        }

        @SuppressLint("WrongConstant")
        override fun onReceive(context: Context, intent: Intent) {
            try {
                if (!ModuleHelper.isCurrentModuleReceiver(UI_ACTIONS, this)) return
                val action = intent.action ?: return

                when (action) {
                    ACTION_PREFIX + "ClearNotifications" -> {
                        val nms = callStaticMethod(NotificationManager::class.java, "getService")
                        XposedHelpers.callMethod(nms, "cancelAllNotifications", null, 0)
                    }
                    ACTION_PREFIX + "ClearMemory" -> {
                        val clearIntent = Intent("com.android.systemui.taskmanager.Clear")
                        clearIntent.putExtra("show_toast", true)
                        context.sendBroadcast(clearIntent)
                    }
                    ACTION_PREFIX + "FloatingWindow" ->
                        try {
                            MiuiMultiWindowUtils.startSmallFreeform(context)
                        } catch (err: Throwable) {
                            RuntimeFatality.throwIfFatal(err)
                            XposedHelpers.log(err)
                        }
                    ACTION_PREFIX + "PinningWindow" ->
                        try {
                            val topPackage = ProcessManager.getForegroundInfo()?.mForegroundPackageName ?: return
                            if (topPackage == "com.miui.home" || topPackage == "com.mi.android.globallauncher") return

                            val activityTaskManagerCls = findClassIfExists("android.app.ActivityTaskManager", context.classLoader)
                            val activityTaskManager = callStaticMethod(activityTaskManagerCls, "getService")
                            // The pin gesture targets the default display. The receiver may have no UI display.
                            val displayId = Display.DEFAULT_DISPLAY
                            val rootTaskInfos = XposedHelpers.callMethod(activityTaskManager, "getAllRootTaskInfosOnDisplay", displayId) as? List<*>
                            val freeFormCount = MiuiFreeFormManager.getAllFreeFormStackInfosOnDisplay(displayId)?.size ?: 0
                            if (freeFormCount >= 2) return

                            val ao = MiuiMultiWindowUtils.getActivityOptions(context, "com.android.mms", true, false)
                            rootTaskInfos?.forEach { rootTaskInfo ->
                                val conf = XposedHelpers.getObjectField(rootTaskInfo, "configuration")
                                val windowConfiguration = XposedHelpers.getObjectField(conf, "windowConfiguration")
                                val wmode = XposedHelpers.getIntField(windowConfiguration, "mWindowingMode")
                                val mActivityType = XposedHelpers.getIntField(windowConfiguration, "mActivityType")
                                if (wmode < 2 && mActivityType < 2) {
                                    val taskId = XposedHelpers.getIntField(rootTaskInfo, "taskId")
                                    XposedHelpers.callMethod(activityTaskManager, "startActivityFromRecents", taskId, ao.toBundle())
                                    mMainHandler.postDelayed({
                                        ModuleHelper.guarded("GlobalActions.pinWindow") {
                                            val input = context.getSystemService(InputManager::class.java) ?: return@guarded
                                            val now = SystemClock.uptimeMillis()
                                            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_HOME, 0, 0, -1, 0)
                                            injectInputEvent.invoke(input, down, 0)
                                            injectInputEvent.invoke(input, KeyEvent.changeAction(down, KeyEvent.ACTION_UP), 0)
                                        }
                                    }, 120)
                                    return
                                }
                            }
                        } catch (err: Throwable) {
                            RuntimeFatality.throwIfFatal(err)
                            XposedHelpers.log(err)
                        }
                    ACTION_PREFIX + "SwitchOneHanded" -> {
                        Settings.Secure.putInt(context.contentResolver, "one_handed_mode_activated", 1)
                        return
                    }
                    ACTION_PREFIX + "ScrollToTop" ->
                        mMainHandler.postDelayed({
                            ModuleHelper.guarded("GlobalActions.scrollToTop") {
                                val input = context.getSystemService(InputManager::class.java) ?: return@guarded
                                val down = SystemClock.uptimeMillis()
                                fun send(action: Int, time: Long, y: Float, mode: Int) {
                                    val event = MotionEvent.obtain(down, time, action, 500f, y, 0)
                                    try {
                                        event.source = InputDevice.SOURCE_TOUCHSCREEN
                                        injectInputEvent.invoke(input, event, mode)
                                    } finally {
                                        event.recycle()
                                    }
                                }
                                send(MotionEvent.ACTION_DOWN, down, 500f, 1)
                                send(MotionEvent.ACTION_MOVE, down + 25, 240000f, 2)
                                send(MotionEvent.ACTION_UP, down + 25, 240000f, 2)
                            }
                        }, 100L)

                    ACTION_PREFIX + "ExpandNotifications" -> try {
                        val mNotificationPanel = XposedHelpers.getObjectField(mStatusBar, "mNotificationPanel")
                        val mPanelExpanded = XposedHelpers.getBooleanField(mNotificationPanel, "mPanelExpanded")
                        val mQsExpanded = XposedHelpers.getBooleanField(mNotificationPanel, "mQsExpanded")
                        val expandOnly = intent.getBooleanExtra("expand_only", false)
                        if (mPanelExpanded) {
                            if (!expandOnly) {
                                if (mQsExpanded)
                                    XposedHelpers.callMethod(mStatusBar, "closeQs")
                                else
                                    XposedHelpers.callMethod(mStatusBar, "animateCollapsePanels")
                            }
                        } else {
                            XposedHelpers.callMethod(mStatusBar, "animateExpandNotificationsPanel")
                        }
                    } catch (t: Throwable) {
                        RuntimeFatality.throwIfFatal(t)
                        expandPanel(context, "expandNotificationsPanel")
                    }

                    ACTION_PREFIX + "ExpandSettings" -> try {
                        val forceExpand = intent.getBooleanExtra("forceExpand", false)
                        val mControlCenterController = XposedHelpers.getObjectField(mStatusBar, "mControlCenterController")
                        val isUseControlCenter = XposedHelpers.callMethod(mControlCenterController, "isUseControlCenter") as? Boolean ?: false
                        if (isUseControlCenter) {
                            val isCollapsed = XposedHelpers.callMethod(mControlCenterController, "isCollapsed") as? Boolean ?: false
                            if (forceExpand || isCollapsed)
                                XposedHelpers.callMethod(mControlCenterController, "openPanel")
                            else
                                XposedHelpers.callMethod(mControlCenterController, "collapseControlCenter", true)
                            return
                        }

                        val mNotificationPanel = XposedHelpers.getObjectField(mStatusBar, "mNotificationPanelViewController")
                        val mPanelExpanded = XposedHelpers.getBooleanField(mNotificationPanel, "mPanelExpanded")
                        val mQsExpanded = XposedHelpers.getBooleanField(mNotificationPanel, "mQsExpanded")
                        if (!forceExpand && mPanelExpanded) {
                            if (mQsExpanded)
                                XposedHelpers.callMethod(mStatusBar, "animateCollapsePanels", 0, false)
                            else
                                XposedHelpers.callMethod(mNotificationPanel, "setQsExpanded", true)
                        } else {
                            XposedHelpers.callMethod(mStatusBar, "animateExpandSettingsPanel", null)
                        }
                    } catch (t: Throwable) {
                        RuntimeFatality.throwIfFatal(t)
                        expandPanel(context, "expandSettingsPanel")
                    }

                    ACTION_PREFIX + "OpenRecents" -> {
                        val recentIntent = Intent("SYSTEM_ACTION_RECENTS")
                        recentIntent.setPackage("com.android.systemui")
                        context.sendBroadcast(recentIntent)
                    }

                    ACTION_PREFIX + "OpenVolumeDialog" -> try {
                        val mVolumeComponent = XposedHelpers.getObjectField(mStatusBar, "mVolumeComponent")
                        val mVolumeDialogPlugin = XposedHelpers.getObjectField(mVolumeComponent, "mDialog")
                        val miuiVolumeDialog = XposedHelpers.getObjectField(mVolumeDialogPlugin, "mVolumeDialogImpl")
                        if (miuiVolumeDialog == null) {
                            XposedHelpers.log("OpenVolumeDialog", "MIUI volume dialog is NULL!")
                            return
                        }

                        val mHandler = XposedHelpers.getObjectField(miuiVolumeDialog, "mHandler") as? Handler ?: return
                        mHandler.post(object : Runnable {
                            override fun run() {
                                try {
                                    val mShowing = XposedHelpers.getBooleanField(miuiVolumeDialog, "mShowing")
                                    val mExpanded = XposedHelpers.getBooleanField(miuiVolumeDialog, "mExpanded")

                                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
                                    val isInCall = am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION
                                    if (mShowing) {
                                        if (mExpanded || isInCall) {
                                            XposedHelpers.callMethod(miuiVolumeDialog, "dismissH", 1)
                                        } else {
                                            val mDialogView = XposedHelpers.getObjectField(miuiVolumeDialog, "mDialogView")
                                            val mExpandButton = XposedHelpers.getObjectField(mDialogView, "mExpandButton") as? View
                                            val mClickExpand = XposedHelpers.getObjectField(mDialogView, "expandListener") as? View.OnClickListener
                                            mClickExpand?.onClick(mExpandButton)
                                        }
                                    } else {
                                        val mController = XposedHelpers.getObjectField(mVolumeDialogPlugin, "mController")
                                        if (isInCall) {
                                            XposedHelpers.callMethod(mController, "setActiveStream", 0)
                                            XposedHelpers.setBooleanField(miuiVolumeDialog, "mNeedReInit", true)
                                        } else if (am.isMusicActive) {
                                            XposedHelpers.callMethod(mController, "setActiveStream", 3)
                                            XposedHelpers.setBooleanField(miuiVolumeDialog, "mNeedReInit", true)
                                        }
                                        XposedHelpers.callMethod(miuiVolumeDialog, "showH", 1)
                                    }
                                } catch (t: Throwable) {
                                    RuntimeFatality.throwIfFatal(t)
                                    XposedHelpers.log(t)
                                }
                            }
                        })
                    } catch (t: Throwable) {
                        RuntimeFatality.throwIfFatal(t)
                        XposedHelpers.log(t)
                    }

                    ACTION_PREFIX + "ToggleGPS", ACTION_PREFIX + "ToggleHotspot" -> {
                        val label = ModuleHelper.guarded("GlobalActions.$action", R.string.toggle_unavailable) {
                            if (action == ACTION_PREFIX + "ToggleGPS") requestLocation(context)
                            else requestHotspot(context)
                        }
                        showToggle(context, label)
                    }

                    ACTION_PREFIX + "ToggleFlashlight" ->
                        callStaticMethod(findClass("com.miui.systemui.util.CommonUtil", context.classLoader), "toggleTorch")
                }
            } catch (t: Throwable) {
                RuntimeFatality.throwIfFatal(t)
                XposedHelpers.log(t)
            }
        }
    }

    private fun requestLocation(context: Context): Int {
        val unavailable = R.string.toggle_unavailable
        val location = controller(context.classLoader, "LocationController") ?: return unavailable
        val enabled = XposedHelpers.callMethod(location, "isLocationEnabled") as? Boolean ?: return unavailable
        if (XposedHelpers.callMethod(location, "setLocationEnabled", !enabled) != true) return unavailable
        return if (enabled) R.string.toggle_gps_off else R.string.toggle_gps_on
    }

    private fun requestHotspot(context: Context): Int {
        val unavailable = R.string.toggle_unavailable
        val hotspot = controller(context.classLoader, "HotspotController") ?: return unavailable
        // MIUI can still be waiting for tethering while the last reported state is off.
        if (XposedHelpers.callMethod(hotspot, "isHotspotReady") != true ||
            XposedHelpers.callMethod(hotspot, "isHotspotTransient") != false ||
            XposedHelpers.callMethod(hotspot, "isHotspotSupported") != true) return unavailable
        val enabled = XposedHelpers.callMethod(hotspot, "isHotspotEnabled") as? Boolean ?: return unavailable
        XposedHelpers.callMethod(hotspot, "setHotspotEnabled", !enabled)
        return if (enabled) R.string.toggle_hotspot_off else R.string.toggle_hotspot_on
    }

    private fun controller(loader: ClassLoader, name: String): Any? {
        val type = findClassIfExists("com.android.systemui.statusbar.policy.$name", loader) ?: return null
        return callStaticMethod(findClass("com.android.systemui.Dependency", loader), "get", type)
    }

    private fun showToggle(context: Context, message: Int) {
        val text = ModuleHelper.getModuleRes(context).getString(message)
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    private const val SYSTEM_ACTIONS = "system.globalActions"
    private const val TOGGLE_MOBILE_DATA = ACTION_PREFIX + "ToggleMobileData"
    private const val DATA_SIM_CHANGED = "android.intent.action.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED"
    private const val PREVIEW = "system.previewActivity"
    private const val UI_ACTIONS = "systemui.globalActions"

    // Binder calls must not stall system_server's main thread or other system services.
    // A receiver can have at most one request per toggle. The worker exits when idle.
    private val toggleWorker by lazy {
        ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, ArrayBlockingQueue(8), { task ->
            Thread(task, "Customiuizer-Toggles")
        }).apply { allowCoreThreadTimeOut(true) }
    }

    // A new identity on each change also invalidates queued gestures after A -> B -> A.
    private class DataSim(val id: Int)

    // Android 13 publishes the default data SIM as a sticky broadcast. This receiver
    // can only supply a hint. It cannot dispatch commands or authorize a write.
    private class DefaultDataSubscription : BroadcastReceiver() {
        @Volatile var current: DataSim? = null
            private set

        override fun onReceive(context: Context, intent: Intent) =
            ModuleHelper.guarded("GlobalActions.dataSubscription") {
                if (intent.action != DATA_SIM_CHANGED) return@guarded
                // Invalidate the previous SIM even if an extra cannot be unpacked.
                val id = ModuleHelper.guarded(SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                    intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
                }
                if (current?.id != id) current = if (SubscriptionManager.isUsableSubscriptionId(id)) DataSim(id) else null
            }
    }

    private class GlobalReceiver(private val data: DefaultDataSubscription? = null) : BroadcastReceiver() {
        private val pendingToggles by lazy { ConcurrentHashMap.newKeySet<String>() }

        private fun currentUser() = callStaticMethod(ActivityManager::class.java, "getCurrentUser") as Int

        private fun isCurrent(user: Int) =
            ModuleHelper.isCurrentModuleReceiver(SYSTEM_ACTIONS, this) && currentUser() == user

        private fun dispatchToggle(context: Context, action: String) {
            // system_server's resolver belongs to user 0. Bind queued work to the user at dispatch.
            val user = ModuleHelper.guarded("GlobalActions.currentUser", -1) { currentUser() }
            if (user < 0) return showToggle(context, R.string.toggle_unavailable)
            if (!pendingToggles.add(action)) return
            val pending = goAsync()
            fun finish() {
                pendingToggles.remove(action)
                pending?.finish()
            }
            var queued = false
            try {
                // Capture before queuing, but only contact the phone service on the worker.
                val sim = if (action == TOGGLE_MOBILE_DATA) {
                    data?.current ?: return showToggle(context, R.string.toggle_unavailable)
                } else null
                toggleWorker.execute {
                    ModuleHelper.guarded("GlobalActions.toggle") {
                        try {
                            if (!isCurrent(user)) return@guarded
                            val message = ModuleHelper.guarded("GlobalActions.$action", R.string.toggle_unavailable) {
                                requestToggle(context, action, user, sim)
                            }
                            if (message != 0) mMainHandler.post {
                                ModuleHelper.guarded("GlobalActions.toggleFeedback") {
                                    if (isCurrent(user)) showToggle(context, message)
                                }
                            }
                        } finally {
                            finish()
                        }
                    }
                }
                queued = true
            } catch (_: RejectedExecutionException) {
                showToggle(context, R.string.toggle_unavailable)
            } finally {
                if (!queued) finish()
            }
        }

        private fun toggleSound(context: Context, user: Int): Int {
            val audio = context.getSystemService(AudioManager::class.java) ?: return R.string.toggle_unavailable
            val mode = when (audio.ringerMode) {
                AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_SILENT
                AudioManager.RINGER_MODE_SILENT -> {
                    val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator
                    if (vibrator?.hasVibrator() == false) AudioManager.RINGER_MODE_NORMAL
                    else AudioManager.RINGER_MODE_VIBRATE
                }
                AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_NORMAL
                else -> return R.string.toggle_unavailable
            }
            if (!isCurrent(user)) return R.string.toggle_unavailable
            audio.ringerMode = mode
            if (audio.ringerMode != mode) return R.string.toggle_unavailable
            return when (mode) {
                AudioManager.RINGER_MODE_SILENT -> R.string.toggle_sound_silent
                AudioManager.RINGER_MODE_VIBRATE -> R.string.toggle_sound_vibrate
                else -> R.string.toggle_sound_normal
            }
        }

        private fun toggleRotation(user: Int): Int {
            val wm = callStaticMethod(findClass("android.view.WindowManagerGlobal", null), "getWindowManagerService")
                ?: return R.string.toggle_unavailable
            val frozen = XposedHelpers.callMethod(wm, "isRotationFrozen") as Boolean
            if (!isCurrent(user)) return R.string.toggle_unavailable
            if (frozen) XposedHelpers.callMethod(wm, "thawRotation")
            else XposedHelpers.callMethod(wm, "freezeRotation", -1) // Let the default display choose its current angle.
            val locked = XposedHelpers.callMethod(wm, "isRotationFrozen") as Boolean
            if (locked == frozen) return R.string.toggle_unavailable
            return if (locked) R.string.toggle_autorotate_off else R.string.toggle_autorotate_on
        }

        private fun inversionEffectManager(): Any? {
            fun conflicts(key: String) = ModuleHelper.proxySystemProperties("getInt", key, 0, null) == 1
            if (!conflicts("ro.df.effect.conflict") && !conflicts("ro.vendor.df.effect.conflict")) return null
            return callStaticMethod(findClass("miui.hardware.display.DisplayFeatureManager", null), "getInstance")
        }

        private fun toggleDisplaySetting(context: Context, user: Int, inversion: Boolean): Int {
            val resolver = context.contentResolver
            val settings = if (inversion) Settings.Secure::class.java else Settings.System::class.java
            val key = if (inversion) "accessibility_display_inversion_enabled" else Settings.System.SCREEN_BRIGHTNESS_MODE
            fun read(default: Int) = callStaticMethod(settings, "getIntForUser", resolver, key, default, user) as Int
            val next = when (read(0)) {
                0 -> 1
                1 -> 0
                else -> return R.string.toggle_unavailable
            }
            val effect = if (inversion) inversionEffectManager() else null
            if (!isCurrent(user)) return R.string.toggle_unavailable
            // MIUI requires effect 15 before enabling. Release it only when inversion is confirmed off.
            if (effect != null && next == 1) XposedHelpers.callMethod(effect, "setScreenEffect", 15, 1)
            val accepted = ModuleHelper.guarded("GlobalActions.$key", false) {
                callStaticMethod(settings, "putIntForUser", resolver, key, next, user) == true
            }
            if (!accepted && effect == null) return R.string.toggle_unavailable
            val actual = read(-1)
            if (effect != null && actual == 0 && isCurrent(user)) {
                XposedHelpers.callMethod(effect, "setScreenEffect", 15, 0)
            }
            if (!accepted || actual != next) return R.string.toggle_unavailable
            if (inversion) return 0 // Successful inversion has no toast.
            return if (next == 1) R.string.toggle_autobright_on else R.string.toggle_autobright_off
        }

        // For asynchronous radios a positive reply only acknowledges the request.
        @SuppressLint("MissingPermission")
        @Suppress("DEPRECATION")
        private fun requestToggle(context: Context, action: String, user: Int, sim: DataSim?): Int {
            val unavailable = R.string.toggle_unavailable
            return when (action) {
                ACTION_PREFIX + "ToggleSoundProfile" -> toggleSound(context, user)
                ACTION_PREFIX + "ToggleAutoRotation" -> toggleRotation(user)
                ACTION_PREFIX + "ToggleAutoBrightness" -> toggleDisplaySetting(context, user, inversion = false)
                ACTION_PREFIX + "ToggleColorInversion" -> toggleDisplaySetting(context, user, inversion = true)
                ACTION_PREFIX + "ToggleWiFi" -> {
                    val wifi = context.getSystemService(WifiManager::class.java) ?: return unavailable
                    val enable = when (wifi.wifiState) {
                        WifiManager.WIFI_STATE_DISABLED -> true
                        WifiManager.WIFI_STATE_ENABLED -> false
                        else -> return unavailable
                    }
                    if (!isCurrent(user) || !wifi.setWifiEnabled(enable)) return unavailable
                    if (enable) R.string.toggle_wifi_on else R.string.toggle_wifi_off
                }
                ACTION_PREFIX + "ToggleBluetooth" -> {
                    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return unavailable
                    val enable = when (adapter.state) {
                        BluetoothAdapter.STATE_OFF -> true
                        BluetoothAdapter.STATE_ON -> false
                        else -> return unavailable
                    }
                    if (!isCurrent(user)) return unavailable
                    val accepted = if (enable) adapter.enable() else adapter.disable()
                    if (!accepted) return unavailable
                    if (enable) R.string.toggle_bt_on else R.string.toggle_bt_off
                }
                ACTION_PREFIX + "ToggleNFC" -> {
                    val adapter = NfcAdapter.getDefaultAdapter(context) ?: return unavailable
                    val enable = when (XposedHelpers.callMethod(adapter, "getAdapterState")) {
                        NfcAdapter.STATE_OFF -> true
                        NfcAdapter.STATE_ON -> false
                        else -> return unavailable
                    }
                    if (!isCurrent(user)) return unavailable
                    if (XposedHelpers.callMethod(adapter, if (enable) "enable" else "disable") != true) return unavailable
                    if (enable) R.string.toggle_nfc_on else R.string.toggle_nfc_off
                }
                TOGGLE_MOBILE_DATA -> {
                    sim ?: return unavailable
                    fun stillDefault() = SubscriptionManager.getDefaultDataSubscriptionId() == sim.id &&
                        isCurrent(user) && data?.current === sim
                    if (!stillDefault()) return unavailable
                    val phone = context.getSystemService(TelephonyManager::class.java)
                        ?.createForSubscriptionId(sim.id) ?: return unavailable
                    val reason = TelephonyManager.DATA_ENABLED_REASON_USER
                    val enable = !phone.isDataEnabledForReason(reason)
                    if (!stillDefault()) return unavailable
                    phone.setDataEnabledForReason(reason, enable)
                    if (enable) R.string.toggle_mobiledata_on else R.string.toggle_mobiledata_off
                }
                else -> unavailable
            }
        }

        @Suppress("ConstantConditions")
        @SuppressLint("MissingPermission", "WrongConstant", "NewApi")
        override fun onReceive(context: Context, intent: Intent) {
            try {
                val action = intent.action ?: return
                val key = if (action == PREVIEW_ACTIVITY) PREVIEW else SYSTEM_ACTIONS
                if (!ModuleHelper.isCurrentModuleReceiver(key, this)) return
                when (action) {
                    ACTION_PREFIX + "ToggleWiFi", ACTION_PREFIX + "ToggleBluetooth",
                    ACTION_PREFIX + "ToggleNFC", TOGGLE_MOBILE_DATA,
                    ACTION_PREFIX + "ToggleSoundProfile", ACTION_PREFIX + "ToggleAutoRotation",
                    ACTION_PREFIX + "ToggleAutoBrightness", ACTION_PREFIX + "ToggleColorInversion" ->
                        return dispatchToggle(context, action)
                }

                // Actions
                if (action == ACTION_PREFIX + "WakeUp") {
                    XposedHelpers.callMethod(context.getSystemService(Context.POWER_SERVICE), "wakeUp", SystemClock.uptimeMillis())
                }
                if (action == ACTION_PREFIX + "GoToSleep") {
                    XposedHelpers.callMethod(context.getSystemService(Context.POWER_SERVICE), "goToSleep", SystemClock.uptimeMillis(), 4, 0)
                }
                if (action == ACTION_PREFIX + "LockDevice") {
                    XposedHelpers.callMethod(context.getSystemService(Context.POWER_SERVICE), "goToSleep", SystemClock.uptimeMillis(), 7, 0)
                }
                if (action == ACTION_PREFIX + "TakeScreenshot") {
                    context.sendBroadcast(Intent("android.intent.action.CAPTURE_SCREENSHOT"))
                }

                if (action == ACTION_PREFIX + "GoBack") {
                    Thread {
                        ModuleHelper.guarded("GlobalActions.goBack") {
                            Instrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        }
                    }.start()
                }

                if (action == ACTION_PREFIX + "SwitchToPrevApp") {
                    val pm = context.packageManager
                    val intentHome = Intent(Intent.ACTION_MAIN)
                    intentHome.addCategory(Intent.CATEGORY_HOME)
                    intentHome.addCategory(Intent.CATEGORY_DEFAULT)
                    val launcherList = pm.queryIntentActivities(intentHome, 0)

                    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
                    @Suppress("deprecation")
                    val current = am.getRunningTasks(1).firstOrNull()?.topActivity ?: return
                    @Suppress("deprecation")
                    val rti = am.getRecentTasks(Integer.MAX_VALUE, 0)

                    for (rtitem in rti) {
                        try {
                            if (current == rtitem.topActivity) continue

                            var isLauncher = false
                            val recentIntent = Intent(rtitem.baseIntent)
                            if (rtitem.origActivity != null) recentIntent.setComponent(rtitem.origActivity)
                            val resolvedAct = recentIntent.resolveActivity(pm)

                            if (resolvedAct != null) {
                                for (launcher in launcherList) {
                                    if (launcher.activityInfo.packageName != "com.android.settings" && launcher.activityInfo.packageName == resolvedAct.packageName) {
                                        isLauncher = true
                                        break
                                    }
                                }
                            }

                            if (!isLauncher) {
                                if (rtitem.id >= 0)
                                    am.moveTaskToFront(rtitem.id, 0)
                                else
                                    context.startActivity(recentIntent)
                                break
                            }
                        } catch (t: Throwable) {
                            RuntimeFatality.throwIfFatal(t)
                            XposedHelpers.log(t)
                        }
                    }
                }

                if (action == ACTION_PREFIX + "LaunchIntent" || action == PREVIEW_ACTIVITY) {
                    val launchIntent = intent.getParcelableExtra("intent", Intent::class.java)
                    if (launchIntent != null) {
                        var user = 0
                        if (launchIntent.hasExtra("user")) {
                            user = launchIntent.getIntExtra("user", 0)
                            launchIntent.removeExtra("user")
                        }
                        if (user != 0)
                            XposedHelpers.callMethod(context, "startActivityAsUser", launchIntent, XposedHelpers.newInstance(UserHandle::class.java, user))
                        else
                            context.startActivity(launchIntent)
                    }
                }

                if (action == ACTION_PREFIX + "VolumeUp") {
                    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
                    audioManager.adjustVolume(AudioManager.ADJUST_RAISE, 1 shl 12 /* FLAG_FROM_KEY */ or AudioManager.FLAG_SHOW_UI or AudioManager.FLAG_ALLOW_RINGER_MODES or AudioManager.FLAG_PLAY_SOUND or AudioManager.FLAG_VIBRATE)
                }

                if (action == ACTION_PREFIX + "VolumeDown") {
                    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
                    audioManager.adjustVolume(AudioManager.ADJUST_LOWER, 1 shl 12 /* FLAG_FROM_KEY */ or AudioManager.FLAG_SHOW_UI or AudioManager.FLAG_ALLOW_RINGER_MODES or AudioManager.FLAG_PLAY_SOUND or AudioManager.FLAG_VIBRATE)
                }

                if (action == ACTION_PREFIX + "OpenPowerMenu") {
                    val clsWMG = XposedHelpers.findClass("android.view.WindowManagerGlobal", null)
                    val wms = callStaticMethod(clsWMG, "getWindowManagerService")
                    XposedHelpers.callMethod(wms, "showGlobalActions")
                }

                if (action == ACTION_PREFIX + "SwitchKeyboard") {
                    context.sendBroadcast(
                        Intent("com.android.server.InputMethodManagerService.SHOW_INPUT_METHOD_PICKER").setPackage("android")
                    )
                }
            } catch (t: Throwable) {
                RuntimeFatality.throwIfFatal(t)
                XposedHelpers.log(t)
            }
        }
    }

    @JvmStatic
    fun miuizerSettingsHook(lpparam: PackageReadyParam) {
        val settingsIconResId = MainModule.getResHooks().addResource("ic_miuizer_settings", R.drawable.ic_miuizer_settings)
        ModuleHelper.findAndHookMethod("com.android.settings.MiuiSettings", lpparam.classLoader, "updateHeaderList", List::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.getArg(0) == null) return

                val mContext = (param.thisObject as? Activity)?.baseContext ?: return
                val opt = MainModule.mPrefs.getStringAsInt("miuizer_settingsiconpos", 1)

                val headerCls = findClassIfExists("com.android.settingslib.miuisettings.preference.PreferenceActivity\$Header", lpparam.classLoader)
                if (headerCls == null) return

                val modRes = ModuleHelper.getModuleRes(mContext)
                val header = XposedHelpers.newInstance(headerCls)
                XposedHelpers.setLongField(header, "id", 666)
                val intent = Intent()
                intent.setClassName(HookUtils.modulePkg, "tv.withaibuild.customiuizer.MainActivity")
                intent.putExtra("from.settings", true)
                XposedHelpers.setObjectField(header, "intent", intent)
                XposedHelpers.setIntField(header, "iconRes", settingsIconResId)
                XposedHelpers.setObjectField(header, "title", modRes.getString(R.string.app_name))
                val bundle = Bundle()
                val users = ArrayList<UserHandle>()
                users.add(XposedHelpers.newInstance(UserHandle::class.java, 0) as? UserHandle ?: return)
                bundle.putParcelableArrayList("header_user", users)
                XposedHelpers.setObjectField(header, "extras", bundle)

                val themes = mContext.resources.getIdentifier("launcher_settings", "id", mContext.packageName)
                val special = mContext.resources.getIdentifier("other_special_feature_settings", "id", mContext.packageName)

                @Suppress("UNCHECKED_CAST")
                val headers = param.getArg(0) as? MutableList<Any> ?: return
                var position = 0
                for (head in headers) {
                    position++
                    val id = XposedHelpers.getLongField(head, "id")
                    if (opt == 1 && id == -1L) { headers.add(position - 1, header); return }
                    if (opt == 2 && id == themes.toLong()) { headers.add(position, header); return }
                    if (opt == 3 && id == special.toLong()) { headers.add(position, header); return }
                }
                if (headers.size > 25)
                    headers.add(25, header)
                else
                    headers.add(header)
            }
        })
        ModuleHelper.hookAllMethods("com.android.settings.MiuiSettings\$HeaderAdapter", lpparam.classLoader, "setIcon", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val iconRes = XposedHelpers.getIntField(param.getArg(1), "iconRes")
                if (iconRes == settingsIconResId) {
                    val icon = XposedHelpers.getObjectField(param.getArg(0), "icon") as? ImageView
                    val iconSize = XposedHelpers.getIntField(XposedHelpers.getSurroundingThis(param.thisObject), "mNormalIconSize")
                    icon?.layoutParams?.height = iconSize
                }
            }
        })
    }

    @JvmStatic
    fun setupForegroundMonitor(lpparam: PackageReadyParam) {
        ModuleHelper.hookAllConstructors("com.android.systemui.statusbar.policy.NetworkSpeedController", lpparam.classLoader, object : MethodHook() {
            private val installed = AtomicBoolean()

            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped || installed.get()) return
                val context = param.getArg(0) as? Context ?: return
                val handler = XposedHelpers.getObjectField(param.thisObject, "mBgHandler") as? Handler ?: return
                val resolver = context.contentResolver
                if (!installed.compareAndSet(false, true)) return
                val loader = lpparam.classLoader
                val activity = XposedHelpers.findClassIfExists("com.miui.systemui.util.MiuiActivityUtil", loader)
                val top = activity?.let { XposedHelpers.findFieldIfExists(it, "mTopActivity") }
                if (top != null) {
                    ModuleHelper.hookAllMethods(activity, "updateTopActivity", object : MethodHook() {
                        private var pkgName = ""
                        override fun after(param: AfterHookCallback) {
                            if (param.throwable != null || param.isSkipped) return
                            val pkg = (top.get(param.thisObject) as? ComponentName)?.packageName ?: return
                            if (pkg != pkgName && Settings.Global.putString(resolver, HookUtils.modulePkg + ".foreground.package", pkg))
                                pkgName = pkg
                        }
                    })
                }
                if (MainModule.mPrefs.getStringAsInt("various_showcallui", 0) <= 0) return
                val bar = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.StatusBarStateControllerImpl", loader) ?: return
                val fullscreen = XposedHelpers.findFieldIfExists(bar, "mIsFullscreen") ?: return
                if (fullscreen.type != Boolean::class.javaPrimitiveType) return
                ModuleHelper.hookAllMethods(bar, "setSystemBarAttributes", object : MethodHook() {
                    // A previous SystemUI process can leave the persisted value set to true.
                    private var lastQueued: Boolean? = null
                    override fun after(param: AfterHookCallback) {
                        if (param.throwable != null || param.isSkipped) return
                        val fullScreen = fullscreen.getBoolean(param.thisObject)
                        if (lastQueued == fullScreen) return
                        val posted = handler.post {
                            ModuleHelper.guarded("GlobalActions.foregroundFullscreenWriter") {
                                Settings.Global.putInt(resolver, HookUtils.modulePkg + ".foreground.fullscreen", if (fullScreen) 1 else 0)
                            }
                        }
                        if (posted) lastQueued = fullScreen
                    }
                })
            }
        })
    }

    internal class WindowReceiver(private val host: Any, private val owner: Class<*>) : BroadcastReceiver() {
        // MIUI 14 passes false. HyperOS 1 removed the parameter.
        private val closeApp = (XposedHelpers.findMethodExactIfExists(owner, "closeApp", Boolean::class.javaPrimitiveType)
            ?: XposedHelpers.findMethodExactIfExists(owner, "closeApp"))
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers) }

        override fun onReceive(context: Context, intent: Intent) {
            ModuleHelper.guarded("GlobalActions.windowReceiver") {
                when (intent.action) {
                    ACTION_PREFIX + "ForceClose" -> {
                        val close = closeApp ?: return@guarded
                        if (close.parameterCount == 0) close.invoke(host) else close.invoke(host, false)
                    }
                    ACTION_PREFIX + "SimulateMenu" -> try {
                        val mark = findMethodExact(owner, "markShortcutTriggered", *emptyArray<Class<*>>())
                        val inject = findMethodExact(owner, "injectEvent", Int::class.javaPrimitiveType!!)
                        XposedHelpers.findField(owner, "mRequestShowMenu").setBoolean(host, true)
                        mark.invoke(host)
                        inject.invoke(host, KeyEvent.KEYCODE_MENU)
                    } catch (t: Throwable) {
                        RuntimeFatality.throwIfFatal(t)
                        val handler = XposedHelpers.getObjectField(host, "mHandler") as? Handler ?: return@guarded
                        handler.sendMessageDelayed(handler.obtainMessage(1, "show_menu"), ViewConfiguration.getLongPressTimeout().toLong())
                    }
                }
            }
        }
    }

    @JvmStatic
    fun setupGlobalActions(lpparam: XposedModuleInterface.SystemServerStartingParam) {
        ModuleHelper.hookAllConstructors("com.android.server.accessibility.AccessibilityManagerService", lpparam.classLoader, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val mGlobalContext = param.getArg(0) as? Context ?: return

                val intentFilter = IntentFilter()

                // Actions
                intentFilter.addAction(ACTION_PREFIX + "WakeUp")
                intentFilter.addAction(ACTION_PREFIX + "GoToSleep")
                intentFilter.addAction(ACTION_PREFIX + "LockDevice")
                intentFilter.addAction(ACTION_PREFIX + "TakeScreenshot")
                intentFilter.addAction(ACTION_PREFIX + "SwitchToPrevApp")
                intentFilter.addAction(ACTION_PREFIX + "GoBack")
                intentFilter.addAction(ACTION_PREFIX + "OpenPowerMenu")
                intentFilter.addAction(ACTION_PREFIX + "SwitchKeyboard")
                intentFilter.addAction(ACTION_PREFIX + "ToggleColorInversion")
                intentFilter.addAction(ACTION_PREFIX + "VolumeUp")
                intentFilter.addAction(ACTION_PREFIX + "VolumeDown")
                intentFilter.addAction(ACTION_PREFIX + "LaunchIntent")

                // Toggles
                intentFilter.addAction(ACTION_PREFIX + "ToggleWiFi")
                intentFilter.addAction(ACTION_PREFIX + "ToggleBluetooth")
                intentFilter.addAction(ACTION_PREFIX + "ToggleNFC")
                intentFilter.addAction(ACTION_PREFIX + "ToggleSoundProfile")
                intentFilter.addAction(ACTION_PREFIX + "ToggleAutoBrightness")
                intentFilter.addAction(ACTION_PREFIX + "ToggleAutoRotation")
                intentFilter.addAction(TOGGLE_MOBILE_DATA)

                val data = DefaultDataSubscription()
                if (ModuleHelper.registerModuleReceiver(
                    mGlobalContext, SYSTEM_ACTIONS, GlobalReceiver(data), intentFilter,
                    Context.RECEIVER_EXPORTED, STATUS_BAR_PERMISSION
                )) {
                    ModuleHelper.registerModuleReceiver(
                        mGlobalContext, "system.defaultDataSubscription", data, IntentFilter(DATA_SIM_CHANGED),
                        Context.RECEIVER_EXPORTED
                    )
                }
                ModuleHelper.registerModuleReceiver(
                    mGlobalContext, PREVIEW, GlobalReceiver(), IntentFilter(PREVIEW_ACTIVITY),
                    Context.RECEIVER_EXPORTED, MODULE_PERMISSION
                )
            }
        })

        ModuleHelper.hookAllMethods("com.android.server.policy.BaseMiuiPhoneWindowManager", lpparam.classLoader, "initInternal", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val host = param.thisObject ?: return
                val context = param.getArg(0) as? Context ?: return
                val filter = IntentFilter(ACTION_PREFIX + "SimulateMenu").apply {
                    addAction(ACTION_PREFIX + "ForceClose")
                }
                ModuleHelper.registerModuleReceiver(
                    context, "system.globalActionsWindowReceiver", WindowReceiver(host, param.member.declaringClass), filter,
                    Context.RECEIVER_EXPORTED, STATUS_BAR_PERMISSION
                )
                if (volumeMediaPlayers(MainModule.mPrefs).isEmpty()) return

                // Selected players run without system permissions. Only accept a pause timestamp here.
                val pauseReceiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        ModuleHelper.guarded("GlobalActions.musicPause") {
                            Settings.System.putLong(context.contentResolver, "last_music_paused_time", currentTimeMillis())
                        }
                    }
                }
                ModuleHelper.registerModuleReceiver(
                    context, "system.musicPause", pauseReceiver, IntentFilter(ACTION_PREFIX + "SaveLastMusicPausedTime"),
                    Context.RECEIVER_EXPORTED
                )
            }
        })
    }

    @JvmStatic
    fun setupStatusBar(lpparam: PackageReadyParam, gestures: Boolean) {
        val statusBarClass = findClassIfExists("com.android.systemui.statusbar.phone.CentralSurfacesImpl", lpparam.classLoader)
        if (statusBarClass == null) return
        ModuleHelper.findAndHookMethod(statusBarClass, "start", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val statusBar = param.thisObject ?: return
                val context = XposedHelpers.getObjectField(statusBar, "mContext") as? Context ?: return
                val restarts = IntentFilter().apply {
                    addAction(ACTION_PREFIX + "RestartSystemUI")
                    addAction(ACTION_PREFIX + "RestartLauncher")
                    addAction(ACTION_PREFIX + "RestartSecurityCenter")
                    addAction(ACTION_PREFIX + "FastReboot")
                }
                ModuleHelper.registerModuleReceiver(
                    context, "systemui.restart", RestartReceiver(), restarts,
                    Context.RECEIVER_EXPORTED, MODULE_PERMISSION
                )
                if (!gestures) return

                val intentFilter = IntentFilter()

                intentFilter.addAction(ACTION_PREFIX + "ExpandNotifications")
                intentFilter.addAction(ACTION_PREFIX + "ExpandSettings")
                intentFilter.addAction(ACTION_PREFIX + "OpenRecents")
                intentFilter.addAction(ACTION_PREFIX + "OpenVolumeDialog")

                intentFilter.addAction(ACTION_PREFIX + "ToggleGPS")
                intentFilter.addAction(ACTION_PREFIX + "ToggleHotspot")
                intentFilter.addAction(ACTION_PREFIX + "ToggleFlashlight")

                intentFilter.addAction(ACTION_PREFIX + "ClearMemory")
                intentFilter.addAction(ACTION_PREFIX + "ClearNotifications")
                intentFilter.addAction(ACTION_PREFIX + "FloatingWindow")
                intentFilter.addAction(ACTION_PREFIX + "PinningWindow")
                intentFilter.addAction(ACTION_PREFIX + "SwitchOneHanded")

                intentFilter.addAction(ACTION_PREFIX + "ScrollToTop")

                ModuleHelper.registerModuleReceiver(
                    context, UI_ACTIONS, StatusBarReceiver(statusBar), intentFilter,
                    Context.RECEIVER_EXPORTED, STATUS_BAR_PERMISSION
                )
            }
        })
    }

    enum class IntentType {
        APP, ACTIVITY, SHORTCUT
    }

    @SuppressLint("WrongConstant")
    @JvmStatic
    fun getIntent(context: Context, pref: String, intentType: IntentType, skipLock: Boolean): Intent? {
        return try {
            var modifiedPref = pref
            when (intentType) {
                IntentType.APP -> modifiedPref += "_app"
                IntentType.ACTIVITY -> modifiedPref += "_activity"
                IntentType.SHORTCUT -> modifiedPref += "_shortcut_intent"
            }

            val prefValue = MainModule.mPrefs.getString(modifiedPref, "")
            if (prefValue.isEmpty()) null
            else {
                var intent = Intent()
                if (intentType == IntentType.SHORTCUT) {
                    intent = Intent.parseUri(prefValue, 0)
                } else {
                    val pkgAppArray = prefValue.split('|')
                    if (pkgAppArray.size < 2) return null
                    val name = ComponentName(pkgAppArray[0], pkgAppArray[1])
                    intent.setComponent(name)
                    val user = MainModule.mPrefs.getInt(modifiedPref + "_user", 0)
                    if (user != 0) intent.putExtra("user", user)
                }
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

                if (intentType == IntentType.APP) {
                    intent.setAction(Intent.ACTION_MAIN)
                    intent.addCategory(Intent.CATEGORY_LAUNCHER)
                }

                if (skipLock) {
                    intent.addFlags(335544320)
                    intent.putExtra("StartActivityWhenLocked", true)
                }

                intent
            }
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            XposedHelpers.log(t)
            null
        }
    }

    @JvmStatic
    fun launchAppIntent(context: Context, key: String, skipLock: Boolean): Boolean {
        return launchIntent(context, getIntent(context, key, IntentType.APP, skipLock))
    }

    @JvmStatic
    fun launchActivityIntent(context: Context, key: String, skipLock: Boolean): Boolean {
        return launchIntent(context, getIntent(context, key, IntentType.ACTIVITY, skipLock))
    }

    @JvmStatic
    fun launchShortcutIntent(context: Context, key: String, skipLock: Boolean): Boolean {
        return launchIntent(context, getIntent(context, key, IntentType.SHORTCUT, skipLock))
    }

    @JvmStatic
    fun launchIntent(context: Context, intent: Intent?): Boolean {
        if (intent == null) return false
        val bIntent = Intent(ACTION_PREFIX + "LaunchIntent").setPackage("android")
        bIntent.putExtra("intent", intent)
        context.sendBroadcast(bIntent)
        return true
    }

    @JvmStatic
    fun showSidebar(context: Context, bundle: Bundle?): Boolean {
        return try {
            val showIntent = Intent(ACTION_PREFIX + "ShowSideBar")
            showIntent.setPackage("com.miui.securitycenter")
            if (bundle != null) {
                showIntent.putExtra("actionInfo", bundle)
            }
            context.sendBroadcast(showIntent)
            true
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            XposedHelpers.log(t)
            false
        }
    }

    @JvmStatic
    fun commonSendAction(context: Context, action: String): Boolean {
        return try {
            context.sendBroadcast(Intent(ACTION_PREFIX + action))
            true
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            XposedHelpers.log(t)
            false
        }
    }

    @JvmStatic
    fun toggleThis(context: Context, what: Int): Boolean {
        return try {
            val whatStr = when (what) {
                1 -> "WiFi"
                2 -> "Bluetooth"
                3 -> "GPS"
                4 -> "NFC"
                5 -> "SoundProfile"
                6 -> "AutoBrightness"
                7 -> "AutoRotation"
                8 -> "Flashlight"
                9 -> "MobileData"
                10 -> "Hotspot"
                else -> return false
            }
            context.sendBroadcast(Intent(ACTION_PREFIX + "Toggle" + whatStr))
            true
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            XposedHelpers.log(t)
            false
        }
    }

    @JvmStatic
    fun isMediaActionsAllowed(mContext: Context?): Boolean {
        if (mContext == null) return false
        val am = mContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        if (am.isMusicActive) return true
        if (XposedHelpers.findMethodExactIfExists(AudioManager::class.java, "isMusicActiveRemotely")?.invoke(am) == true) return true
        val now = currentTimeMillis()
        val paused = Settings.System.getLong(mContext.contentResolver, "last_music_paused_time", now)
        return now - paused in 0 until 10 * 60 * 1000L
    }

    @JvmStatic
    fun sendDownUpKeyEvent(mContext: Context?, keyCode: Int, vibrate: Boolean) {
        if (mContext == null) return
        val am = mContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))

        if (vibrate && MainModule.mPrefs.getBoolean("controls_volumemedia_vibrate", true))
            HookUtils.performStrongVibration(mContext, MainModule.mPrefs.getBoolean("controls_volumemedia_vibrate_ignore"))
    }
}
