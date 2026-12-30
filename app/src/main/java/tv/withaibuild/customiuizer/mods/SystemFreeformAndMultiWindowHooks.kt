package tv.withaibuild.customiuizer.mods

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.provider.Settings
import android.util.MiuiMultiWindowUtils
import android.util.Pair
import android.view.View
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.HookScope
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

object SystemFreeformAndMultiWindowHooks {

    val fwApps = ConcurrentHashMap<String, Pair<Float, Rect?>>()

    fun serializeFwApps(): String = fwApps.entries.joinToString("|") { (pkg, options) ->
        "$pkg:${options.first}:${options.second?.flattenToString() ?: "-"}"
    }

    fun unserializeFwApps(data: String?) {
        fwApps.clear()
        StickyWindowSettings.forEachWindow(data) { pkg, scale, bounds ->
            fwApps[pkg] = Pair(scale, bounds)
        }
    }

    fun storeFwAppsInSetting(context: Context) {
        Settings.Global.putString(context.contentResolver, StickyWindowSettings.KEY, serializeFwApps())
    }

    fun restoreFwAppsInSetting(context: Context) {
        unserializeFwApps(Settings.Global.getString(context.contentResolver, StickyWindowSettings.KEY))
    }

    private fun recentTaskPackage(supervisor: Any, service: Any, taskId: Int): String? {
        val root = XposedHelpers.getObjectField(supervisor, "mRootWindowContainer") ?: return null
        val lock = XposedHelpers.getObjectField(service, "mGlobalLock") ?: return null
        return synchronized(lock) {
            // MATCH_ATTACHED_TASK_OR_RECENT_TASKS. Mode 2 can restore or reparent the task.
            val task = XposedHelpers.callMethod(root, "anyTaskForId", taskId, 1) ?: return null
            val intent = XposedHelpers.getObjectField(task, "intent") as? Intent
            intent?.component?.packageName
        }
    }

    private fun patchActivityOptions(mContext: Context, options: ActivityOptions?, pkgName: String): ActivityOptions {
        val opt = options ?: ActivityOptions.makeBasic()
        XposedHelpers.callMethod(opt, "setLaunchWindowingMode", 5)
        XposedHelpers.callMethod(opt, "setMiuiConfigFlag", 2)

        val scale: Float
        val rect: Rect?
        val values = fwApps[pkgName]
        if (values == null || values.first == 0f || values.second == null) {
            scale = 0.7f
            rect = MiuiMultiWindowUtils.getFreeformRect(mContext)
        } else {
            scale = values.first
            rect = values.second
        }
        opt.setLaunchBounds(rect)
        try {
            val injector = XposedHelpers.callMethod(opt, "getActivityOptionsInjector")
            XposedHelpers.callMethod(injector, "setFreeformScale", scale)
        } catch (ignore: Throwable) {
            if (ignore is OutOfMemoryError || ignore is ThreadDeath || ignore is VirtualMachineError) throw ignore
            XposedHelpers.log(ignore)
        }
        return opt
    }

    @JvmStatic
    fun OpenAppInFreeFormHook(lpparam: SystemServerStartingParam) {
        val loader = lpparam.classLoader
        val requestClass = XposedHelpers.findClassIfExists("com.android.server.wm.ActivityStarter\$Request", loader) ?: return
        ModuleHelper.findAndHookMethod("com.android.server.wm.ActivityStarter", loader, "executeRequest", requestClass, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val request = param.getArg(0) ?: return
                val intent = XposedHelpers.getObjectField(request, "intent") as? Intent ?: return
                val component = intent.component ?: return
                val pkg = component.packageName
                if (pkg == "com.miui.home" || pkg == "com.android.camera" || pkg == "com.android.systemui") return
                val share = intent.action == Intent.ACTION_SEND && pkg != XposedHelpers.getObjectField(request, "callingPackage")
                val install = pkg == "com.miui.packageinstaller" &&
                    component.className.contains("com.miui.packageInstaller.NewPackageInstallerActivity")
                val weChat = pkg == "com.tencent.mm" && component.className.contains(".plugin.base.stub.WXEntryActivity")
                if (!share && !install && !weChat) return

                val prefs = MainModule.mPrefs
                if (!prefs.getBoolean("system_fw_forcein_actionsend")) return
                val apps = prefs.getObject("system_fw_forcein_actionsend_apps", null) as? Set<*>
                if (prefs.getBoolean("system_fw_forcein_actionsend_in_whitelist") != (apps?.contains(pkg) == true)) return
                val safeOptions = XposedHelpers.getObjectField(request, "activityOptions")
                if (safeOptions != null) {
                    val original = XposedHelpers.getObjectField(safeOptions, "mOriginalOptions") as? ActivityOptions
                    if (original != null && XposedHelpers.getIntField(original, "mLaunchWindowingMode") == 5) return
                }
                val service = XposedHelpers.getObjectField(param.thisObject, "mService")
                val context = XposedHelpers.getObjectField(service, "mContext") as? Context ?: return
                val options = MiuiMultiWindowUtils.getActivityOptions(context, pkg, true, false) ?: return
                XposedHelpers.callMethod(param.thisObject, "setActivityOptions", options.toBundle())
            }
        })
    }

    private class RecentWindowLaunch(val context: Context, val pkg: String, val restoring: Boolean)

    private fun prepareRecentWindow(supervisor: Any, taskId: Int, safeOptions: Any): RecentWindowLaunch? {
        // The host validates both callers and assigns the animation adapter in getOptions().
        if (XposedHelpers.getObjectField(safeOptions, "mCallerOptions") != null) return null
        val options = XposedHelpers.getObjectField(safeOptions, "mOriginalOptions") as? ActivityOptions ?: return null
        if (XposedHelpers.callMethod(options, "getLaunchRootTask") != null) return null
        val service = XposedHelpers.getObjectField(supervisor, "mService") ?: return null
        val pkg = recentTaskPackage(supervisor, service, taskId) ?: return null
        if (StickyWindowSettings.isBlocked(pkg)) return null
        val floating = XposedHelpers.callMethod(options, "getLaunchWindowingMode") == 5
        val restoring = fwApps.containsKey(pkg)
        if (floating == restoring) return null
        val context = XposedHelpers.getObjectField(service, "mContext") as? Context ?: return null
        if (restoring) patchActivityOptions(context, options, pkg)
        return RecentWindowLaunch(context, pkg, restoring)
    }

    @JvmStatic
    fun StickyFloatingWindowsHook(lpparam: SystemServerStartingParam) {
        val loader = lpparam.classLoader
        val stackType = XposedHelpers.findClassIfExists("com.android.server.wm.MiuiFreeFormActivityStack", loader) ?: return
        ModuleHelper.hookAllMethods("com.android.server.wm.ActivityStarterInjector", loader, "modifyLaunchActivityOptionIfNeed", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.throwable != null || !Modifier.isPublic(param.member.modifiers) || param.getArgsCount() <= 5) return
                val intent = param.getArg(5) as? Intent ?: return
                val pkgName = intent.component?.packageName ?: return
                val mContext: Context? = try {
                    XposedHelpers.getObjectField(param.getArg(0), "mContext") as? Context
                } catch (ignore: Throwable) {
                    if (ignore is OutOfMemoryError || ignore is ThreadDeath || ignore is VirtualMachineError) throw ignore
                    val mService = XposedHelpers.getObjectField(param.getArg(0), "mService")
                    XposedHelpers.getObjectField(mService, "mContext") as? Context
                }
                if (mContext == null || StickyWindowSettings.isBlocked(pkgName)) return

                val options = param.result as? ActivityOptions
                val windowingMode = if (options == null) -1 else XposedHelpers.callMethod(options, "getLaunchWindowingMode") as? Int ?: -1

                if (windowingMode != 5 && fwApps.containsKey(pkgName)) {
                    try {
                        param.result = patchActivityOptions(mContext, options, pkgName)
                    } catch (t: Throwable) {
                        if (t is OutOfMemoryError || t is ThreadDeath || t is VirtualMachineError) throw t
                        XposedHelpers.log(t)
                    }
                } else if (windowingMode == 5) {
                    rememberWindow(mContext, pkgName)
                }
            }
        })

        ModuleHelper.hookAllMethods("com.android.server.wm.ActivityTaskSupervisor", loader, "startActivityFromRecents", object : MethodHook() {
            override fun intercept(chain: XposedInterface.Chain): Any? {
                if (chain.args.size != 4) return chain.proceed()
                val supervisor = chain.thisObject ?: return chain.proceed()
                val taskId = chain.getArg(2) as? Int ?: return chain.proceed()
                val safeOptions = chain.getArg(3) ?: return chain.proceed()
                val launch = ModuleHelper.guarded<RecentWindowLaunch?>("sticky.prepare", null) {
                    prepareRecentWindow(supervisor, taskId, safeOptions)
                } ?: return chain.proceed()
                val result = chain.proceed()
                // SDK 33 ActivityManager.isStartResultSuccessful excludes cancellation and abort results.
                if (result is Int && result in 0..99) ModuleHelper.guarded("sticky.started") {
                    if (launch.restoring) {
                        val intent = Intent(StickyWindowSettings.DISMISS_RECENTS).setPackage("com.miui.home")
                        launch.context.sendBroadcast(intent.putExtra("package", launch.pkg))
                    } else {
                        rememberWindow(launch.context, launch.pkg)
                    }
                }
                return result
            }
        })

        val automatic = AutomaticFullscreen(stackType)
        val pointer = "com.android.server.wm.MiuiFreeFormGesturePointerEventListener"
        ModuleHelper.hookAllMethods(pointer, loader, "startFullScreenFromFreeFormAnimation", automatic)
        ModuleHelper.hookAllMethods(pointer, loader, "startFullScreenFromSmallAnimation", automatic)
        ModuleHelper.hookAllMethods("com.android.server.wm.MiuiFreeFormWindowMotionHelper", loader, "startGestureAnimation", automatic.dispatch)
        ModuleHelper.hookAllMethods("com.android.server.wm.MiuiFreeFormWindowController", loader, "startContentAnimation", automatic.dispatch)

        val controller = "com.android.server.wm.MiuiFreeFormGestureController"
        val legacy = XposedHelpers.findMethodExactIfExists(controller, loader, "notifyFullScreenWidnowModeStart",
            Int::class.javaPrimitiveType, stackType, Boolean::class.javaPrimitiveType)
        val fullscreen = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                // Both ROM families delegate the two-argument overload to the three-argument one.
                if (param.getArgsCount() != 3) return
                val stack = param.getArg(1) ?: return
                val fromAnimation = XposedHelpers.removeAdditionalInstanceField(stack, AUTOMATIC_FULLSCREEN)
                // resetStateBeforEnterSplit passes true, even though it shares this callback.
                if (fromAnimation == true || param.getArg(2) != false || param.isSkipped || param.throwable != null) return
                val pkg = XposedHelpers.callMethod(stack, "getStackPackageName") as? String ?: return
                if (StickyWindowSettings.isBlocked(pkg) || !fwApps.containsKey(pkg)) return
                val service = XposedHelpers.getObjectField(param.thisObject, "mService")
                val context = XposedHelpers.getObjectField(service, "mContext") as? Context ?: return
                if (fwApps.remove(pkg) != null) storeFwAppsInSetting(context)
            }
        }
        if (legacy != null) {
            ModuleHelper.hookAllMethods(controller, loader, "notifyFullScreenWidnowModeStart", fullscreen)
        } else {
            ModuleHelper.hookAllMethods(controller, loader, "notifyFullScreenWindowModeStart", fullscreen)
        }

        ModuleHelper.hookAllMethods("com.android.server.wm.ActivityTaskManagerService", loader, "launchSmallFreeFormWindow", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.throwable != null) return
                val service = param.thisObject ?: return
                val info = param.getArg(0) ?: return
                val stack = windowStack(service, XposedHelpers.getIntField(info, "taskId")) ?: return
                val pkg = XposedHelpers.callMethod(stack, "getStackPackageName") as? String ?: return
                if (StickyWindowSettings.isBlocked(pkg)) return
                val context = XposedHelpers.getObjectField(service, "mContext") as? Context ?: return
                rememberWindow(context, pkg)
            }
        })

        ModuleHelper.findAndHookMethod("com.android.server.wm.ActivityTaskManagerService", loader, "onSystemReady", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.throwable != null) return
                val context = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                restoreFwAppsInSetting(context)
            }
        })

        ModuleHelper.findAndHookMethod("com.android.server.wm.ActivityTaskManagerService", loader, "resizeTask",
            Int::class.javaPrimitiveType, Rect::class.java, Int::class.javaPrimitiveType, object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.isSkipped || param.throwable != null || param.result !is Boolean || fwApps.isEmpty()) return
                    val service = param.thisObject ?: return
                    val bounds = param.getArg(1) as? Rect ?: return
                    if (bounds.isEmpty) return
                    saveWindowBounds(service, param.getArg(0) as Int, bounds)
                }
            })
    }

    private fun rememberWindow(context: Context, pkg: String) {
        if (fwApps.containsKey(pkg)) return
        if (fwApps.putIfAbsent(pkg, Pair(0f, null)) == null) storeFwAppsInSetting(context)
    }

    private fun windowStack(service: Any, taskId: Int): Any? {
        val manager = XposedHelpers.getObjectField(service, "mMiuiFreeFormManagerService") ?: return null
        return XposedHelpers.callMethod(manager, "getMiuiFreeFormActivityStack", taskId)
    }

    private fun saveWindowBounds(service: Any, taskId: Int, bounds: Rect) {
        val context = XposedHelpers.getObjectField(service, "mContext") as? Context ?: return
        val lock = XposedHelpers.getObjectField(service, "mGlobalLock") ?: return
        synchronized(lock) {
            val stack = windowStack(service, taskId) ?: return
            if (XposedHelpers.getAdditionalInstanceField(stack, AUTOMATIC_FULLSCREEN) == true) return
            val task = XposedHelpers.getObjectField(stack, "mTask") ?: return
            if (XposedHelpers.callMethod(task, "inFreeformWindowingMode") != true) return
            // Task.resize may return false after applying the bounds and relaunching the activity.
            if (XposedHelpers.callMethod(task, "getRequestedOverrideBounds") != bounds) return
            val pkg = XposedHelpers.callMethod(stack, "getStackPackageName") as? String ?: return
            val previous = fwApps[pkg] ?: return
            if (StickyWindowSettings.isBlocked(pkg)) return
            val scale = XposedHelpers.callMethod(stack, "getFreeFormScale") as? Float ?: return
            if (!scale.isFinite() || scale <= 0f || (previous.first == scale && previous.second == bounds)) return
            if (!fwApps.replace(pkg, previous, Pair(scale, Rect(bounds)))) return
        }
        storeFwAppsInSetting(context)
    }

    private const val AUTOMATIC_FULLSCREEN = "sticky.automaticFullscreen"

    // Automatic requests can be ignored, posted to a Handler or dispatched immediately.
    // Mark only the stack that actually starts an animation. A manual gesture supersedes it.
    private class AutomaticFullscreen(private val stackType: Class<*>) : MethodHook() {
        private val scope = HookScope()

        override fun intercept(chain: XposedInterface.Chain): Any? {
            if (fwApps.isEmpty()) return chain.proceed()
            val stack = chain.args.firstOrNull()?.takeIf(stackType::isInstance) ?: return chain.proceed()
            return try {
                scope.proceed(chain, stack)
            } catch (failure: Throwable) {
                XposedHelpers.removeAdditionalInstanceField(stack, AUTOMATIC_FULLSCREEN)
                throw failure
            }
        }

        val dispatch = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val stack = stackOf(param) ?: return
                if (scope.owns(stack)) {
                    XposedHelpers.setAdditionalInstanceField(stack, AUTOMATIC_FULLSCREEN, true)
                } else {
                    XposedHelpers.removeAdditionalInstanceField(stack, AUTOMATIC_FULLSCREEN)
                }
            }

            override fun after(param: AfterHookCallback) {
                if (param.throwable == null && !param.isSkipped) return
                val stack = stackOf(param) ?: return
                XposedHelpers.removeAdditionalInstanceField(stack, AUTOMATIC_FULLSCREEN)
            }

            private fun stackOf(param: HookerClassHelper.HookCallback): Any? {
                val count = param.getArgsCount()
                if (count != 2 && count != 4) return null
                return param.getArg(count - 1)?.takeIf(stackType::isInstance)
            }
        }
    }

    @JvmStatic
    fun MessagingStyleLinesHook(lpparam: PackageReadyParam) {
        ModuleHelper.hookAllConstructors("com.android.systemui.statusbar.notification.NotificationMessagingTemplateViewWrapper", lpparam.classLoader, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mMessagingLinearLayout = XposedHelpers.getObjectField(param.thisObject, "mMessagingLinearLayout")
                val mMaxDisplayedLines = XposedHelpers.getIntField(mMessagingLinearLayout, "mMaxDisplayedLines")
                if (mMaxDisplayedLines == Integer.MAX_VALUE) {
                    XposedHelpers.callMethod(mMessagingLinearLayout, "setMaxDisplayedLines", MainModule.mPrefs.getInt("system_messagingstylelines", Integer.MAX_VALUE))
                }
            }
        })
    }

    @JvmStatic
    fun MultiWindowPlusHook(lpparam: SystemServerStartingParam) {
        MainModule.getResHooks().setResReplacement("android", "array", "miui_resize_black_list", R.array.miui_resize_black_list)
        MainModule.getResHooks().setResReplacement("com.miui.rom", "array", "miui_resize_black_list", R.array.miui_resize_black_list)
        val AtmClass = XposedHelpers.findClassIfExists("com.android.server.wm.ActivityTaskManagerServiceImpl", lpparam.classLoader)
        if (AtmClass != null) {
            ModuleHelper.findAndHookMethod(AtmClass, "updateResizeBlackList", Context::class.java, HookerClassHelper.DO_NOTHING)
            ModuleHelper.findAndHookMethod(AtmClass, "getSplitScreenBlackListFromXml", HookerClassHelper.DO_NOTHING)
            ModuleHelper.findAndHookMethod(AtmClass, "inResizeBlackList", String::class.java, HookerClassHelper.returnConstant(false))
        }
    }

    @JvmStatic
    fun MultiWindowPlusHook(lpparam: PackageReadyParam) {
        if (lpparam.packageName != "com.miui.home") return
        val loader = lpparam.classLoader
        val task = XposedHelpers.findClassIfExists("com.android.systemui.shared.recents.model.Task", loader) ?: return
        val menu = XposedHelpers.findClassIfExists("com.miui.home.recents.views.RecentMenuView", loader) ?: return
        val config = XposedHelpers.findClassIfExists("com.miui.home.launcher.DeviceConfig", loader) ?: return
        val supported = XposedHelpers.findMethodExactIfExists(config, "supportsMultiWindowAndNotInSecuritySpace") ?: return
        val selecting = XposedHelpers.findMethodExactIfExists(config, "isInSplitSelectState") ?: return
        val current = XposedHelpers.findFieldIfExists(menu, "mTask") ?: return
        val key = XposedHelpers.findFieldIfExists(task, "key") ?: return
        val remote = XposedHelpers.findFieldIfExists(key.type, "isWorldCirculate") ?: return
        val grouped = XposedHelpers.findMethodExactIfExists(task, "hasMultipleTasks") ?: return
        val split = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.result != false || param.throwable != null) return
                val inMenu = menu.isInstance(param.thisObject)
                val item = (if (inMenu) current.get(param.thisObject) else param.thisObject) ?: return
                if (remote.getBoolean(key.get(item) ?: return) || grouped.invoke(item) != false) return
                if (supported.invoke(null) != true || (inMenu && selecting.invoke(null) != false)) return
                param.result = true
            }
        }
        ModuleHelper.findAndHookMethod(task, "isSupportSplit", split)
        ModuleHelper.findAndHookMethod(menu, "isSupportMultiWindow", split)

        // The Task overload rejects grouped, remote and casting tasks before consulting
        // package support. Keep those checks and the native async menu update.
        val utils = XposedHelpers.findClassIfExists("com.miui.home.launcher.RecentsAndFSGestureUtils", loader) ?: return
        val scope = HookScope()
        val support = ModuleHelper.findAndHookMethod(utils, "canTaskEnterSmallWindow", Context::class.java,
            String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    if (scope.owns(param.getArg(1)) && supported.invoke(null) == true) param.returnAndSkip(true)
                }
            }) ?: return
        val caller = ModuleHelper.findAndHookMethod(utils, "canTaskEnterSmallWindow", Context::class.java,
            task, String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, object : MethodHook() {
                override fun intercept(chain: XposedInterface.Chain) = scope.proceed(chain, chain.getArg(2))
            })
        if (caller == null) support.unhook()
    }

    private fun DisableFloatingWindowBlacklistHook(cl: ClassLoader) {
        val adapter = "android.util.MiuiMultiWindowAdapter"
        val camera = "com.android.camera"
        val cameraOnly = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val result = param.result as? List<*> ?: return
                // The framework may return its own shared list. Do not edit it after its lock is released.
                if (result.size != 1 || result[0] != camera) param.result = arrayListOf(camera)
            }
        }
        ModuleHelper.findAndHookMethodSilently(adapter, cl, "getStartFromFreeformBlackListFromCloud", Context::class.java, cameraOnly)
        ModuleHelper.findAndHookMethod(adapter, cl, "getFreeformBlackList", cameraOnly)
        ModuleHelper.findAndHookMethod(adapter, cl, "getFreeformBlackListFromCloud", Context::class.java, cameraOnly)
        ModuleHelper.findAndHookMethod(adapter, cl, "setFreeformBlackList", List::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                param.args[0] = arrayListOf(camera)
            }
        })
        val utils = "android.util.MiuiMultiWindowUtils"
        ModuleHelper.findAndHookMethod(utils, cl, "isForceResizeable", HookerClassHelper.returnConstant(true))
        ModuleHelper.findAndHookMethodSilently(utils, cl, "isPkgMainActivityResizeable", Context::class.java,
            String::class.java, HookerClassHelper.returnConstant(true))
    }

    @JvmStatic
    fun DisableSideBarSuggestionHook(lpparam: PackageReadyParam) {
        DisableFloatingWindowBlacklistHook(lpparam.classLoader)
    }

    @JvmStatic
    fun NoFloatingWindowBlacklistHook(lpparam: SystemServerStartingParam) {
        MainModule.getResHooks().setResReplacement("android", "array", "freeform_black_list", R.array.miui_resize_black_list)
        MainModule.getResHooks().setResReplacement("com.miui.rom", "array", "freeform_black_list", R.array.miui_resize_black_list)
        DisableFloatingWindowBlacklistHook(lpparam.classLoader)
        ModuleHelper.findAndHookMethod("com.android.server.wm.MiuiFreeformServicesUtils", lpparam.classLoader, "supportsFreeform", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                param.returnAndSkip(true)
            }
        })
    }

    @JvmStatic
    fun BetterPopupsAllowFloatHook(lpparam: PackageReadyParam) {
        val enabledKey = "system_betterpopups_allowfloat"
        if (!MainModule.mPrefs.getBoolean(enabledKey)) return
        val canSlide = XposedHelpers.findMethodExactIfExists(
            "com.android.systemui.statusbar.notification.NotificationSettingsManager",
            lpparam.classLoader, "canSlide", String::class.java
        ) ?: return
        if (canSlide.returnType != Boolean::class.javaPrimitiveType) return
        ModuleHelper.hookMethod(canSlide, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped || param.result !is Boolean) return
                val pkgName = param.getArg(0) as? String ?: return
                val prefs = MainModule.mPrefs
                if (!prefs.getBoolean(enabledKey)) return
                val values = prefs.asMap()
                val allowed = values["system_betterpopups_allowfloat_apps"] as? Set<*>
                val denied = values["system_betterpopups_allowfloat_apps_black"] as? Set<*>
                if (allowed?.contains(pkgName) == true) param.result = true
                else if (denied?.contains(pkgName) == true) param.result = false
            }
        })
    }

    @JvmStatic
    fun SecureControlCenterHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethodSilently("com.android.keyguard.utils.MiuiKeyguardUtils", lpparam.classLoader, "supportExpandableStatusbarUnderKeyguard", HookerClassHelper.returnConstant(false))
        ModuleHelper.hookAllMethods("com.android.systemui.controlcenter.policy.ControlCenterControllerImpl", lpparam.classLoader, "onContentChanged", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val key = param.getArg(0) as? String ?: return
                if ("expandable_under_lock_screen" == key) {
                    param.args[1] = "0"
                }
            }
        })
    }
}
