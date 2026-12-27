package tv.withaibuild.customiuizer.mods

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.KeyEvent
import android.view.Surface
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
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
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findMethodExact
import tv.withaibuild.customiuizer.utils.HookUtils
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Constructor

internal fun volumeMediaPlayers(prefs: PrefMap<String, Any>): Set<String> {
    if (prefs.getStringAsInt("controls_volumemedia_up", 0) <= 0 &&
        prefs.getStringAsInt("controls_volumemedia_down", 0) <= 0) return emptySet()
    return prefs.getStringSet("controls_mediaplayer_apps")
}

@Suppress("UNUSED_PARAMETER")
// sScreenOnContext/sPowerContext/sVolumeContext are the system_server-process
// PhoneWindowManager/MiuiPhoneWindowManager mContext, i.e. a per-process
// singleton, not an Activity Context. Each reassignment first unregisters the
// receiver bound to the previous Context, so there is no unmanaged owner
// hand-off; Lint cannot see that ownership-replacement pattern.
@SuppressLint("StaticFieldLeak")
object Controls {

    private var isPowerPressed = false
    private var isPowerLongPressed = false
    private var isVolumePressed = false
    private var isVolumeLongPressed = false
    private var isWaitingForPowerLongPressed = false
    private var isWaitingForVolumeLongPressed = false
    private var wasRaise2WakeEnabled = false
    private var mHandler: Handler? = null
    private var sScreenOnContext: Context? = null // BRUTAL_ALLOW:STATIC_STRONG_ANDROID_OWNER
    private var sPowerContext: Context? = null // BRUTAL_ALLOW:STATIC_STRONG_ANDROID_OWNER
    private var sPowerManager: PowerManager? = null

    private val mPowerLongPressRunnable = Runnable {
        ModuleHelper.guarded {
            if (isPowerPressed) {
                isPowerLongPressed = true
                val ctx = sPowerContext ?: return@guarded
                val pm = sPowerManager ?: return@guarded

                if (HookUtils.mWakeLock == null) {
                    HookUtils.mWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "miuizer:flashlight")
                }

                if (!isTorchEnabled(ctx) || HookUtils.mWakeLock?.isHeld == false) {
                    setTorch(ctx, true)
                    if (HookUtils.mWakeLock?.isHeld == false) HookUtils.mWakeLock?.acquire(600000)
                } else {
                    setTorch(ctx, true)
                    if (HookUtils.mWakeLock?.isHeld == true) HookUtils.mWakeLock?.release()
                }
            }
            isPowerPressed = false
            isWaitingForPowerLongPressed = false
        }
    }

    private var sVolumeContext: Context? = null // BRUTAL_ALLOW:STATIC_STRONG_ANDROID_OWNER
    private var sVolumeKeyCode = KeyEvent.KEYCODE_UNKNOWN

    private val mVolumeLongPressRunnable = Runnable {
        try {
            ModuleHelper.guarded {
                if (isVolumePressed) {
                    val ctx = sVolumeContext ?: return@guarded
                    if (!GlobalActions.isMediaActionsAllowed(ctx)) return@guarded
                    isVolumeLongPressed = true
                    when (sVolumeKeyCode) {
                        KeyEvent.KEYCODE_VOLUME_UP -> {
                            val prefMediaUp = MainModule.mPrefs.getStringAsInt("controls_volumemedia_up", 0)
                            if (prefMediaUp == 0) return@guarded
                            GlobalActions.sendDownUpKeyEvent(ctx, prefMediaUp, true)
                        }
                        KeyEvent.KEYCODE_VOLUME_DOWN -> {
                            val prefMediaDown = MainModule.mPrefs.getStringAsInt("controls_volumemedia_down", 0)
                            if (prefMediaDown == 0) return@guarded
                            GlobalActions.sendDownUpKeyEvent(ctx, prefMediaDown, true)
                        }
                    }
                }
            }
        } finally {
            isVolumePressed = false
            isWaitingForVolumeLongPressed = false
            sVolumeKeyCode = KeyEvent.KEYCODE_UNKNOWN
        }
    }

    private fun isTorchEnabled(mContext: Context): Boolean {
        return Settings.Global.getInt(mContext.contentResolver, "torch_state", 0) != 0
    }

    private fun setTorch(context: Context, state: Boolean) {
        if (state) {
            val wakeup = Settings.System.getInt(context.contentResolver, "pick_up_gesture_wakeup_mode", 0)
            wasRaise2WakeEnabled = wakeup == 1
            if (wasRaise2WakeEnabled) Settings.System.putInt(context.contentResolver, "pick_up_gesture_wakeup_mode", 0)
        }
        val intent = Intent("miui.intent.action.TOGGLE_TORCH")
        intent.putExtra("miui.intent.extra.IS_ENABLE", state)
        context.sendBroadcast(intent)
    }

    private val mScreenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            ModuleHelper.guarded("Controls.screenOnReceiver") {
                if (isTorchEnabled(context)) setTorch(context, false)
                if (HookUtils.mWakeLock != null && HookUtils.mWakeLock?.isHeld == true) HookUtils.mWakeLock?.release()
                if (wasRaise2WakeEnabled) {
                    wasRaise2WakeEnabled = false
                    Settings.System.putInt(context.contentResolver, "pick_up_gesture_wakeup_mode", 1)
                }
            }
        }
    }

    @JvmStatic
    fun PowerKeyHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.hookAllMethods("com.android.server.policy.PhoneWindowManager", lpparam.classLoader, "init", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                if (sScreenOnContext != null) {
                    try {
                        sScreenOnContext?.unregisterReceiver(mScreenOnReceiver)
                    } catch (t: Throwable) {
                        if (t is OutOfMemoryError) throw t
                    }
                }
                mContext.registerReceiver(mScreenOnReceiver, IntentFilter(Intent.ACTION_SCREEN_ON), Context.RECEIVER_NOT_EXPORTED)
                sScreenOnContext = mContext
            }
        })

        ModuleHelper.findAndHookMethod("com.android.server.policy.MiuiPhoneWindowManager", lpparam.classLoader, "interceptKeyBeforeQueueing", KeyEvent::class.java, Int::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                // Power and volkeys are pressed at the same time
                if (isVolumePressed) return
                val keyEvent = param.getArg(0) as? KeyEvent ?: return

                val keycode = keyEvent.keyCode
                val action = keyEvent.action
                val flags = keyEvent.flags

                // Ignore repeated KeyEvents simulated on Power Key Up
                if ((flags and KeyEvent.FLAG_VIRTUAL_HARD_KEY) == KeyEvent.FLAG_VIRTUAL_HARD_KEY) return
                if ((flags and KeyEvent.FLAG_FROM_SYSTEM) != KeyEvent.FLAG_FROM_SYSTEM || keycode != KeyEvent.KEYCODE_POWER) return

                // Power long press
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                val mPowerManager = XposedHelpers.getObjectField(param.thisObject, "mPowerManager") as? PowerManager ?: return
                if (mPowerManager.isInteractive) return

                if (action == KeyEvent.ACTION_DOWN) {
                    isPowerPressed = true
                    isPowerLongPressed = false

                    mHandler = XposedHelpers.getObjectField(param.thisObject, "mHandler") as? Handler
                    sPowerContext = mContext
                    sPowerManager = mPowerManager

                    val longPressDelay = (if (MainModule.mPrefs.getBoolean("controls_powerflash_delay")) ViewConfiguration.getLongPressTimeout() * 3 else ViewConfiguration.getLongPressTimeout()) + 500
                    // Post only one delayed runnable that waits for long press timeout
                    if (!isWaitingForPowerLongPressed) {
                        mHandler?.removeCallbacks(mPowerLongPressRunnable)
                        mHandler?.postDelayed(mPowerLongPressRunnable, longPressDelay.toLong())
                    }

                    isWaitingForPowerLongPressed = true
                    param.returnAndSkip(0)
                }

                if (action == KeyEvent.ACTION_UP) {
                    mHandler?.removeCallbacks(mPowerLongPressRunnable)
                    if (isPowerPressed && !isPowerLongPressed) try {
                        if (isTorchEnabled(mContext)) setTorch(mContext, false)
                        if (HookUtils.mWakeLock != null && HookUtils.mWakeLock?.isHeld == true) HookUtils.mWakeLock?.release()
                        XposedHelpers.callMethod(mPowerManager, "wakeUp", SystemClock.uptimeMillis())
                        param.returnAndSkip(0)
                    } catch (t: Throwable) {
                        if (t is OutOfMemoryError) throw t
                        XposedHelpers.log(t)
                    } else if (wasRaise2WakeEnabled && !isTorchEnabled(mContext)) {
                        wasRaise2WakeEnabled = false
                        Settings.System.putInt(mContext.contentResolver, "pick_up_gesture_wakeup_mode", 1)
                    }
                    isPowerPressed = false
                    isWaitingForPowerLongPressed = false
                }
            }
        })
    }

    @JvmStatic
    fun VolumeMediaButtonsHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.android.server.policy.MiuiPhoneWindowManager", lpparam.classLoader, "interceptKeyBeforeQueueing", KeyEvent::class.java, Int::class.javaPrimitiveType, object : MethodHook() {
            @SuppressLint("MissingPermission")
            override fun before(param: BeforeHookCallback) {
                // Power and volkeys are pressed at the same time
                if (isPowerPressed) return
                val keyEvent = param.getArg(0) as? KeyEvent ?: return

                val keycode = keyEvent.keyCode
                val action = keyEvent.action
                val flags = keyEvent.flags

                // Ignore repeated KeyEvents simulated on volume Key Up
                if ((flags and KeyEvent.FLAG_VIRTUAL_HARD_KEY) == KeyEvent.FLAG_VIRTUAL_HARD_KEY) return
                if ((flags and KeyEvent.FLAG_FROM_SYSTEM) != KeyEvent.FLAG_FROM_SYSTEM || (keycode != KeyEvent.KEYCODE_VOLUME_UP && keycode != KeyEvent.KEYCODE_VOLUME_DOWN)) return

                // Volume long press
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                val mPowerManager = XposedHelpers.getObjectField(param.thisObject, "mPowerManager") as? PowerManager ?: return
                if (mPowerManager.isInteractive) return

                if (action == KeyEvent.ACTION_DOWN) {
                    isVolumePressed = true
                    isVolumeLongPressed = false

                    mHandler = XposedHelpers.getObjectField(param.thisObject, "mHandler") as? Handler
                    sVolumeContext = mContext
                    sVolumeKeyCode = keycode

                    // Post only one delayed runnable that waits for long press timeout
                    if (mHandler != null && !isWaitingForVolumeLongPressed) {
                        mHandler?.removeCallbacks(mVolumeLongPressRunnable)
                        mHandler?.postDelayed(mVolumeLongPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                    }

                    isWaitingForVolumeLongPressed = true
                    param.returnAndSkip(0)
                }

                if (action == KeyEvent.ACTION_UP) {
                    isVolumePressed = false
                    mHandler?.removeCallbacks(mVolumeLongPressRunnable)
                    if (!isVolumeLongPressed) {
                        val am = mContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
                        val tm = mContext.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return
                        val mBroadcastWakeLock = XposedHelpers.getObjectField(param.thisObject, "mBroadcastWakeLock") as? PowerManager.WakeLock
                        var k = AudioManager.ADJUST_RAISE
                        if (keycode != KeyEvent.KEYCODE_VOLUME_UP) k = AudioManager.ADJUST_LOWER
                        mBroadcastWakeLock?.acquire(5000)
                        // If music stream is playing, adjust its volume
                        if (am.isMusicActive) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, k, 0)
                        // If voice call is active while screen off by proximity sensor, adjust its volume
                        else if (tm.isInCall) am.adjustStreamVolume(AudioManager.STREAM_VOICE_CALL, k, 0)
                        // If volume keys to wake option active, wake the device
                        else if (Settings.System.getInt(mContext.contentResolver, "volumekey_wake_screen", 0) == 1)
                            XposedHelpers.callMethod(mPowerManager, "wakeUp", SystemClock.uptimeMillis())
                        if (mBroadcastWakeLock?.isHeld == true) mBroadcastWakeLock.release()
                    }
                    param.returnAndSkip(0)
                    isWaitingForVolumeLongPressed = false
                    sVolumeKeyCode = KeyEvent.KEYCODE_UNKNOWN
                }
            }
        })
    }

    @JvmStatic
    fun VolumeMediaPlayerHook(lpparam: PackageReadyParam) {
        val mediaPlayerCls = XposedHelpers.findClass("android.media.MediaPlayer", lpparam.classLoader)
        val getAudioStreamType = mediaPlayerCls.getDeclaredMethod("getAudioStreamType").apply {
            isAccessible = true
        }
        ModuleHelper.findAndHookMethod(mediaPlayerCls, "pause", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mContext = ModuleHelper.findContext(lpparam) ?: return
                val mStreamType = (getAudioStreamType.invoke(param.thisObject) as? Number)?.toInt() ?: 0
                if (mStreamType == AudioManager.STREAM_MUSIC || mStreamType == 0x80000000.toInt()) {
                    val intent = Intent(GlobalActions.ACTION_PREFIX + "SaveLastMusicPausedTime")
                    intent.setPackage("android")
                    mContext.sendBroadcast(intent)
                }
            }
        })
    }

    @JvmStatic
    fun VolumeCursorHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("android.inputmethodservice.InputMethodService", lpparam.classLoader, "onKeyDown", Int::class.javaPrimitiveType, KeyEvent::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val ims = param.thisObject as? InputMethodService ?: return
                val code = param.getArg(0) as? Int ?: return
                if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && ims.isInputViewShown) {
                    val pkgName = Settings.Global.getString(ims.contentResolver, HookUtils.modulePkg + ".foreground.package")
                    val appsSet = MainModule.mPrefs.getStringSet("controls_volumecursor_apps")
                    if (pkgName != null && appsSet.contains(pkgName)) return
                    val swapDir = MainModule.mPrefs.getBoolean("controls_volumecursor_reverse")
                    ims.sendDownUpKeyEvents(if (code == (if (swapDir) KeyEvent.KEYCODE_VOLUME_DOWN else KeyEvent.KEYCODE_VOLUME_UP)) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
                    param.returnAndSkip(true)
                }
            }
        })

        ModuleHelper.findAndHookMethod("android.inputmethodservice.InputMethodService", lpparam.classLoader, "onKeyUp", Int::class.javaPrimitiveType, KeyEvent::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val ims = param.thisObject as? InputMethodService ?: return
                val code = param.getArg(0) as? Int ?: return
                if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && ims.isInputViewShown) {
                    val pkgName = Settings.Global.getString(ims.contentResolver, HookUtils.modulePkg + ".foreground.package")
                    val appsSet = MainModule.mPrefs.getStringSet("controls_volumecursor_apps")
                    if (pkgName == null || !appsSet.contains(pkgName))
                        param.returnAndSkip(true)
                }
            }
        })
    }

    private fun handleNavBarAction(context: Context, key: String): Boolean {
        val action = MainModule.mPrefs.getInt(key + "_action", 1)
        return if (action >= 85 && action <= 88) {
            if (GlobalActions.isMediaActionsAllowed(context)) {
                GlobalActions.sendDownUpKeyEvent(context, action, false)
            }
            true
        } else if (action == 1) {
            try {
                Toast.makeText(ModuleHelper.getModuleContext(context), R.string.controls_navbar_noaction, Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                if (t is OutOfMemoryError) throw t
            }
            false
        } else {
            GlobalActions.handleAction(context, key)
        }
    }

    private const val NAV_ICON = "customiuizer.nav.icon"
    private const val LEFT_HORIZONTAL = "custom_left_horiz"
    private const val RIGHT_HORIZONTAL = "custom_right_horiz"
    private const val LEFT_VERTICAL = "custom_left_vert"
    private const val RIGHT_VERTICAL = "custom_right_vert"

    private fun navButtonIcon(bar: View): Int =
        XposedHelpers.getAdditionalInstanceField(bar, NAV_ICON) as? Int ?: R.drawable.ic_sysbar_dot_bottomleft

    internal fun bindNavBarButtons(
        buttons: FrameLayout, vertical: Boolean, rotation: Int, margin: Int,
        module: Context, icon: Int, ripple: Constructor<*>?
    ) {
        fun bind(left: Boolean, tag: String, key: String) {
            val prefs = MainModule.mPrefs
            val existing = buttons.findViewWithTag<View>(tag) as? ImageView
            if (prefs.getInt("${key}_action", 1) <= 1 && prefs.getInt("${key}long_action", 1) <= 1) {
                if (existing != null) buttons.removeView(existing)
                return
            }
            val top = left != (rotation == Surface.ROTATION_90)
            val gravity = if (vertical) {
                Gravity.CENTER_HORIZONTAL or if (top) Gravity.TOP else Gravity.BOTTOM
            } else {
                Gravity.CENTER_VERTICAL or if (left) Gravity.START else Gravity.END
            }
            val params = existing?.layoutParams as? FrameLayout.LayoutParams
                ?: if (vertical) FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                else FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT)
            val currentMargin = when {
                vertical -> if (top) params.topMargin else params.bottomMargin
                left -> params.marginStart
                else -> params.marginEnd
            }
            if (params.gravity == gravity && currentMargin == margin) return
            params.gravity = gravity
            if (vertical) {
                params.topMargin = if (top) margin else 0
                params.bottomMargin = if (top) 0 else margin
            } else if (left) params.marginStart = margin else params.marginEnd = margin
            if (existing != null) {
                existing.layoutParams = params
                return
            }
            val button = ImageView(buttons.context)
            button.tag = tag
            button.contentDescription = module.getString(
                if (left) R.string.controls_navbarleft_title else R.string.controls_navbarright_title
            )
            button.setImageDrawable(module.getDrawable(icon))
            button.imageAlpha = 230
            if (ripple != null) ModuleHelper.guarded("Controls.navRipple") {
                button.background = ripple.newInstance(button.context, button) as? Drawable
            }
            button.setOnClickListener {
                ModuleHelper.guarded("Controls.navigationClick") { handleNavBarAction(it.context, key) }
            }
            button.setOnLongClickListener {
                ModuleHelper.guarded("Controls.navigationLongClick", false) { handleNavBarAction(it.context, key + "long") }
            }
            buttons.addView(button, if (left != vertical) 0 else buttons.childCount, params)
        }
        bind(true, if (vertical) LEFT_VERTICAL else LEFT_HORIZONTAL, "controls_navbarleft")
        bind(false, if (vertical) RIGHT_VERTICAL else RIGHT_HORIZONTAL, "controls_navbarright")
    }

    internal fun updateNavBarIcons(bar: FrameLayout, dark: Boolean) {
        val icon = if (dark) R.drawable.ic_sysbar_dot_bottomleft_dark else R.drawable.ic_sysbar_dot_bottomleft
        if (navButtonIcon(bar) == icon) return
        val module = ModuleHelper.getModuleContext(bar.context, bar.resources.configuration)
        for (tag in arrayOf(LEFT_HORIZONTAL, RIGHT_HORIZONTAL, LEFT_VERTICAL, RIGHT_VERTICAL)) {
            (bar.findViewWithTag<View>(tag) as? ImageView)?.setImageDrawable(module.getDrawable(icon))
        }
        XposedHelpers.setAdditionalInstanceField(bar, NAV_ICON, icon)
    }

    @JvmStatic
    fun NavBarButtonsHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val packageName = lpparam.packageName
        val barClass = XposedHelpers.findClassIfExists("com.android.systemui.navigationbar.NavigationBarView", loader) ?: return
        val horizontal = XposedHelpers.findFieldIfExists(barClass, "mHorizontal") ?: return
        val vertical = XposedHelpers.findFieldIfExists(barClass, "mVertical") ?: return
        val rotation = XposedHelpers.findFieldIfExists(barClass, "mCurrentRotation")
        val ripple = XposedHelpers.findConstructorExactIfExists(
            "com.android.systemui.statusbar.phone.MiuiKeyButtonRipple", loader, Context::class.java, View::class.java
        )
        val bind = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null) return
                val bar = param.thisObject as? FrameLayout ?: return
                val resources = bar.resources
                val id = resources.getIdentifier("nav_buttons", "id", packageName)
                if (id == 0) return
                val h = (horizontal.get(bar) as? ViewGroup)?.findViewById<View>(id) as? FrameLayout ?: return
                val v = (vertical.get(bar) as? ViewGroup)?.findViewById<View>(id) as? FrameLayout ?: return
                if (h === v) return
                // Both containers exist before attachment. Rotation only reverses the vertical order.
                val angle = rotation?.getInt(bar) ?: bar.display?.rotation ?: Surface.ROTATION_0
                val margin = Math.round(MainModule.mPrefs.getInt("controls_navbarmargin", 0) * resources.displayMetrics.density)
                val module = ModuleHelper.getModuleContext(bar.context, resources.configuration)
                val icon = navButtonIcon(bar)
                bindNavBarButtons(h, false, angle, margin, module, icon, ripple)
                bindNavBarButtons(v, true, angle, margin, module, icon, ripple)
            }
        }
        if (ModuleHelper.findAndHookMethod(barClass, "updateOrientationViews", bind) == null) return
        ModuleHelper.findAndHookMethod(barClass, "onConfigurationChanged", Configuration::class.java, bind)

        val transitions = XposedHelpers.findClassIfExists("com.android.systemui.navigationbar.NavigationBarTransitions", loader) ?: return
        val view = XposedHelpers.findFieldIfExists(transitions, "mView") ?: return
        ModuleHelper.findAndHookMethod(transitions, "applyDarkIntensity", Float::class.javaPrimitiveType, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null) return
                val bar = view.get(param.thisObject) as? FrameLayout ?: return
                val intensity = param.getArg(0) as? Float ?: return
                updateNavBarIcons(bar, intensity > 0.5f)
            }
        })
    }

    @SuppressLint("MissingPermission")
    private fun handleCallAction(action: Int): Boolean {
        val ctx = miuiPWMContext ?: return false
        val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
        if (!tm.isInCall) return false
        val callState = (XposedHelpers.callMethod(tm, "getCallState") as? Int) ?: 0
        if (callState == TelephonyManager.CALL_STATE_RINGING) {
            val accept = MainModule.mPrefs.getStringAsInt("controls_fingerprint_accept", 1)
            val reject = MainModule.mPrefs.getStringAsInt("controls_fingerprint_reject", 1)
            return when (action) {
                accept -> {
                    XposedHelpers.callMethod(tm, "acceptRingingCall")
                    true
                }
                reject -> {
                    XposedHelpers.callMethod(tm, "endCall")
                    true
                }
                else -> false
            }
        } else if (callState == TelephonyManager.CALL_STATE_OFFHOOK) {
            val hangup = MainModule.mPrefs.getStringAsInt("controls_fingerprint_hangup", 1)
            if (action == hangup) {
                XposedHelpers.callMethod(tm, "endCall")
                return true
            }
        }
        return MainModule.mPrefs.getBoolean("controls_fingerprintskip2")
    }

    @SuppressLint("StaticFieldLeak")
    private var miuiPWMContext: Context? = null // BRUTAL_ALLOW:STATIC_STRONG_ANDROID_OWNER
    private var miuiPWMHandler: Handler? = null
    private var hasDoubleTap = false
    private var wasScreenOn = false
    private var wasFingerprintUsed = false
    private var isFingerprintPressed = false
    private var isFingerprintLongPressed = false
    private var isFingerprintLongPressHandled = false

    private val singlePressFingerprint = Runnable {
        ModuleHelper.guarded {
            val ctx = miuiPWMContext ?: return@guarded
            val hdl = miuiPWMHandler ?: return@guarded
            hdl.removeCallbacks(longPressFingerprint)
            if (!handleCallAction(2)) GlobalActions.handleAction(ctx, "controls_fingerprint1")
        }
    }

    private val longPressFingerprint = Runnable {
        ModuleHelper.guarded {
            if (isFingerprintPressed) {
                val ctx = miuiPWMContext ?: return@guarded
                isFingerprintLongPressed = true
                isFingerprintLongPressHandled = handleCallAction(4)
                HookUtils.performStrongVibration(ctx, true)
            }
        }
    }

    @JvmStatic
    fun FingerprintEventsHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.server.policy.MiuiPhoneWindowManager", lpparam.classLoader, "processFingerprintNavigationEvent", KeyEvent::class.java, Boolean::class.javaPrimitiveType, object : MethodHook() {
            @SuppressLint("MissingPermission")
            override fun before(param: BeforeHookCallback) {
                if (MainModule.mPrefs.getBoolean("controls_fingerprintskip")) {
                    val mFocusedWindow = XposedHelpers.getObjectField(param.thisObject, "mFocusedWindow")
                    if ((param.getArg(1) as? Boolean ?: false) && mFocusedWindow != null) {
                        val ownPkg = XposedHelpers.callMethod(mFocusedWindow, "getOwningPackage") as? String
                        if ("com.android.camera" == ownPkg) return
                    }
                }

                miuiPWMContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context
                miuiPWMHandler = XposedHelpers.getObjectField(param.thisObject, "mHandler") as? Handler
                val ctx = miuiPWMContext ?: return
                val hdl = miuiPWMHandler ?: return

                val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                val isInCall = tm?.isInCall ?: false

                val keyEvent = param.getArg(0) as? KeyEvent ?: return
                if (keyEvent.keyCode != KeyEvent.KEYCODE_DPAD_CENTER || keyEvent.action != KeyEvent.ACTION_DOWN) return

                isFingerprintPressed = true
                wasScreenOn = XposedHelpers.callMethod(param.thisObject, "isScreenOnInternal") as? Boolean ?: false
                wasFingerprintUsed = Settings.System.getInt(ctx.contentResolver, "is_fingerprint_active", 0) == 1

                hasDoubleTap = false
                if (wasScreenOn && !wasFingerprintUsed) {
                    val delay = MainModule.mPrefs.getInt("controls_fingerprintlong_delay", 0)
                    if (isInCall) {
                        val accept = MainModule.mPrefs.getStringAsInt("controls_fingerprint_accept", 1)
                        val reject = MainModule.mPrefs.getStringAsInt("controls_fingerprint_reject", 1)
                        val hangup = MainModule.mPrefs.getStringAsInt("controls_fingerprint_hangup", 1)
                        hasDoubleTap = accept == 3 || reject == 3 || hangup == 3
                        if (accept == 4 || reject == 4 || hangup == 4) {
                            hdl.postDelayed(longPressFingerprint, (if (delay < 200) ViewConfiguration.getLongPressTimeout() else delay).toLong())
                        }
                    } else {
                        val dtaction = MainModule.mPrefs.getInt("controls_fingerprint2_action", 1)
                        hasDoubleTap = dtaction > 1
                        if (MainModule.mPrefs.getInt("controls_fingerprintlong_action", 1) > 1) {
                            hdl.postDelayed(longPressFingerprint, (if (delay < 200) ViewConfiguration.getLongPressTimeout() else delay).toLong())
                        }
                    }
                }

                if (XposedHelpers.getAdditionalInstanceField(param.thisObject, "touchTime") == null) {
                    XposedHelpers.setAdditionalInstanceField(param.thisObject, "touchTime", 0L)
                }
            }

            @SuppressLint("MissingPermission")
            override fun after(param: AfterHookCallback) {
                if (MainModule.mPrefs.getBoolean("controls_fingerprintskip")) {
                    val mFocusedWindow = XposedHelpers.getObjectField(param.thisObject, "mFocusedWindow")
                    if ((param.getArg(1) as? Boolean ?: false) && mFocusedWindow != null) {
                        val ownPkg = XposedHelpers.callMethod(mFocusedWindow, "getOwningPackage") as? String
                        if ("com.android.camera" == ownPkg) return
                    }
                }

                val keyEvent = param.getArg(0) as? KeyEvent ?: return
                if (keyEvent.keyCode != KeyEvent.KEYCODE_DPAD_CENTER || keyEvent.action != KeyEvent.ACTION_UP) return

                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                val mHandler = XposedHelpers.getObjectField(param.thisObject, "mHandler") as? Handler ?: return

                val lastTouchTime = XposedHelpers.getAdditionalInstanceField(param.thisObject, "touchTime") as? Long ?: 0L
                val currentTouchTime = java.lang.System.currentTimeMillis()
                XposedHelpers.setAdditionalInstanceField(param.thisObject, "touchTime", currentTouchTime)

                val delay = MainModule.mPrefs.getInt("controls_fingerprint2_delay", 50)
                val dtTimeout = if (delay < 200) ViewConfiguration.getDoubleTapTimeout() else delay
                if (wasScreenOn && !wasFingerprintUsed) {
                    if (hasDoubleTap && currentTouchTime - lastTouchTime < dtTimeout) {
                        mHandler.removeCallbacks(singlePressFingerprint)
                        mHandler.removeCallbacks(longPressFingerprint)
                        if (!handleCallAction(3)) GlobalActions.handleAction(mContext, "controls_fingerprint2")
                        wasScreenOn = false
                    } else if (isFingerprintLongPressed) {
                        if (!isFingerprintLongPressHandled) GlobalActions.handleAction(mContext, "controls_fingerprintlong")
                        isFingerprintLongPressHandled = false
                        wasScreenOn = false
                    } else {
                        mHandler.removeCallbacks(longPressFingerprint)
                        mHandler.removeCallbacks(singlePressFingerprint)
                        if (hasDoubleTap)
                            mHandler.postDelayed(singlePressFingerprint, dtTimeout.toLong())
                        else
                            mHandler.post(singlePressFingerprint)
                    }
                }

                isFingerprintLongPressed = false
                isFingerprintPressed = false
            }
        })

        val fpService = "com.android.server.biometrics.BiometricServiceBase"
        ModuleHelper.hookAllMethods(fpService, lpparam.classLoader, "startClient", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                Settings.System.putInt(mContext.contentResolver, "is_fingerprint_active", 1)
            }
        })

        ModuleHelper.hookAllMethods(fpService, lpparam.classLoader, "removeClient", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                Settings.System.putInt(mContext.contentResolver, "is_fingerprint_active", 0)
            }
        })
    }

    @SuppressLint("StaticFieldLeak")
    private var basePWMContext: Context? = null // BRUTAL_ALLOW:STATIC_STRONG_ANDROID_OWNER
    private var basePWMObject: Any? = null
    private var markShortcutTriggered: java.lang.reflect.Method? = null

    private val mBackLongPressAction = Runnable {
        try {
            val ctx = basePWMContext ?: return@Runnable
            val obj = basePWMObject ?: return@Runnable
            if (GlobalActions.handleAction(ctx, "controls_backlong")) HookUtils.performStrongVibration(ctx)
            if (MainModule.mPrefs.getInt("controls_backlong_action", 1) != 1) markShortcutTriggered?.invoke(obj)
        } catch (t: Throwable) {
            if (t is OutOfMemoryError) throw t
            XposedHelpers.log(t)
        }
    }

    private val mHomeLongPressAction = Runnable {
        try {
            val ctx = basePWMContext ?: return@Runnable
            val obj = basePWMObject ?: return@Runnable
            if (GlobalActions.handleAction(ctx, "controls_homelong")) HookUtils.performStrongVibration(ctx)
            if (MainModule.mPrefs.getInt("controls_homelong_action", 1) != 1) markShortcutTriggered?.invoke(obj)
        } catch (t: Throwable) {
            if (t is OutOfMemoryError) throw t
            XposedHelpers.log(t)
        }
    }

    private val mMenuLongPressAction = Runnable {
        try {
            val ctx = basePWMContext ?: return@Runnable
            val obj = basePWMObject ?: return@Runnable
            if (GlobalActions.handleAction(ctx, "controls_menulong")) HookUtils.performStrongVibration(ctx)
            if (MainModule.mPrefs.getInt("controls_menulong_action", 1) != 1) markShortcutTriggered?.invoke(obj)
        } catch (t: Throwable) {
            if (t is OutOfMemoryError) throw t
            XposedHelpers.log(t)
        }
    }

    @JvmStatic
    fun NavBarActionsHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.hookAllMethods("com.android.server.policy.BaseMiuiPhoneWindowManager", lpparam.classLoader, "postKeyLongPress", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (basePWMObject == null) basePWMObject = param.thisObject
                if (basePWMContext == null) basePWMContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context
                if (markShortcutTriggered == null) markShortcutTriggered = XposedHelpers.findMethodExact("com.android.server.policy.BaseMiuiPhoneWindowManager", lpparam.classLoader, "markShortcutTriggered")

                val key = param.getArg(0) as? Int ?: return
                val mHandler = XposedHelpers.getObjectField(param.thisObject, "mHandler") as? Handler ?: return
                if (key == KeyEvent.KEYCODE_BACK && MainModule.mPrefs.getInt("controls_backlong_action", 1) > 1) {
                    mHandler.postDelayed(mBackLongPressAction, ViewConfiguration.getLongPressTimeout().toLong())
                    param.returnAndSkip(null)
                } else if (key == KeyEvent.KEYCODE_HOME && MainModule.mPrefs.getInt("controls_homelong_action", 1) > 1) {
                    mHandler.postDelayed(mHomeLongPressAction, ViewConfiguration.getLongPressTimeout().toLong())
                    param.returnAndSkip(null)
                } else if (key == KeyEvent.KEYCODE_APP_SWITCH && MainModule.mPrefs.getInt("controls_menulong_action", 1) > 1) {
                    mHandler.postDelayed(mMenuLongPressAction, ViewConfiguration.getLongPressTimeout().toLong())
                    param.returnAndSkip(null)
                }
            }
        })

        ModuleHelper.hookAllMethods("com.android.server.policy.BaseMiuiPhoneWindowManager", lpparam.classLoader, "removeKeyLongPress", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val key = param.getArg(0) as? Int ?: return
                val mHandler = XposedHelpers.getObjectField(param.thisObject, "mHandler") as? Handler ?: return
                when (key) {
                    KeyEvent.KEYCODE_BACK -> mHandler.removeCallbacks(mBackLongPressAction)
                    KeyEvent.KEYCODE_HOME -> mHandler.removeCallbacks(mHomeLongPressAction)
                    KeyEvent.KEYCODE_APP_SWITCH -> mHandler.removeCallbacks(mMenuLongPressAction)
                }
            }
        })
    }

    @JvmStatic
    fun NavbarHeightRes() {
        val opt = MainModule.mPrefs.getInt("controls_navbarheight", 19)
        val heightDpi = if (opt == 19) 47 else opt
        MainModule.getResHooks().setDensityReplacement("*", "dimen", "navigation_bar_height", heightDpi.toFloat())
        MainModule.getResHooks().setDensityReplacement("*", "dimen", "navigation_bar_height_landscape", heightDpi.toFloat())
        MainModule.getResHooks().setDensityReplacement("*", "dimen", "navigation_bar_frame_height", heightDpi.toFloat())
        MainModule.getResHooks().setDensityReplacement("*", "dimen", "navigation_bar_frame_height_landscape", heightDpi.toFloat())
        MainModule.getResHooks().setDensityReplacement("*", "dimen", "navigation_bar_gesture_height", heightDpi.toFloat())
        MainModule.getResHooks().setDensityReplacement("*", "dimen", "navigation_bar_width", heightDpi.toFloat())
        MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "navigation_bar_size", heightDpi.toFloat())
    }

    @JvmStatic
    fun FingerprintHapticSuccessHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.hookAllMethods("com.android.server.biometrics.sensors.AuthenticationClient", lpparam.classLoader, "onAuthenticated", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mAuthSuccess = XposedHelpers.getBooleanField(param.thisObject, "mAuthSuccess")
                if (!mAuthSuccess) return
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return

                val ignoreSystem = MainModule.mPrefs.getBoolean("controls_fingerprintsuccess_ignore")
                val opt = MainModule.mPrefs.getString("controls_fingerprintsuccess", "1").toIntOrNull() ?: 1
                when (opt) {
                    2 -> HookUtils.performLightVibration(mContext, ignoreSystem)
                    3 -> HookUtils.performStrongVibration(mContext, ignoreSystem)
                }
            }
        })
    }

    @JvmStatic
    fun FingerprintHapticFailureHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.android.server.biometrics.sensors.AcquisitionClient", lpparam.classLoader, "vibrateError", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                param.returnAndSkip(null)
            }
        })
    }

    @JvmStatic
    fun FingerprintScreenOnHook(lpparam: SystemServerStartingParam) {
        val authClient = "com.android.server.biometrics.sensors.AuthenticationClient"
        ModuleHelper.hookAllMethods(authClient, lpparam.classLoader, "onAuthenticated", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mAuthSuccess = XposedHelpers.getBooleanField(param.thisObject, "mAuthSuccess")
                if (mAuthSuccess) return
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                val mPowerManager = mContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                if (mPowerManager.isInteractive) return
                if (!GlobalActions.commonSendAction(mContext, "WakeUp")) XposedHelpers.log("FingerprintScreenOnHook", "Failed to wake up device")
            }
        })
    }

    @JvmStatic
    fun BackGestureAreaHeightHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethodSilently("com.miui.home.recents.GestureStubView", lpparam.classLoader, "getGestureStubWindowParam", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val lp = param.result as? WindowManager.LayoutParams ?: return
                val pct = MainModule.mPrefs.getInt("controls_fsg_coverage", 60)
                lp.height = Math.round(lp.height / 60.0f * pct)
                param.result = lp
            }
        })
    }

    @JvmStatic
    fun BackGestureAreaWidthHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethodSilently("com.miui.home.recents.GestureStubView", lpparam.classLoader, "initScreenSizeAndDensity", Int::class.javaPrimitiveType, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val pct = MainModule.mPrefs.getInt("controls_fsg_width", 100)
                if (pct == 100) return
                var mGestureStubDefaultSize = XposedHelpers.getIntField(param.thisObject, "mGestureStubDefaultSize")
                var mGestureStubSize = XposedHelpers.getIntField(param.thisObject, "mGestureStubSize")
                mGestureStubDefaultSize = Math.round(mGestureStubDefaultSize * pct / 100f)
                mGestureStubSize = Math.round(mGestureStubSize * pct / 100f)
                XposedHelpers.setIntField(param.thisObject, "mGestureStubDefaultSize", mGestureStubDefaultSize)
                XposedHelpers.setIntField(param.thisObject, "mGestureStubSize", mGestureStubSize)
            }
        })

        ModuleHelper.findAndHookMethodSilently("com.miui.home.recents.GestureStubView", lpparam.classLoader, "setSize", Int::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val pct = MainModule.mPrefs.getInt("controls_fsg_width", 100)
                if (pct == 100) return
                val mGestureStubDefaultSize = XposedHelpers.getIntField(param.thisObject, "mGestureStubDefaultSize")
                val arg = param.getArg(0) as? Int ?: return
                if (arg == mGestureStubDefaultSize) return
                param.args[0] = Math.round(arg * pct / 100f)
            }
        })
    }

    @JvmStatic
    fun HideNavBarHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.phone.NavigationModeControllerExt", lpparam.classLoader, "hideNavigationBar", HookerClassHelper.returnConstant(true))
        ModuleHelper.hookAllMethods("com.android.systemui.navigationbar.NavigationBarController", lpparam.classLoader, "createNavigationBar", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (param.getArgsCount() >= 3) {
                    param.returnAndSkip(null)
                }
            }
        })
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.phone.MiuiDockIndicatorService", lpparam.classLoader, "onNavigationModeChanged", Int::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                XposedHelpers.setObjectField(param.thisObject, "mNavMode", param.getArg(0))
                if (XposedHelpers.getObjectField(param.thisObject, "mNavigationBarView") != null) {
                    XposedHelpers.callMethod(param.thisObject, "setNavigationBarView", null)
                } else {
                    XposedHelpers.callMethod(param.thisObject, "checkAndApplyNavigationMode")
                }
                param.returnAndSkip(null)
            }
        })
    }

    @JvmStatic
    fun ImeBackAltIconHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val build = XposedHelpers.findClassIfExists("miui.os.Build", loader) ?: return
        if (ModuleHelper.getStaticObjectFieldSilently(build, "IS_INTERNATIONAL_BUILD") != false) return
        val nav = XposedHelpers.findClassIfExists("com.android.systemui.navigationbar.NavigationBar", loader) ?: return
        val display = XposedHelpers.findFieldIfExists(nav, "mDisplayId") ?: return
        val hints = XposedHelpers.findFieldIfExists(nav, "mNavigationIconHints") ?: return
        val handler = XposedHelpers.findFieldIfExists(nav, "mEdgeBackGestureHandler") ?: return
        val helper = XposedHelpers.findFieldIfExists(nav, "mNavBarHelper") ?: return
        val gesture = XposedHelpers.findMethodExactIfExists(handler.type, "miuiEnableGesture") ?: return
        val shown = XposedHelpers.findMethodExactIfExists(helper.type, "isImeShown", Integer.TYPE) ?: return
        val calculate = XposedHelpers.findMethodExactIfExists(
            "com.android.systemui.shared.recents.utilities.Utilities", loader, "calculateBackDispositionHints",
            Integer.TYPE, Integer.TYPE, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType
        ) ?: return
        val apply = XposedHelpers.findMethodExactIfExists(nav, "setNavigationIconHints", Integer.TYPE) ?: return
        val checkModes = XposedHelpers.findMethodExactIfExists(nav, "checkBarModes") ?: return
        val syncFlags = XposedHelpers.findMethodExactIfExists(nav, "updateSystemUiStateFlags") ?: return
        ModuleHelper.findAndHookMethod(nav, "setImeWindowStatus", Integer.TYPE, IBinder::class.java,
            Integer.TYPE, Integer.TYPE, Boolean::class.javaPrimitiveType, object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null || param.isSkipped) return
                    val bar = param.thisObject ?: return
                    // Only domestic MIUI gestures skip the host update. The token at index 1 is not a hint.
                    if (param.getArg(0) != display.getInt(bar) || gesture.invoke(handler.get(bar)) != true) return
                    val visible = shown.invoke(helper.get(bar), param.getArg(2)) == true
                    val current = hints.getInt(bar)
                    val next = calculate.invoke(null, current, param.getArg(3), visible, visible && param.getArg(4) == true) as Int
                    if ((current xor next) and 1 == 0) return
                    apply.invoke(bar, current xor 1)
                    checkModes.invoke(bar)
                    syncFlags.invoke(bar)
                }
            })
    }

    /**
     * Hides the gestural IME dismiss/back-alt affordance after [NavigationBarView.updateNavButtonIcons]
     * has applied the ROM visibility. Proceeds exactly once via the after-hook.
     */
    @JvmStatic
    fun HideImeDismissButtonHook(lpparam: PackageReadyParam) {
        val navBarViewClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.navigationbar.NavigationBarView",
            lpparam.classLoader
        ) ?: return

        val backButtonDispatcherClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.navigationbar.buttons.ButtonDispatcher",
            lpparam.classLoader
        ) ?: return

        val navigationIconHintsField = XposedHelpers.findFieldIfExists(navBarViewClass, "mNavigationIconHints")
            ?: return
        val navBarModeField = XposedHelpers.findFieldIfExists(navBarViewClass, "mNavBarMode")
            ?: return
        val getBackButtonMethod = XposedHelpers.findMethodExactIfExists(navBarViewClass, "getBackButton")
            ?: return
        val setVisibilityMethod = XposedHelpers.findMethodExactIfExists(
            backButtonDispatcherClass,
            "setVisibility",
            Int::class.javaPrimitiveType
        ) ?: return

        ModuleHelper.findAndHookMethod(navBarViewClass, "updateNavButtonIcons", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val thisObject = param.thisObject ?: return
                val navigationIconHints = navigationIconHintsField.getInt(thisObject)
                val navBarMode = navBarModeField.getInt(thisObject)
                if (!shouldHideImeDismissButton(navigationIconHints, navBarMode)) return
                val backButton = getBackButtonMethod.invoke(thisObject) ?: return
                setVisibilityMethod.invoke(backButton, View.INVISIBLE)
            }
        })
    }

    /**
     * True when the back button is in IME-alternate mode and the nav bar is fully gestural.
     * Bit 0 of navigationIconHints is BACK_ALT; navBarMode 2 is gestural.
     */
    @JvmStatic
    internal fun shouldHideImeDismissButton(navigationIconHints: Int, navBarMode: Int): Boolean {
        return (navigationIconHints and 0x1) != 0 && navBarMode == 2
    }

    @JvmStatic
    fun PowerDoubleTapActionHook(lpparam: SystemServerStartingParam) {
        val loader = lpparam.classLoader
        val className = "com.miui.server.input.util.ShortCutActionsUtils"
        ModuleHelper.findAndHookMethod(className, loader, "triggerFunction", String::class.java, String::class.java,
            Bundle::class.java, Boolean::class.javaPrimitiveType, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val reason = param.getArg(1) as? String ?: return
                    if (reason == "double_click_volume_down") {
                        if (MainModule.mPrefs.getBoolean("controls_volumedowndt_torch") && param.getArg(0) != "turn_on_torch") {
                            param.args[0] = "turn_on_torch"
                        }
                    } else if (isPowerDoubleTapReason(reason)) {
                        val context = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                        if (GlobalActions.handleAction(context, "controls_powerdt", true)) param.returnAndSkip(true)
                    }
                }
            }) ?: return

        if (!MainModule.mPrefs.getBoolean("controls_volumedowndt_torch")) return
        // HyperOS also exposes getVolumeDownKeyLaunchCamera(): Int. Leave the camera mode intact.
        val manager = "com.android.server.policy.MiuiKeyShortcutManager"
        val enable = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (MainModule.mPrefs.getBoolean("controls_volumedowndt_torch")) param.returnAndSkip(true)
            }
        }
        if (!ModuleHelper.findAndHookMethodSilently(manager, loader, "getVolumeKeyLaunchCamera", enable)) {
            ModuleHelper.findAndHookMethodSilently(manager, loader, "isEnableVolumeDownKeyLaunchCamera", enable)
        }
    }

    internal fun isPowerDoubleTapReason(reason: String?): Boolean {
        return reason == "double_click_power" ||
            reason == "power_double_tap" ||
            reason == "double_click_power_key"
    }

    @JvmStatic
    fun NoFingerprintWakeHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.android.server.policy.MiuiPhoneWindowManager", lpparam.classLoader, "processBackFingerprintDpcenterEvent", KeyEvent::class.java, Boolean::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val isScreenOn = param.getArg(1) as? Boolean ?: return
                if (!isScreenOn) param.returnAndSkip(null)
            }
        })
    }

    @JvmStatic
    fun AssistGestureActionHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.assist.AssistManager", lpparam.classLoader, "startAssist", Bundle::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val bundle = param.getArg(0) as? Bundle ?: return
                if (bundle.getInt("triggered_by", 0) != 83 || bundle.getInt("invocation_type", 0) != 1) return
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                val pos = if (bundle.getInt("inDirection", 0) == 1) "right" else "left"
                if (GlobalActions.handleAction(mContext, "controls_fsg_assist_$pos", false, bundle)) {
                    HookUtils.performLightVibration(mContext)
                    param.returnAndSkip(null)
                }
            }
        })

        ModuleHelper.findAndHookMethod("com.android.systemui.assist.ui.DefaultUiController", lpparam.classLoader, "logInvocationProgressMetrics", Int::class.javaPrimitiveType, Float::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, HookerClassHelper.DO_NOTHING)
    }
}
