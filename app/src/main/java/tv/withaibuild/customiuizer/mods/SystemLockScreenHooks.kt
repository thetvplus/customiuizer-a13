package tv.withaibuild.customiuizer.mods

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.Handler
import android.os.SystemClock
import android.os.UserHandle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers

object SystemLockScreenHooks {

    @JvmStatic
    fun ScramblePINHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.keyguard.KeyguardPINView", lpparam.classLoader, "onFinishInflate", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null) return
                val pin = param.thisObject as? View ?: return
                val slots = XposedHelpers.getObjectField(pin, "mViews") as? Array<*> ?: return
                val rows = Array(4) { index ->
                    val id = pin.resources.getIdentifier("row${index + 1}", "id", "com.android.systemui")
                    pin.findViewById<ViewGroup>(id) ?: return
                }
                shufflePinKeys(rows, slots)
            }
        })
    }

    internal fun shufflePinKeys(rows: Array<ViewGroup>, slots: Array<*>) {
        // Themes can change both the row layout and the slot matrix. Check every key before detaching any.
        if (rows.size != 4 || slots.size < 5) return
        val digits = ArrayList<View>(10)
        val matrix = Array(4) { index ->
            val native = slots[index + 1] ?: return
            if (native.javaClass != Array<View>::class.java) return
            val keys = Array<View?>::class.java.cast(native) ?: return
            val row = rows[index]
            if (keys.size < 3 || (index < 3 && row.childCount != 3)) return
            for (column in if (index == 3) 1..1 else 0..2) {
                val key = keys[column] ?: return
                if (row.getChildAt(column) !== key || digits.any { it === key }) return
                digits.add(key)
            }
            keys
        }
        digits.shuffle()
        for (i in 0..2) rows[i].removeAllViews()
        rows[3].removeViewAt(1)
        for (i in 0..2) {
            for (j in 0..2) {
                val key = digits[i * 3 + j]
                matrix[i][j] = key
                rows[i].addView(key)
            }
        }
        matrix[3][1] = digits[9]
        rows[3].addView(digits[9], 1)
    }

    @JvmStatic
    fun NoPasswordHook(lpparam: PackageReadyParam) {
        val isAllowed = "isBiometricAllowedForUser"
        ModuleHelper.findAndHookMethod(
            "com.android.internal.widget.LockPatternUtils\$StrongAuthTracker",
            lpparam.classLoader,
            isAllowed,
            Boolean::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            HookerClassHelper.returnConstant(true)
        )
        ModuleHelper.findAndHookMethod(
            "com.android.internal.widget.LockPatternUtils",
            lpparam.classLoader,
            isAllowed,
            Int::class.javaPrimitiveType,
            HookerClassHelper.returnConstant(true)
        )
    }

    @JvmStatic
    fun EnhancedSecurityHook(lpparam: SystemServerStartingParam) {
        val hook = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mPWMContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                val kgMgr = mPWMContext.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager ?: return
                if (kgMgr.isKeyguardLocked && kgMgr.isKeyguardSecure) {
                    val mHandler = XposedHelpers.getObjectField(param.thisObject, "mHandler") as? Handler
                    val mEndCallLongPress = XposedHelpers.getObjectField(param.thisObject, "mEndCallLongPress")
                    if (mHandler != null && mEndCallLongPress != null) {
                        mHandler.removeCallbacks(mEndCallLongPress as Runnable)
                    }
                }
            }
        }
        ModuleHelper.hookAllMethodsSilently("com.android.server.policy.PhoneWindowManager", lpparam.classLoader, "interceptPowerKeyDown", hook)

        val keyguardCheck = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mPWMContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                val kgMgr = mPWMContext.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager ?: return
                if (kgMgr.isKeyguardLocked && kgMgr.isKeyguardSecure) {
                    param.returnAndSkip(null)
                }
            }
        }
        ModuleHelper.hookAllMethodsSilently("com.android.server.policy.PhoneWindowManager", lpparam.classLoader, "powerLongPress", keyguardCheck)
        ModuleHelper.findAndHookMethodSilently("com.android.server.policy.PhoneWindowManager", lpparam.classLoader, "showGlobalActions", keyguardCheck)
        ModuleHelper.findAndHookMethodSilently("com.android.server.policy.PhoneWindowManager", lpparam.classLoader, "showGlobalActionsInternal", keyguardCheck)
    }
}
