package tv.withaibuild.customiuizer.mods

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.hardware.biometrics.BiometricManager
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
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
import tv.withaibuild.customiuizer.prefs.hasVolumeMediaAction
import tv.withaibuild.customiuizer.utils.HookUtils
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Constructor
import java.util.concurrent.atomic.AtomicReference

internal fun volumeMediaPlayers(prefs: PrefMap<String, Any>): Set<String> =
    if (hasVolumeMediaAction(prefs)) prefs.getStringSet("controls_mediaplayer_apps") else emptySet()

object Controls {
    @JvmStatic
    fun VolumeMediaPlayerHook(lpparam: PackageReadyParam) {
        val mediaPlayerCls = XposedHelpers.findClass("android.media.MediaPlayer", lpparam.classLoader)
        val getAudioStreamType = mediaPlayerCls.getDeclaredMethod("getAudioStreamType").apply {
            isAccessible = true
        }
        ModuleHelper.findAndHookMethod(mediaPlayerCls, "pause", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.throwable != null) return
                val mStreamType = (getAudioStreamType.invoke(param.thisObject) as? Number)?.toInt() ?: return
                if (mStreamType == AudioManager.STREAM_MUSIC || mStreamType == 0x80000000.toInt()) {
                    val mContext = ModuleHelper.findContext(lpparam) ?: return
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

    private class NavigationPress(val key: String) {
        private val pending = AtomicReference<Task?>()

        private inner class Task(val host: Any, val handler: Handler, val context: Context, val action: Int) : Runnable {
            override fun run() {
                ModuleHelper.guarded("Controls.navLongPress") {
                    if (!pending.compareAndSet(this, null)) return@guarded
                    if (MainModule.mPrefs.getInt(key + "_action", 1) != action) return@guarded
                    if (GlobalActions.handleAction(context, key)) {
                        XposedHelpers.callMethod(host, "markShortcutTriggered")
                        HookUtils.performStrongVibration(context)
                    }
                }
            }
        }

        fun cancel(host: Any) {
            val task = pending.get() ?: return
            if (task.host === host && pending.compareAndSet(task, null)) task.handler.removeCallbacks(task)
        }

        fun post(host: Any): Boolean {
            val action = MainModule.mPrefs.getInt(key + "_action", 1)
            if (action <= 1) return false
            val handler = XposedHelpers.getObjectField(host, "mHandler") as? Handler ?: return false
            val context = XposedHelpers.getObjectField(host, "mContext") as? Context ?: return false
            val task = Task(host, handler, context, action)
            pending.getAndSet(task)?.let { it.handler.removeCallbacks(it) }
            if (handler.postDelayed(task, ViewConfiguration.getLongPressTimeout().toLong())) return true
            pending.compareAndSet(task, null)
            return false
        }
    }

    @JvmStatic
    fun NavBarActionsHook(lpparam: SystemServerStartingParam) {
        val policy = XposedHelpers.findClass("com.android.server.policy.BaseMiuiPhoneWindowManager", lpparam.classLoader)
        val back = NavigationPress("controls_backlong")
        val home = NavigationPress("controls_homelong")
        val menu = NavigationPress("controls_menulong")
        fun button(code: Any?) = when (code) {
            KeyEvent.KEYCODE_BACK -> back
            KeyEvent.KEYCODE_HOME -> home
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_APP_SWITCH -> menu
            else -> null
        }

        val remove = ModuleHelper.findAndHookMethod(policy, "removeKeyLongPress", Int::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                button(param.getArg(0))?.cancel(param.thisObject ?: return)
            }
        }) ?: return
        val post = ModuleHelper.findAndHookMethod(policy, "postKeyLongPress", Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val key = button(param.getArg(0)) ?: return
                    if (key.post(param.thisObject ?: return)) param.returnAndSkip(null)
                }
            })
        if (post == null) ModuleHelper.guarded { remove.unhook() }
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

    internal fun installFingerprintFeedback(loader: ClassLoader) {
        val prefs = MainModule.mPrefs
        val muteFailure = prefs.getBoolean("controls_fingerprintfailure")
        val feedback = prefs.getBoolean("controls_fingerprintscreen") || prefs.getStringAsInt("controls_fingerprintsuccess", 1) in 2..3
        if (!muteFailure && !feedback) return

        // Face and fingerprint share both base methods on Android 13.
        val sensors = "com.android.server.biometrics.sensors."
        val aidl = XposedHelpers.findClassIfExists(sensors + "fingerprint.aidl.FingerprintAuthenticationClient", loader)
        val hidl = XposedHelpers.findClassIfExists(sensors + "fingerprint.hidl.FingerprintAuthenticationClient", loader)
        if (aidl == null && hidl == null) return
        fun fingerprint(client: Any?) = aidl?.isInstance(client) == true || hidl?.isInstance(client) == true

        if (muteFailure) {
            ModuleHelper.findAndHookMethod(sensors + "AcquisitionClient", loader, "vibrateError", object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    if (fingerprint(param.thisObject) && MainModule.mPrefs.getBoolean("controls_fingerprintfailure")) {
                        param.returnAndSkip(null)
                    }
                }
            })
        }
        if (!feedback) return
        val client = XposedHelpers.findClassIfExists(sensors + "AuthenticationClient", loader) ?: return
        val contextField = XposedHelpers.findFieldIfExists(client, "mContext") ?: return
        val success = XposedHelpers.findFieldIfExists(client, "mAuthSuccess") ?: return
        ModuleHelper.findAndHookMethod(client, "onAuthenticated", "android.hardware.biometrics.BiometricAuthenticator\$Identifier",
            Boolean::class.javaPrimitiveType, ArrayList::class.java, object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.isSkipped || param.throwable != null || !fingerprint(param.thisObject)) return
                    val accepted = success.getBoolean(param.thisObject)
                    if (accepted != param.getArg(1)) return
                    val context = contextField.get(param.thisObject) as? Context ?: return
                    val current = MainModule.mPrefs
                    if (accepted) {
                        val ignore = current.getBoolean("controls_fingerprintsuccess_ignore")
                        when (current.getStringAsInt("controls_fingerprintsuccess", 1)) {
                            2 -> HookUtils.performLightVibration(context, ignore)
                            3 -> HookUtils.performStrongVibration(context, ignore)
                        }
                    } else if (current.getBoolean("controls_fingerprintscreen") &&
                        context.getSystemService(PowerManager::class.java)?.isInteractive == false
                    ) {
                        GlobalActions.commonSendAction(context, "WakeUp")
                    }
                }
            })
    }

    private const val GESTURE_STUB = "com.miui.home.recents.GestureStubView"

    @JvmStatic
    fun BackGestureAreaHeightHook(lpparam: PackageReadyParam) {
        val stub = XposedHelpers.findClassIfExists(GESTURE_STUB, lpparam.classLoader) ?: return
        val position = XposedHelpers.findFieldIfExists(stub, "mGestureStubPos") ?: return
        val rotation = XposedHelpers.findFieldIfExists(stub, "mRotation") ?: return
        val width = XposedHelpers.findFieldIfExists(stub, "mScreenWidth") ?: return
        val height = XposedHelpers.findFieldIfExists(stub, "mScreenHeight") ?: return
        ModuleHelper.findAndHookMethod(stub, "getGestureStubWindowParam", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.throwable != null) return
                val lp = param.result as? WindowManager.LayoutParams ?: return
                val pct = MainModule.mPrefs.getInt("pref_key_controls_fsg_coverage", 60)
                val host = param.thisObject
                if (pct == 60 || pct !in 20..95 || position.getInt(host) !in 0..1) return
                // Portrait split screen can already cover the whole display.
                val side = when (rotation.getInt(host)) {
                    Surface.ROTATION_0, Surface.ROTATION_180 -> height
                    Surface.ROTATION_90, Surface.ROTATION_270 -> width
                    else -> return
                }.getInt(host)
                if (side > 0) lp.height = Math.round(side * pct / 100f)
            }
        })
    }

    @JvmStatic
    fun BackGestureAreaWidthHook(lpparam: PackageReadyParam) {
        val stub = XposedHelpers.findClassIfExists(GESTURE_STUB, lpparam.classLoader) ?: return
        val defaultSize = XposedHelpers.findFieldIfExists(stub, "mGestureStubDefaultSize") ?: return
        val size = XposedHelpers.findFieldIfExists(stub, "mGestureStubSize") ?: return
        if (defaultSize.type != Int::class.javaPrimitiveType || size.type != Int::class.javaPrimitiveType) return
        val initialize = XposedHelpers.findMethodExactIfExists(stub, "initScreenSizeAndDensity")
        val method = initialize ?: XposedHelpers.findMethodExactIfExists(stub, "initScreenSizeAndDensity",
            Int::class.javaPrimitiveType) ?: return
        ModuleHelper.hookMethod(method, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.throwable != null) return
                val pct = MainModule.mPrefs.getInt("pref_key_controls_fsg_width", 100)
                if (pct !in 101..400) return
                val host = param.thisObject
                val original = defaultSize.getInt(host)
                val current = size.getInt(host)
                if (original <= 0 || current <= 0) return
                defaultSize.setInt(host, Math.round(original * pct / 100f))
                size.setInt(host, Math.round(current * pct / 100f))
            }
        })

        // A13 rotateGesture passes the already scaled default to setSize.
        if (initialize != null) return
        ModuleHelper.findAndHookMethodSilently(stub, "setSize", Int::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val pct = MainModule.mPrefs.getInt("pref_key_controls_fsg_width", 100)
                if (pct !in 101..400) return
                val arg = param.getArg(0) as Int
                if (arg > 0 && arg != defaultSize.getInt(param.thisObject)) param.args[0] = Math.round(arg * pct / 100f)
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

    internal fun installFingerprintWake(loader: ClassLoader) {
        val policy = XposedHelpers.findClassIfExists("com.android.server.policy.MiuiPhoneWindowManager", loader) ?: return
        val powerKey = XposedHelpers.findFieldIfExists(policy, "SUPPORT_POWERFP") ?: return
        val enrollment = XposedHelpers.findMethodExactIfExists(policy, "hasEnrolledFingerpirntForAuthentication") ?: return
        ModuleHelper.findAndHookMethod(policy, "processBackFingerprintDpcenterEvent", KeyEvent::class.java,
            Boolean::class.javaPrimitiveType, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    if (param.getArg(1) != false || (param.getArg(0) as? KeyEvent)?.action != KeyEvent.ACTION_DOWN ||
                        !MainModule.mPrefs.getBoolean("controls_fingerprintwake")) return
                    // The power sensor already checks enrollment and wakes to show lockout feedback.
                    if (!powerKey.getBoolean(null) &&
                        enrollment.invoke(param.thisObject) == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
                    ) param.returnAndSkip(null)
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
