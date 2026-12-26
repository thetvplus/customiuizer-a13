package tv.withaibuild.customiuizer.mods

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context

import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.media.AudioManager
import android.os.CombinedVibration
import android.os.IBinder
import android.os.UserHandle
import android.os.VibrationAttributes
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

object SystemNotificationMoreHooks {

    @JvmStatic
    fun NoMoreIconHook(lpparam: PackageReadyParam) {
        val controller = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.phone.NotificationIconAreaController", lpparam.classLoader
        ) ?: return
        val notificationIcons = XposedHelpers.findFieldIfExists(controller, "mNotificationIcons")
        val maxDots = notificationIcons?.let { XposedHelpers.findFieldIfExists(it.type, "MAX_DOTS") }
        val updateState = notificationIcons?.let { XposedHelpers.findMethodExactIfExists(it.type, "updateState") }
        val onIconChanged = XposedHelpers.findMethodExactIfExists(
            controller, "onNotificationIconChanged", Boolean::class.javaPrimitiveType
        )
        if (notificationIcons != null && !Modifier.isStatic(notificationIcons.modifiers) &&
            maxDots != null && maxDots.type == Int::class.javaPrimitiveType && !Modifier.isStatic(maxDots.modifiers) &&
            updateState != null && updateState.returnType == Void.TYPE && onIconChanged?.returnType == Void.TYPE
        ) {
            ModuleHelper.findAndHookMethod(controller, "onNotificationIconChanged", Boolean::class.javaPrimitiveType, object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null || param.isSkipped) return
                    val icons = notificationIcons.get(param.thisObject) ?: return
                    if (maxDots.getInt(icons) <= 0) return

                    // The observer callback resets the dot limit before rendering the status bar.
                    maxDots.setInt(icons, 0)
                    updateState.invoke(icons)
                }
            })
            return
        }

        val moreIcon = XposedHelpers.findFieldIfExists(controller, "mMoreIcon") ?: return
        val forceHide = XposedHelpers.findFieldIfExists(controller, "mForceHideMoreIcon") ?: return
        if (forceHide.type != Boolean::class.javaPrimitiveType) return
        ModuleHelper.findAndHookMethod(controller, "setIconsVisibility", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (moreIcon.get(param.thisObject) != null) forceHide.setBoolean(param.thisObject, true)
            }
        })
    }

    @JvmStatic
    fun ShowNotificationsAfterUnlockHook(lpparam: PackageReadyParam) {
        val preference = "system_notifafterunlock"
        if (!MainModule.mPrefs.getBoolean(preference)) return
        val loader = lpparam.classLoader
        val booleanType = Boolean::class.javaPrimitiveType
        val nativePolicy = XposedHelpers.findMethodExactIfExists(
            "com.android.systemui.statusbar.notification.NotificationSettingsHelper",
            loader, "alwaysShowKeyguardNotifications"
        )?.takeIf { it.returnType == booleanType && Modifier.isStatic(it.modifiers) }
        val target = nativePolicy ?: XposedHelpers.findMethodExactIfExists(
            "com.android.systemui.statusbar.notification.ExpandedNotification",
            loader, "hasShownAfterUnlock"
        ) ?: return
        if (target.returnType != booleanType) return

        // The legacy getter reports the inverse condition. SystemUI owns the stored marker.
        val result = nativePolicy != null
        ModuleHelper.hookMethod(target, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped || param.result !is Boolean) return
                if (MainModule.mPrefs.getBoolean(preference)) param.result = result
            }
        })
    }

    @JvmStatic
    fun NotificationRowMenuHook(lpparam: PackageReadyParam) {
        val appInfoIconResId = MainModule.getResHooks().addResource("ic_appinfo", R.drawable.ic_appinfo12)
        val forceCloseIconResId = MainModule.getResHooks().addResource("ic_forceclose", R.drawable.ic_forceclose12)
        val openInFwIconResId = MainModule.getResHooks().addResource("ic_openinfw", R.drawable.ic_openinfw)
        val appInfoDescId = MainModule.getResHooks().addResource("miui_notification_menu_appinfo_title", R.string.system_notifrowmenu_appinfo)
        val forceCloseDescId = MainModule.getResHooks().addResource("miui_notification_menu_forceclose_title", R.string.system_notifrowmenu_forceclose)
        val openInFwDescId = MainModule.getResHooks().addResource("miui_notification_menu_openinfw_title", R.string.system_notifrowmenu_openinfw)
        MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "notification_menu_icon_padding", 0f)
        MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "miui_notification_modal_menu_margin_left_right", 3f)
        MainModule.getResHooks().setResReplacement("com.android.systemui", "drawable", "miui_notification_menu_ic_bg_active", R.drawable.miui_notification_menu_ic_bg_active)
        MainModule.getResHooks().setResReplacement("com.android.systemui", "drawable", "miui_notification_menu_ic_bg_inactive", R.drawable.miui_notification_menu_ic_bg_inactive)

        val classLoader = lpparam.classLoader
        val menuRowClass = try {
            XposedHelpers.findClass("com.android.systemui.statusbar.notification.row.MiuiNotificationMenuRow", classLoader)
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        } ?: return
        val menuItemClass = try {
            XposedHelpers.findClass("com.android.systemui.statusbar.notification.row.MiuiNotificationMenuRow.MiuiNotificationMenuItem", classLoader)
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        } ?: return

        val mContextField = XposedHelpers.findFieldIfExists(menuRowClass, "mContext")
        val mMenuItemsField = XposedHelpers.findFieldIfExists(menuRowClass, "mMenuItems")
        val mSbnField = XposedHelpers.findFieldIfExists(menuRowClass, "mSbn")
        val mParentField = XposedHelpers.findFieldIfExists(menuRowClass, "mParent")
        val mMenuMarginField = XposedHelpers.findFieldIfExists(menuRowClass, "mMenuMargin")
        val mMenuContainerField = XposedHelpers.findFieldIfExists(menuRowClass, "mMenuContainer")

        if (mContextField == null || mMenuItemsField == null || mMenuContainerField == null) return

        val menuItemConstructor = resolveNotificationMenuItemConstructor(menuItemClass, menuRowClass, classLoader)
        val getMenuViewMethod = try {
            XposedHelpers.findMethodBestMatch(menuItemClass, "getMenuView")
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        }

        val sbnClass = mSbnField?.type
        val getPackageNameMethod = sbnClass?.let {
            try {
                XposedHelpers.findMethodBestMatch(it, "getPackageName")
            } catch (t: Throwable) {
                rethrowFatal(t)
                null
            }
        }
        val getAppUidMethod = sbnClass?.let {
            try {
                XposedHelpers.findMethodBestMatch(it, "getAppUid")
            } catch (t: Throwable) {
                rethrowFatal(t)
                null
            }
        }

        val getUserIdMethod = try {
            XposedHelpers.findMethodBestMatch(UserHandle::class.java, "getUserId", Int::class.javaPrimitiveType)
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        }

        val parentClass = mParentField?.type
        val getMiniWindowTargetPkgMethod = parentClass?.let {
            try { XposedHelpers.findMethodBestMatch(it, "getMiniWindowTargetPkg") } catch (t: Throwable) {
                rethrowFatal(t)
                null
            }
        }
        val getPendingIntentMethod = parentClass?.let {
            try { XposedHelpers.findMethodBestMatch(it, "getPendingIntent") } catch (t: Throwable) {
                rethrowFatal(t)
                null
            }
        }

        val dependencyClass = XposedHelpers.findClassIfExists("com.android.systemui.Dependency", classLoader)
        val dependencyGetMethod = dependencyClass?.let {
            try { XposedHelpers.findMethodBestMatch(it, "get", Class::class.java) } catch (t: Throwable) {
                rethrowFatal(t)
                null
            }
        }

        val appMiniWindowManagerClass = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.notification.policy.AppMiniWindowManager", classLoader)
        val launchMiniWindowActivityMethod = appMiniWindowManagerClass?.let {
            try { XposedHelpers.findMethodBestMatch(it, "launchMiniWindowActivity", String::class.java, PendingIntent::class.java) } catch (t: Throwable) {
                rethrowFatal(t)
                null
            }
        }

        val modalControllerClass = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.notification.modal.ModalController", classLoader)
        val animExitModelCollapsePanelsMethod = modalControllerClass?.let {
            try { XposedHelpers.findMethodBestMatch(it, "animExitModelCollapsePanels") } catch (t: Throwable) {
                rethrowFatal(t)
                null
            }
        }

        val forceStopPackageMethod = try {
            XposedHelpers.findMethodBestMatch(ActivityManager::class.java, "forceStopPackage", String::class.java)
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        }
        val forceStopPackageAsUserMethod = try {
            XposedHelpers.findMethodBestMatch(ActivityManager::class.java, "forceStopPackageAsUser", String::class.java, Int::class.javaPrimitiveType)
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        }

        val titleId = try {
            val rIdClass = XposedHelpers.findClass("com.android.systemui.R\$id", classLoader)
            XposedHelpers.getStaticIntField(rIdClass, "modal_menu_title")
        } catch (t: Throwable) {
            rethrowFatal(t)
            0
        }

        ModuleHelper.findAndHookMethod(menuRowClass, "createMenuViews", Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, object : MethodHook() {
            @Suppress("UNCHECKED_CAST")
            override fun after(param: AfterHookCallback) {
                val mContext = mContextField.get(param.thisObject) as? Context ?: return
                val mMenuItems = mMenuItemsField.get(param.thisObject) as? ArrayList<Any> ?: return
                val mMenuContainer = mMenuContainerField.get(param.thisObject) as? LinearLayout ?: return

                if (menuItemConstructor == null || getMenuViewMethod == null) return

                val infoBtn: Any? = try {
                    menuItemConstructor.newInstance(param.thisObject, mContext, appInfoDescId, null, appInfoIconResId)
                } catch (t: Throwable) {
                    rethrowFatal(t)
                    XposedHelpers.log(t)
                    null
                }
                val forceCloseBtn: Any? = try {
                    menuItemConstructor.newInstance(param.thisObject, mContext, forceCloseDescId, null, forceCloseIconResId)
                } catch (t: Throwable) {
                    rethrowFatal(t)
                    XposedHelpers.log(t)
                    null
                }
                val openFwBtn: Any? = try {
                    menuItemConstructor.newInstance(param.thisObject, mContext, openInFwDescId, null, openInFwIconResId)
                } catch (t: Throwable) {
                    rethrowFatal(t)
                    XposedHelpers.log(t)
                    null
                }
                if (infoBtn == null || forceCloseBtn == null || openFwBtn == null) return

                val mInfoBtn = getMenuViewSafe(infoBtn, getMenuViewMethod) ?: return
                val mForceCloseBtn = getMenuViewSafe(forceCloseBtn, getMenuViewMethod) ?: return
                val mOpenFwBtn = getMenuViewSafe(openFwBtn, getMenuViewMethod) ?: return

                val menuRow = param.thisObject

                val itemClick = View.OnClickListener { view ->
                    if (view == null) return@OnClickListener

                    val currentNotification = mSbnField?.get(menuRow)
                    val pkgName = resolveString(currentNotification, getPackageNameMethod, "getPackageName")
                    val appUid = resolveInt(currentNotification, getAppUidMethod, "getAppUid") ?: 0
                    val user = resolveUser(appUid, getUserIdMethod)

                    when (view) {
                        mInfoBtn -> {
                            if (pkgName == null) return@OnClickListener
                            ModuleHelper.openAppInfo(mContext, pkgName, user)
                            mContext.sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
                        }
                        mForceCloseBtn -> {
                            if (pkgName == null) return@OnClickListener
                            val am = mContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return@OnClickListener
                            if (user != 0)
                                callMethodCompat(am, forceStopPackageAsUserMethod, "forceStopPackageAsUser", pkgName, user)
                            else
                                callMethodCompat(am, forceStopPackageMethod, "forceStopPackage", pkgName)
                            try {
                                val appName = mContext.packageManager.getApplicationLabel(mContext.packageManager.getApplicationInfo(pkgName, 0))
                                Toast.makeText(mContext, ModuleHelper.getModuleRes(mContext).getString(R.string.force_closed, appName), Toast.LENGTH_SHORT).show()
                            } catch (t: Throwable) {
                                rethrowFatal(t)
                            }
                        }
                        mOpenFwBtn -> {
                            val currentParent = mParentField?.get(menuRow)
                            val miniWindowPkg = resolveString(currentParent, getMiniWindowTargetPkgMethod, "getMiniWindowTargetPkg")
                            val notifyIntent = callMethodCompat(currentParent, getPendingIntentMethod, "getPendingIntent") as? PendingIntent
                            if (miniWindowPkg == null) return@OnClickListener
                            val appMiniWindowManager = try {
                                dependencyGetMethod?.invoke(null, appMiniWindowManagerClass)
                            } catch (t: Throwable) {
                                rethrowFatal(t)
                                null
                            } ?: return@OnClickListener
                            val modalController = try {
                                dependencyGetMethod?.invoke(null, modalControllerClass)
                            } catch (t: Throwable) {
                                rethrowFatal(t)
                                null
                            } ?: return@OnClickListener
                            callMethodCompat(modalController, animExitModelCollapsePanelsMethod, "animExitModelCollapsePanels")
                            callMethodCompat(appMiniWindowManager, launchMiniWindowActivityMethod, "launchMiniWindowActivity", miniWindowPkg, notifyIntent)
                        }
                    }
                }
                mInfoBtn.setOnClickListener(itemClick)
                mForceCloseBtn.setOnClickListener(itemClick)
                mOpenFwBtn.setOnClickListener(itemClick)

                val menuMargin = (mMenuMarginField?.get(param.thisObject) as? Int) ?: 0
                val layoutParams = LinearLayout.LayoutParams(-2, -2)
                layoutParams.leftMargin = menuMargin
                layoutParams.rightMargin = menuMargin

                mMenuItems.add(infoBtn)
                mMenuItems.add(forceCloseBtn)
                mMenuItems.add(openFwBtn)
                mMenuContainer.addView(mInfoBtn, layoutParams)
                mMenuContainer.addView(mForceCloseBtn, layoutParams)
                mMenuContainer.addView(mOpenFwBtn, layoutParams)

                val menuWidth = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    52f,
                    mContext.resources.displayMetrics
                ).toInt()

                val realTitleId = if (titleId != 0) titleId else {
                    mContext.resources.getIdentifier("modal_menu_title", "id", lpparam.packageName)
                }
                if (realTitleId != 0) {
                    for (i in 0 until mMenuItems.size) {
                        val obj = mMenuItems[i]
                        val menuView = getMenuViewSafe(obj, getMenuViewMethod) ?: continue
                        (menuView.findViewById<TextView>(realTitleId))?.maxWidth = menuWidth
                    }
                }
            }
        })
    }

    private const val ANDROID_PER_USER_RANGE = 100000

    private fun rethrowFatal(t: Throwable) {
        var current: Throwable? = t
        for (depth in 0 until 8) {
            if (current == null) return
            if (current is VirtualMachineError) throw current
            if (current is ThreadDeath) throw current
            val next = current.cause
            if (next == null || next === current) return
            current = next
        }
    }

    private fun resolveNotificationMenuItemConstructor(
        menuItemClass: Class<*>,
        menuRowClass: Class<*>,
        classLoader: ClassLoader
    ): Constructor<*>? {
        // Step 1: prefer the exact HyperOS ABI signature when the inner class type is available.
        val gutsContentClass = try {
            XposedHelpers.findClass(
                "com.android.systemui.statusbar.notification.row.NotificationGuts\$GutsContent",
                classLoader
            )
        } catch (t: Throwable) {
            rethrowFatal(t)
            null
        }
        if (gutsContentClass != null) {
            try {
                return XposedHelpers.findConstructorBestMatch(
                    menuItemClass,
                    menuRowClass,
                    Context::class.java,
                    Int::class.javaPrimitiveType,
                    gutsContentClass,
                    Int::class.javaPrimitiveType
                )
            } catch (t: Throwable) {
                rethrowFatal(t)
            }
        }

        // Step 2: bounded structural fallback. Only accept the shape
        //   (outer, Context, int, reference, int)
        // and reject ambiguity. This keeps MIUI14 (Drawable-like 4th arg) and
        // HyperOS (GutsContent-like 4th arg) compatible without ROM branching.
        val matches = menuItemClass.declaredConstructors.filter { ctor ->
            val types = ctor.parameterTypes
            types.size == 5 &&
                types[0] == menuRowClass &&
                types[1] == Context::class.java &&
                types[2] == Int::class.javaPrimitiveType &&
                !types[3].isPrimitive &&
                types[4] == Int::class.javaPrimitiveType
        }
        return when (matches.size) {
            1 -> matches[0].apply { isAccessible = true }
            else -> null
        }
    }

    private fun getMenuViewSafe(menuItem: Any?, method: Method?): View? {
        if (menuItem == null || method == null) return null
        return try {
            method.invoke(menuItem) as? View
        } catch (t: Throwable) {
            rethrowFatal(t)
            XposedHelpers.log(t)
            null
        }
    }

    private fun callMethodCompat(obj: Any?, method: Method?, name: String, vararg args: Any?): Any? {
        if (obj == null) return null
        if (method != null) {
            return try {
                method.invoke(obj, *args)
            } catch (t: Throwable) {
                rethrowFatal(t)
                XposedHelpers.log(t)
                null
            }
        }
        return try {
            if (args.isEmpty()) XposedHelpers.callMethod(obj, name) else XposedHelpers.callMethod(obj, name, *args)
        } catch (t: Throwable) {
            rethrowFatal(t)
            XposedHelpers.log(t)
            null
        }
    }

    private fun resolveString(obj: Any?, method: Method?, name: String): String? {
        return callMethodCompat(obj, method, name) as? String
    }

    private fun resolveInt(obj: Any?, method: Method?, name: String): Int? {
        return callMethodCompat(obj, method, name) as? Int
    }

    private fun resolveUser(appUid: Int, getUserIdMethod: Method?): Int {
        if (appUid == 0) return 0
        if (getUserIdMethod != null) {
            return try {
                (getUserIdMethod.invoke(null, appUid) as? Int) ?: 0
            } catch (t: Throwable) {
                rethrowFatal(t)
                XposedHelpers.log(t)
                0
            }
        }
        return appUid / ANDROID_PER_USER_RANGE
    }

    private fun checkVibration(pkgName: String, thisObject: Any): Boolean {
        return try {
            val opt = XposedHelpers.getAdditionalInstanceField(thisObject, "mVibrationMode") as? Int ?: 0
            val selectedApps = XposedHelpers.getAdditionalInstanceField(thisObject, "mVibrationApps") as? Set<*>
            val isSelected = selectedApps?.contains(pkgName) == true
            opt == 2 && !isSelected || opt == 3 && isSelected
        } catch (t: Throwable) {
            rethrowFatal(t)
            XposedHelpers.log(t)
            false
        }
    }

    @JvmStatic
    fun SelectiveVibrationHook(lpparam: SystemServerStartingParam) {
        val serviceClass = "com.android.server.vibrator.VibratorManagerService"
        val service = XposedHelpers.findClass(serviceClass, lpparam.classLoader)
        require(service.getDeclaredMethod("systemReady").returnType == Void.TYPE)
        require(service.getDeclaredMethod("vibrate", Int::class.javaPrimitiveType, String::class.java,
            CombinedVibration::class.java, VibrationAttributes::class.java, String::class.java, IBinder::class.java).returnType == Void.TYPE)
        ModuleHelper.findAndHookMethod(serviceClass, lpparam.classLoader, "systemReady", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null) return
                XposedHelpers.setAdditionalInstanceField(param.thisObject, "mVibrationMode", MainModule.mPrefs.getStringAsInt("system_vibration", 1))
                ModuleHelper.observeOwnedPreferenceChange("system.vibrationMode", param.thisObject) { owner, key ->
                    if (key == null || key.endsWith("system_vibration")) {
                        XposedHelpers.setAdditionalInstanceField(owner, "mVibrationMode", MainModule.mPrefs.getStringAsInt("system_vibration", 1))
                    }
                }

                XposedHelpers.setAdditionalInstanceField(param.thisObject, "mVibrationApps", MainModule.mPrefs.getStringSet("system_vibration_apps"))
                ModuleHelper.observeOwnedPreferenceChange("system.vibrationApps", param.thisObject) { owner, key ->
                    if (key == null || key.contains("system_vibration_apps")) {
                        XposedHelpers.setAdditionalInstanceField(owner, "mVibrationApps", MainModule.mPrefs.getStringSet("system_vibration_apps"))
                    }
                }
            }
        })

        ModuleHelper.findAndHookMethod(serviceClass, lpparam.classLoader, "vibrate", Int::class.javaPrimitiveType,
            String::class.java, CombinedVibration::class.java, VibrationAttributes::class.java, String::class.java,
            IBinder::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val pkgName = param.getArg(1) as? String ?: return
                if (checkVibration(pkgName, param.thisObject ?: return)) param.returnAndSkip(null)
            }
        })
    }

    @JvmStatic
    fun NoDuckingHook(lpparam: SystemServerStartingParam) {
        val requester = XposedHelpers.findClass("com.android.server.audio.FocusRequester", lpparam.classLoader)
        requireNoDuckingTarget(requester)
        val parent = requester.getDeclaredMethod("handleFocusLoss", Int::class.javaPrimitiveType,
            requester, Boolean::class.javaPrimitiveType)
        require(parent.returnType == Void.TYPE)
        // The parent must execute its bookkeeping and call the hooked helper even
        // when its compiled implementation previously inlined that helper.
        check(XposedHelpers.moduleInst.deoptimize(parent)) { "Cannot deoptimize audio focus loss caller" }
        ModuleHelper.hookAllMethods(requester, "frameworkHandleFocusLoss", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (MainModule.mPrefs.getBoolean("system_noducking") &&
                    param.getArg(0) == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK && param.getArg(1) != null) {
                    param.returnAndSkip(true)
                }
            }
        })
    }

    private fun requireNoDuckingTarget(requester: Class<*>) {
        val methods = requester.declaredMethods.filter { it.name == "frameworkHandleFocusLoss" }
        require(methods.size == 1 && methods[0].returnType == Boolean::class.javaPrimitiveType &&
            methods[0].parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType, requester, Boolean::class.javaPrimitiveType))) {
            "Unsupported A13 frameworkHandleFocusLoss target"
        }
    }

    @JvmStatic
    fun OrientationLockHook(lpparam: SystemServerStartingParam) {
        val windowClass = "com.android.server.wm.DisplayRotation"
        val rotMethod = "rotationForOrientation"
        ModuleHelper.hookAllMethods(windowClass, lpparam.classLoader, rotMethod, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.getArg(0) == -1) {
                    val opt = MainModule.mPrefs.getInt("qs_autorotate_state", 0)
                    var prevOrient = param.getArg(1) as? Int ?: 0
                    if (opt == 1) {
                        if (prevOrient != 0 && prevOrient != 2) prevOrient = 0
                        if (param.result == 1 || param.result == 3) param.result = prevOrient
                    } else if (opt == 2) {
                        if (prevOrient != 1 && prevOrient != 3) prevOrient = 1
                        if (param.result == 0 || param.result == 2) param.result = prevOrient
                    }
                }
            }
        })
    }

    @JvmStatic
    fun DisableAnyNotificationBlockHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("android.app.NotificationChannel", lpparam.classLoader, "isBlockable", HookerClassHelper.returnConstant(true))
        ModuleHelper.findAndHookMethod("android.app.NotificationChannel", lpparam.classLoader, "setBlockable", Boolean::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                param.args[0] = true
            }
        })
    }

    @JvmStatic
    fun DisableAnyNotificationBlockHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("android.app.NotificationChannel", lpparam.classLoader, "isBlockable", HookerClassHelper.returnConstant(true))
        ModuleHelper.findAndHookMethod("android.app.NotificationChannel", lpparam.classLoader, "setBlockable", Boolean::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                param.args[0] = true
            }
        })
    }

    @JvmStatic
    fun DisableAnyNotificationHook(lpparam: PackageReadyParam) {
        if (lpparam.packageName.contains("systemui")) {
            val NotifyManagerCls = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.notification.NotificationSettingsManager",
                lpparam.classLoader
            )
            if (NotifyManagerCls != null) {
                try {
                    XposedHelpers.setStaticBooleanField(NotifyManagerCls, "USE_WHITE_LISTS", false)
                } catch (t: Throwable) {
                    RuntimeFatality.throwIfFatal(t)
                }
            }
            ModuleHelper.findAndHookMethod("com.miui.systemui.NotificationCloudData\$Companion", lpparam.classLoader, "getFloatBlacklist", Context::class.java, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    param.returnAndSkip(ArrayList<String>())
                }
            })
        }
        ModuleHelper.hookAllMethods("miui.util.NotificationFilterHelper", lpparam.classLoader, "isNotificationForcedEnabled", HookerClassHelper.returnConstant(false))
        ModuleHelper.findAndHookMethod("miui.util.NotificationFilterHelper", lpparam.classLoader, "isNotificationForcedFor", Context::class.java, String::class.java, HookerClassHelper.returnConstant(false))
        ModuleHelper.findAndHookMethod("miui.util.NotificationFilterHelper", lpparam.classLoader, "canSystemNotificationBeBlocked", String::class.java, HookerClassHelper.returnConstant(true))
        ModuleHelper.findAndHookMethod("miui.util.NotificationFilterHelper", lpparam.classLoader, "containNonBlockableChannel", String::class.java, HookerClassHelper.returnConstant(false))
        ModuleHelper.findAndHookMethod("miui.util.NotificationFilterHelper", lpparam.classLoader, "getNotificationForcedEnabledList", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                param.returnAndSkip(HashSet<String>())
            }
        })
    }

    @JvmStatic
    fun NotificationImportanceHook(lpparam: PackageReadyParam) {
        ModuleHelper.hookAllMethods("com.android.settings.notification.BaseNotificationSettings", lpparam.classLoader, "setPrefVisible", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val pref = param.getArg(0)
                if (pref != null) {
                    val prefKey = XposedHelpers.callMethod(pref, "getKey") as? String
                    if ("importance" == prefKey) {
                        param.args[1] = true
                    }
                }
            }
        })
        ModuleHelper.findAndHookMethod("com.android.settings.notification.ChannelNotificationSettings", lpparam.classLoader, "setupChannelDefaultPrefs", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val pref = XposedHelpers.callMethod(param.thisObject, "findPreference", "importance")
                XposedHelpers.setObjectField(param.thisObject, "mImportance", pref)
                var mBackupImportance = XposedHelpers.getObjectField(param.thisObject, "mBackupImportance") as? Int ?: 0
                if (mBackupImportance > 0) {
                    val index = XposedHelpers.callMethod(pref, "findSpinnerIndexOfValue", mBackupImportance.toString()) as? Int ?: -1
                    if (index > -1) {
                        XposedHelpers.callMethod(pref, "setValueIndex", index)
                    }
                    val ImportanceListener = XposedHelpers.findClassIfExists("androidx.preference.Preference\$OnPreferenceChangeListener", lpparam.classLoader)
                    val handler = InvocationHandler { _, method, args ->
                        if (method.name == "onPreferenceChange") {
                            mBackupImportance = Integer.parseInt(args[1] as? String ?: "0")
                            XposedHelpers.setObjectField(param.thisObject, "mBackupImportance", mBackupImportance)
                            val mChannel = XposedHelpers.getObjectField(param.thisObject, "mChannel") as? NotificationChannel
                            mChannel?.importance = mBackupImportance
                            XposedHelpers.callMethod(mChannel, "lockFields", 4)
                            val mBackend = XposedHelpers.getObjectField(param.thisObject, "mBackend")
                            val mPkg = XposedHelpers.getObjectField(param.thisObject, "mPkg") as? String
                            val mUid = XposedHelpers.getObjectField(param.thisObject, "mUid") as? Int ?: 0
                            XposedHelpers.callMethod(mBackend, "updateChannel", mPkg, mUid, mChannel)
                            XposedHelpers.callMethod(param.thisObject, "updateDependents", false)
                        }
                        true
                    }
                    val mImportanceListener = Proxy.newProxyInstance(
                        lpparam.classLoader,
                        arrayOf(ImportanceListener),
                        handler
                    )
                    XposedHelpers.callMethod(pref, "setOnPreferenceChangeListener", mImportanceListener)
                }
            }
        })
    }

    @JvmStatic
    fun MaxNotificationIconsHook(lpparam: PackageReadyParam) {
        val preference = "system_maxsbicons"
        val initialLimit = MainModule.mPrefs.getStringAsInt(preference, 0)
        if (initialLimit == 0 || initialLimit < -1) return
        val visibility = XposedHelpers.findMethodExactIfExists(
            "com.android.systemui.statusbar.phone.NotificationIconContainer", lpparam.classLoader,
            "miuiShowNotificationIcons", Boolean::class.javaPrimitiveType
        ) ?: return
        if (visibility.returnType != Void.TYPE) return
        val container = visibility.declaringClass
        fun findLimitField(name: String) = XposedHelpers.findFieldIfExists(container, name)
            ?.takeIf { it.type == Int::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers) }
        val maxDots = findLimitField("MAX_DOTS") ?: return
        val maxStaticIcons = findLimitField("MAX_STATIC_ICONS") ?: return
        val lockscreenWidthLimit = findLimitField("MAX_ICONS_ON_LOCKSCREEN") ?: return
        val updateState = XposedHelpers.findMethodExactIfExists(container, "updateState") ?: return
        if (updateState.returnType != Void.TYPE) return

        ModuleHelper.hookMethod(visibility, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (param.getArg(0) != true) return
                val configuredLimit = MainModule.mPrefs.getStringAsInt(preference, 0)
                if (configuredLimit == 0 || configuredLimit < -1) return
                val limit = if (configuredLimit == -1) 999 else configuredLimit
                val icons = param.thisObject
                maxDots.setInt(icons, 3)
                maxStaticIcons.setInt(icons, limit)
                lockscreenWidthLimit.setInt(icons, limit)
                updateState.invoke(icons)
                param.returnAndSkip(null)
            }
        })
    }

    @JvmStatic
    fun MoreNotificationsHook(lpparam: PackageReadyParam) {
        val preference = "system_morenotif"
        if (!MainModule.mPrefs.getBoolean(preference)) return
        val loader = lpparam.classLoader
        val policyClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.notification.policy.NotificationCountLimitPolicy", loader
        ) ?: return
        val checkLimit = XposedHelpers.findMethodExactIfExists(
            policyClass, "checkNotificationCountLimit", String::class.java
        ) ?: return
        if (checkLimit.returnType != Void.TYPE) return
        val manager = XposedHelpers.findFieldIfExists(policyClass, "mEntryManager") ?: return
        val getAll = XposedHelpers.findMethodExactIfExists(manager.type, "getAllNotifs") ?: return
        val entryClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.notification.collection.NotificationEntry", loader
        ) ?: return
        val getSbn = XposedHelpers.findMethodExactIfExists(entryClass, "getSbn") ?: return
        val candidateFilter = XposedHelpers.findMethodExactIfExists(
            policyClass, "lambda\$checkNotificationCountLimit\$1", entryClass
        )?.takeIf { it.returnType == Boolean::class.javaPrimitiveType }
        val limit = 24

        ModuleHelper.hookMethod(checkLimit, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (!MainModule.mPrefs.getBoolean(preference)) return
                val packageName = param.getArg(0) as? String ?: return
                val policy = param.thisObject
                val entries = getAll.invoke(manager.get(policy) ?: return) as? Collection<*> ?: return

                fun exceedsLimit(filter: Method?): Boolean {
                    var count = 0
                    for (entry in entries) {
                        val sbn = getSbn.invoke(entry) as? StatusBarNotification ?: return true
                        if (sbn.packageName != packageName) continue
                        if (filter != null && filter.invoke(policy, entry) != true) continue
                        if (++count > limit) return true
                    }
                    return false
                }

                // Admission already includes the new entry. The optional ROM filter only matters
                // when the package itself has enough entries to exceed the limit.
                if (entries.size <= limit || !exceedsLimit(null) ||
                    (candidateFilter != null && !exceedsLimit(candidateFilter))
                ) {
                    param.returnAndSkip(null)
                }
            }
        })
    }

    @JvmStatic
    fun AutoDismissExpandedPopupsHook(lpparam: PackageReadyParam) {
        fun enabled() = MainModule.mPrefs.getBoolean("system_betterpopups_autoclose_expanded") &&
            !MainModule.mPrefs.getBoolean("system_betterpopups_nohide")
        if (!enabled()) return

        val phoneEntry = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.phone.HeadsUpManagerPhone\$HeadsUpEntryPhone", lpparam.classLoader
        ) ?: return
        val setExpanded = XposedHelpers.findMethodExactIfExists(phoneEntry, "setExpanded", Boolean::class.javaPrimitiveType) ?: return
        val updateEntry = XposedHelpers.findMethodExactIfExists(phoneEntry, "updateEntry", Boolean::class.javaPrimitiveType) ?: return
        val isSticky = XposedHelpers.findMethodExactIfExists(phoneEntry, "isSticky") ?: return
        if (setExpanded.returnType != Void.TYPE || updateEntry.returnType != Void.TYPE ||
            isSticky.returnType != Boolean::class.javaPrimitiveType
        ) return

        val expanded = XposedHelpers.findFieldIfExists(phoneEntry, "expanded") ?: return
        val remoteInput = XposedHelpers.findFieldIfExists(phoneEntry, "remoteInputActive") ?: return
        val menuShown = XposedHelpers.findFieldIfExists(phoneEntry, "mMenuShownPinned") ?: return
        val entry = XposedHelpers.findFieldIfExists(phoneEntry, "mEntry") ?: return
        val isRowPinned = XposedHelpers.findMethodExactIfExists(entry.type, "isRowPinned") ?: return
        val getSbn = XposedHelpers.findMethodExactIfExists(entry.type, "getSbn") ?: return
        if (expanded.type != Boolean::class.javaPrimitiveType || remoteInput.type != Boolean::class.javaPrimitiveType ||
            menuShown.type != Boolean::class.javaPrimitiveType || isRowPinned.returnType != Boolean::class.javaPrimitiveType ||
            !StatusBarNotification::class.java.isAssignableFrom(getSbn.returnType)
        ) return

        fun mayAutoDismiss(owner: Any): Boolean {
            if (!enabled() || !expanded.getBoolean(owner) || remoteInput.getBoolean(owner) ||
                menuShown.getBoolean(owner)
            ) return false
            val notificationEntry = entry.get(owner) ?: return false
            if (isRowPinned.invoke(notificationEntry) != true) return false
            val notification = (getSbn.invoke(notificationEntry) as? StatusBarNotification)?.notification ?: return false
            return notification.fullScreenIntent == null
        }

        // Other readers of isSticky manage notification lifetime and keyguard transitions.
        val updatingEntry = ThreadLocal<Any>()
        val stickyHook = ModuleHelper.hookMethod(isSticky, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped || param.result != true) return
                val owner = param.thisObject ?: return
                if (updatingEntry.get() === owner && mayAutoDismiss(owner)) param.result = false
            }
        }) ?: return
        val updateHook = ModuleHelper.hookMethod(updateEntry, object : MethodHook() {
            override fun intercept(chain: XposedInterface.Chain): Any? {
                val owner = chain.thisObject ?: return chain.proceed()
                val scoped = ModuleHelper.guarded(false) { enabled() && expanded.getBoolean(owner) }
                if (!scoped) return chain.proceed()
                val previous = updatingEntry.get()
                updatingEntry.set(owner)
                try {
                    return chain.proceed()
                } finally {
                    if (previous == null) updatingEntry.remove() else updatingEntry.set(previous)
                }
            }
        })
        if (updateHook == null) {
            ModuleHelper.guarded { stickyHook.unhook() }
            return
        }

        val expansionHook = ModuleHelper.hookMethod(setExpanded, object : MethodHook() {
            override fun intercept(chain: XposedInterface.Chain): Any? {
                val owner = chain.thisObject ?: return chain.proceed()
                val starting = chain.getArg(0) == true &&
                    ModuleHelper.guarded(false) { enabled() && !expanded.getBoolean(owner) }
                val result = chain.proceed()
                if (starting) ModuleHelper.guarded {
                    if (mayAutoDismiss(owner)) updateEntry.invoke(owner, false)
                }
                return result
            }
        })
        if (expansionHook == null) {
            ModuleHelper.guarded { updateHook.unhook() }
            ModuleHelper.guarded { stickyHook.unhook() }
        }
    }

    @JvmStatic
    fun MinimalNotificationViewHook(lpparam: PackageReadyParam) {
        val preference = "system_minimalnotifview"
        if (!MainModule.mPrefs.getBoolean(preference)) return
        val loader = lpparam.classLoader
        val entryClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.notification.collection.NotificationEntry", loader
        ) ?: return
        val decision = XposedHelpers.findMethodExactIfExists(
            "com.android.systemui.statusbar.notification.collection.legacy.LowPriorityInflationHelper",
            loader, "shouldUseLowPriorityView", entryClass
        ) ?: return
        if (decision.returnType != Boolean::class.javaPrimitiveType) return
        val getImportance = XposedHelpers.findMethodExactIfExists(entryClass, "getImportance") ?: return
        val getSbn = XposedHelpers.findMethodExactIfExists(entryClass, "getSbn") ?: return
        val groupManager = XposedHelpers.findFieldIfExists(decision.declaringClass, "mGroupManager") ?: return
        val isChildInGroup = XposedHelpers.findMethodExactIfExists(
            groupManager.type, "isChildInGroup", entryClass
        ) ?: return

        ModuleHelper.hookMethod(decision, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped || param.result != false) return
                if (!MainModule.mPrefs.getBoolean(preference)) return
                val entry = param.getArg(0) ?: return
                if (getImportance.invoke(entry) != NotificationManager.IMPORTANCE_MIN) return
                val notification = (getSbn.invoke(entry) as? StatusBarNotification)?.notification ?: return
                if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
                val groups = groupManager.get(param.thisObject) ?: return
                if (isChildInGroup.invoke(groups, entry) == false) param.result = true
            }
        })
    }

    @JvmStatic
    fun NotificationChannelSettingsHook(lpparam: PackageReadyParam) {
        val notificationUtil = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.notification.NotificationUtil", lpparam.classLoader
        ) ?: return
        val notificationClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.notification.ExpandedNotification", lpparam.classLoader
        ) ?: return
        val isHybrid = XposedHelpers.findMethodExactIfExists(notificationUtil, "isHybrid", notificationClass) ?: return
        if (isHybrid.returnType != Boolean::class.javaPrimitiveType) return

        ModuleHelper.findAndHookMethod(
            "com.android.systemui.statusbar.notification.row.MiuiNotificationMenuRow", lpparam.classLoader,
            "onClickInfoItem", Context::class.java,
            "com.android.systemui.plugins.statusbar.NotificationMenuRowPlugin\$MenuItem", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mContext = param.getArg(0) as? Context ?: return
                val entry = XposedHelpers.callMethod(XposedHelpers.getObjectField(param.thisObject, "mParent"), "getEntry")
                val id = XposedHelpers.callMethod(XposedHelpers.callMethod(entry, "getChannel"), "getId") as? String ?: return
                if (id.isBlank() || NotificationChannel.DEFAULT_CHANNEL_ID == id) return
                val notification = XposedHelpers.callMethod(entry, "getSbn")
                if (isHybrid.invoke(null, notification) as? Boolean != false) return
                val pkgName = XposedHelpers.callMethod(notification, "getPackageName") as? String ?: return
                val uid = XposedHelpers.callMethod(notification, "getAppUid") as? Int ?: return
                if (pkgName.isBlank() || uid < 0) return

                // Settings owns the public destination; use the notification profile.
                val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .setPackage("com.android.settings")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, pkgName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, id)
                try {
                    XposedHelpers.callMethod(mContext, "startActivityAsUser", intent, UserHandle.getUserHandleForUid(uid))
                } catch (t: Throwable) {
                    rethrowFatal(t)
                    XposedHelpers.log(t)
                    return
                }
                param.returnAndSkip(null)
                // After a successful launch a collapse failure must not reopen settings.
                try {
                    val modalController = XposedHelpers.callStaticMethod(
                        XposedHelpers.findClass("com.android.systemui.Dependency", lpparam.classLoader), "get",
                        XposedHelpers.findClass("com.android.systemui.statusbar.notification.modal.ModalController", lpparam.classLoader)
                    )
                    XposedHelpers.callMethod(modalController, "animExitModelCollapsePanels")
                } catch (t: Throwable) {
                    rethrowFatal(t)
                    XposedHelpers.log(t)
                }
            }
        })
    }

    @JvmStatic
    fun MuteVisibleNotificationsHook(lpparam: PackageReadyParam) {
        ModuleHelper.hookAllMethods("com.android.systemui.statusbar.notification.policy.NotificationAlertController", lpparam.classLoader, "buzzBeepBlink", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                val powerMgr = mContext.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager ?: return
                if (powerMgr.isInteractive) {
                    param.returnAndSkip(null)
                }
            }
        })
    }

    @JvmStatic
    fun BetterPopupsCenteredHook(lpparam: PackageReadyParam) {
        if (!MainModule.mPrefs.getBoolean("system_betterpopups_center")) return
        val inset = XposedHelpers.findMethodExactIfExists(
            "com.android.systemui.statusbar.policy.HeadsUpManagerInjector",
            lpparam.classLoader, "miuiHeadsUpInset", Context::class.java
        ) ?: return
        if (inset.returnType != Int::class.javaPrimitiveType) return
        ModuleHelper.hookMethod(inset, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val nativeInset = param.result as? Int ?: return
                val context = param.getArg(0) as? Context ?: return
                val resources = context.resources
                if (resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) return

                // SystemUI calls this while loading dimensions. Read the current display's resources.
                val paddingId = resources.getIdentifier("heads_up_status_bar_padding", "dimen", "com.android.systemui")
                val heightId = resources.getIdentifier("notification_max_heads_up_height", "dimen", "com.android.systemui")
                if (paddingId == 0 || heightId == 0) return
                val padding = resources.getDimensionPixelSize(paddingId)
                val popupHeight = resources.getDimensionPixelSize(heightId)
                val displayHeight = resources.displayMetrics.heightPixels
                if (padding < 0 || nativeInset < padding || popupHeight <= 0 ||
                    displayHeight <= nativeInset || popupHeight > displayHeight - nativeInset
                ) return
                val centeredInset = ((displayHeight.toLong() + nativeInset - padding - popupHeight) / 2).toInt()
                param.result = maxOf(nativeInset, centeredInset)
            }
        })
    }

    @JvmStatic
    fun WallpaperScaleLevelHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.hookAllConstructors("com.android.server.wm.WallpaperController", lpparam.classLoader, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val scale = MainModule.mPrefs.getInt("system_other_wallpaper_scale", 6) / 10.0f
                XposedHelpers.setObjectField(param.thisObject, "mMaxWallpaperScale", scale)
                ModuleHelper.observeOwnedPreferenceChange("system.wallpaperScale", param.thisObject) { owner, key ->
                    if (key == null || key.contains("system_other_wallpaper_scale")) {
                        val value = MainModule.mPrefs.getInt("system_other_wallpaper_scale", 6)
                        XposedHelpers.setObjectField(owner, "mMaxWallpaperScale", value / 10.0f)
                    }
                }
            }
        })
    }

    @JvmStatic
    fun Disable72hStrongAuthHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.android.server.locksettings.LockSettingsStrongAuth", lpparam.classLoader, "rescheduleStrongAuthTimeoutAlarm", Long::class.javaPrimitiveType, Int::class.javaPrimitiveType, HookerClassHelper.DO_NOTHING)
    }
}
