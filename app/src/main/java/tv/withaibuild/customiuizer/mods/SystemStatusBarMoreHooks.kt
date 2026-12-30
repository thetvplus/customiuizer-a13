package tv.withaibuild.customiuizer.mods

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.wifi.ScanResult
import android.os.Handler
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.ResourceHooks
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.HookUtils
import java.lang.ref.WeakReference

object SystemStatusBarMoreHooks {

    @JvmStatic
    fun HideIconsBattery1Hook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.views.MiuiBatteryMeterView", lpparam.classLoader, "initMiuiView", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val mBatteryIconView = XposedHelpers.getObjectField(param.thisObject, "mBatteryIconView") as? ImageView ?: return
                if (mBatteryIconView.visibility != View.GONE) mBatteryIconView.visibility = View.GONE
            }
        })
    }

    @JvmStatic
    fun HideIconsBattery2Hook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val meter = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.views.MiuiBatteryMeterView", loader) ?: return
        val mark = XposedHelpers.findFieldIfExists(meter, "mBatteryPercentMarkView")
        val percent = XposedHelpers.findFieldIfExists(meter, "mBatteryPercentView")
        val charging = XposedHelpers.findFieldIfExists(meter, "mBatteryChargingView")
        val inner = XposedHelpers.findFieldIfExists(meter, "mBatteryChargingInView")
        val batteryId = ResourceHooks.getFakeResId("batterview_in_statusbar")

        fun hide(view: Any?) {
            if (view is View && view.visibility != View.GONE) view.visibility = View.GONE
        }

        // Only the two status bars opt out of digits. The control center shares this meter class.
        if (MainModule.mPrefs.getBoolean("system_statusbaricons_battery2")) {
            fun markStatusBar(name: String, field: String) {
                ModuleHelper.findAndHookMethod(name, loader, "onFinishInflate", object : MethodHook() {
                    override fun after(param: AfterHookCallback) {
                        if (param.throwable != null || param.isSkipped) return
                        val view = XposedHelpers.getObjectField(param.thisObject, field) as? View ?: return
                        if (!meter.isInstance(view)) return
                        view.setTag(batteryId, true)
                        if (MainModule.mPrefs.getBoolean("system_statusbaricons_battery2")) {
                            hide(percent?.get(view))
                            hide(mark?.get(view))
                        }
                    }
                })
            }
            markStatusBar("com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView", "mBattery")
            markStatusBar("com.android.systemui.statusbar.phone.KeyguardStatusBarView", "mBatteryView")
        }
        ModuleHelper.findAndHookMethod(meter, "updateChargeAndText", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val view = param.thisObject as? View ?: return
                val prefs = MainModule.mPrefs
                val hideDigits = prefs.getBoolean("system_statusbaricons_battery2") && view.getTag(batteryId) == true
                if (hideDigits) hide(percent?.get(view))
                if (hideDigits || prefs.getBoolean("system_statusbaricons_battery4")) hide(mark?.get(view))
                if (prefs.getBoolean("system_statusbaricons_battery3")) {
                    hide(charging?.get(view))
                    hide(inner?.get(view))
                }
            }
        })
    }

    private const val ALARM_OBSERVER = "systemui.alarmObserver"

    private class AlarmIcons(policy: Any, private val context: Context) : BroadcastReceiver() {
        private val owner = WeakReference(policy)
        private var next = 0L
        private var hidden = false
        private val observer = object : ContentObserver(Handler(context.mainLooper)) {
            override fun onChange(selfChange: Boolean) {
                if (!selfChange) ModuleHelper.guarded { update() }
            }
        }

        fun start() {
            val policy = owner.get() ?: return
            val resolver = context.contentResolver
            resolver.registerContentObserver(Settings.System.getUriFor("next_alarm_clock_formatted"), false, observer)
            val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_LOCALE_CHANGED)
                addAction("android.intent.action.USER_SWITCHED")
            }
            if (!ModuleHelper.registerModuleReceiver(context, "systemui.alarmReceiver", this, filter, Context.RECEIVER_NOT_EXPORTED)) {
                resolver.unregisterContentObserver(observer)
                return
            }
            ModuleHelper.replaceModuleRegistration(ALARM_OBSERVER) {
                owner.get()?.let { XposedHelpers.removeAdditionalInstanceField(it, ALARM_OBSERVER) }
                owner.clear()
                resolver.unregisterContentObserver(observer)
            }
            XposedHelpers.setAdditionalInstanceField(policy, ALARM_OBSERVER, this)
            update()
        }

        override fun onReceive(context: Context, intent: Intent) {
            ModuleHelper.guarded { update(refresh = intent.action != Intent.ACTION_TIME_TICK) }
        }

        fun update(nativeUpdate: Boolean = false, refresh: Boolean = true) {
            val policy = owner.get() ?: return
            // onMiuiAlarmChanged writes both icons, including the false case.
            if (nativeUpdate) hidden = false
            if (!XposedHelpers.getBooleanField(policy, "mHasAlarm")) {
                hidden = false
                return
            }
            if (refresh) {
                val controller = ModuleHelper.getObjectFieldSilently(policy, "mNextAlarmController")
                val user = ModuleHelper.getObjectFieldSilently(controller, "mCurrentUserId") as? Int
                next = if (user != null && user != 0) 0L else {
                    val miui = ModuleHelper.getNextMIUIAlarmTime(context)
                    if (miui > 0L) miui else {
                        val stock = ModuleHelper.getObjectFieldSilently(policy, "mNextAlarm") as? AlarmManager.AlarmClockInfo
                        stock?.triggerTime ?: HookUtils.getNextStockAlarmTime(context)
                    }
                }
            }
            val hours = MainModule.mPrefs.getInt("system_statusbaricons_alarmn", 0)
            val hide = hours > 0 && next - System.currentTimeMillis() > hours * 3_600_000L + 59_000L
            if (hide == hidden) return
            val slot = XposedHelpers.getObjectField(policy, "mSlotAlarmClock") as? String ?: return
            val main = XposedHelpers.getObjectField(policy, "mIconController") ?: return
            val left = ModuleHelper.getObjectFieldSilently(policy, "miuiDripLeftStatusBarIconController")
            XposedHelpers.callMethod(main, "setIconVisibility", slot, !hide)
            if (left != null && left !== ModuleHelper.NOT_EXIST_SYMBOL && left !== main) {
                XposedHelpers.callMethod(left, "setIconVisibility", slot, !hide)
            }
            hidden = hide
        }
    }

    @JvmStatic
    fun HideIconsSelectiveAlarmHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val policyClass = "com.android.systemui.statusbar.phone.MiuiPhoneStatusBarPolicy"
        ModuleHelper.hookAllConstructors(policyClass, loader, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val policy = param.thisObject ?: return
                val context = XposedHelpers.getObjectField(policy, "mContext") as? Context ?: return
                AlarmIcons(policy, context).start()
            }
        })
        val update = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val policy = param.thisObject ?: return
                val icons = XposedHelpers.getAdditionalInstanceField(policy, ALARM_OBSERVER) as? AlarmIcons ?: return
                icons.update(nativeUpdate = param.member.name == "onMiuiAlarmChanged")
            }
        }
        ModuleHelper.findAndHookMethod(policyClass, loader, "onMiuiAlarmChanged", update)
        ModuleHelper.findAndHookMethodSilently("com.android.systemui.statusbar.phone.PhoneStatusBarPolicy", loader, "updateAlarm", update)
    }

    @JvmStatic
    fun HideIconsBluetoothHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.phone.MiuiPhoneStatusBarPolicy", lpparam.classLoader, "updateBluetooth", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val policy = param.thisObject ?: return
                when (MainModule.mPrefs.getStringAsInt("system_statusbaricons_bluetooth", 1)) {
                    2 -> {
                        val bluetooth = XposedHelpers.getObjectField(policy, "mBluetooth") ?: return
                        if (XposedHelpers.callMethod(bluetooth, "isBluetoothConnected") != false) return
                    }
                    3 -> Unit
                    else -> return
                }
                val slot = XposedHelpers.getObjectField(policy, "mSlotBluetooth") as? String ?: return
                XposedHelpers.callMethod(XposedHelpers.getObjectField(policy, "mIconController"), "setIconVisibility", slot, false)
            }
        })
    }

    @JvmStatic
    fun DisplayWifiStandardHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val view = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.StatusBarWifiView", loader) ?: return
        val state = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.phone.StatusBarSignalPolicy\$WifiIconState", loader) ?: return
        val code = XposedHelpers.findFieldIfExists(state, "wifiStandard") ?: return
        val show = XposedHelpers.findFieldIfExists(state, "showWifiStandard") ?: return
        val copy = XposedHelpers.findMethodExactIfExists(state, "copy") ?: return
        val label = XposedHelpers.findFieldIfExists(view, "mWifiStandardView")
        ModuleHelper.findAndHookMethod(view, "applyWifiState", state, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val input = param.getArg(0) ?: return
                val visible = when (MainModule.mPrefs.getStringAsInt("system_statusbaricons_wifistandard", 1)) {
                    2 -> code.getInt(input) > 0
                    3 -> false
                    else -> return
                }
                if (show.getBoolean(input) == visible) return
                // The signal policy also distributes this instance to other icon groups.
                val local = copy.invoke(input) ?: return
                if (local === input) return
                show.setBoolean(local, visible)
                param.args[0] = local
            }

            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped || label == null) return
                val input = param.getArg(0) ?: return
                if (!show.getBoolean(input) || MainModule.mPrefs.getStringAsInt("system_statusbaricons_wifistandard", 1) != 2) return
                // Older MIUI refreshes the number only when visibility changes.
                val text = label.get(param.thisObject) as? TextView ?: return
                if (!text.isVisible) return
                val rendered = text.text.toString().toIntOrNull() ?: return
                // 802.11be has framework code 8. SystemUI labels that generation Wi-Fi 7.
                val standard = code.getInt(input)
                val generation = if (standard == ScanResult.WIFI_STANDARD_11BE) 7 else standard
                if (generation > 0 && rendered != generation) text.text = String.format(text.textLocale, "%d", generation)
            }
        })
    }

    @JvmStatic
    fun MobileNetworkTypeHook(lpparam: PackageReadyParam) {
        val MobileController = "com.android.systemui.statusbar.connectivity.MobileSignalController"
        ModuleHelper.findAndHookMethod(MobileController, lpparam.classLoader, "getMobileTypeName", Int::class.javaPrimitiveType, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val net = param.result as? String ?: return
                if (MainModule.mPrefs.getBoolean("system_4gtolte")) {
                    when (net) {
                        "4G" -> param.result = "LTE"
                        "4G+" -> param.result = "LTE+"
                    }
                } else if (MainModule.mPrefs.getBoolean("system_statusbar_mobiletype_single")) {
                    val mobileType = MainModule.mPrefs.getString("system_statusbar_mobile_showname", "")
                    if (mobileType.isNotEmpty()) param.result = mobileType
                }
            }
        })
    }

    @JvmStatic
    fun NetworkIndicatorWifi(lpparam: PackageReadyParam) {
        val view = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.StatusBarWifiView", lpparam.classLoader) ?: return
        val indicator = XposedHelpers.findFieldIfExists(view, "mWifiActivityView") ?: return
        ModuleHelper.hookAllMethods(view, "applyWifiState", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped || param.getArgsCount() != 1 || param.getArg(0) == null) return
                if (!MainModule.mPrefs.getBoolean("system_networkindicator_wifi")) return
                val activity = indicator.get(param.thisObject) as? View ?: return
                if (activity.isVisible) activity.visibility = View.INVISIBLE
            }
        })
    }
}
