package tv.withaibuild.customiuizer.mods

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import android.util.MiuiMultiWindowUtils
import android.util.Pair
import android.view.View
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.mods.utils.HookScope
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.HookUtils
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

object SystemFreeformAndMultiWindowHooks {

    val fwApps = ConcurrentHashMap<String, Pair<Float, Rect?>>()

    fun serializeFwApps(): String {
        val data = StringBuilder()
        for ((key, value) in fwApps) {
            data.append(key).append(":").append(value.first).append(":")
            data.append(value.second?.flattenToString() ?: "-").append("|")
        }
        return data.toString().replaceFirst(Regex("\\|$"), "")
    }

    fun unserializeFwApps(data: String?) {
        fwApps.clear()
        if (data == null || "" == data) return
        val dataArr = data.split('|')
        for (appData in dataArr) {
            if ("" == appData) continue
            val appDataArr = appData.split(":")
            fwApps[appDataArr[0]] = Pair(appDataArr[1].toFloat(), if ("-" == appDataArr[2]) null else Rect.unflattenFromString(appDataArr[2]))
        }
    }

    fun storeFwAppsInSetting(context: Context) {
        Settings.Global.putString(context.contentResolver, HookUtils.modulePkg + ".fw.apps", serializeFwApps())
    }

    fun restoreFwAppsInSetting(context: Context) {
        unserializeFwApps(Settings.Global.getString(context.contentResolver, HookUtils.modulePkg + ".fw.apps"))
    }

    fun getTaskPackageName(thisObject: Any, taskId: Int): String? {
        return getTaskPackageName(thisObject, taskId, false, null)
    }

    fun getTaskPackageName(thisObject: Any, taskId: Int, options: ActivityOptions?): String? {
        return getTaskPackageName(thisObject, taskId, options != null, options)
    }

    fun getTaskPackageName(thisObject: Any, taskId: Int, withOptions: Boolean, options: ActivityOptions?): String? {
        val mRootWindowContainer = XposedHelpers.getObjectField(thisObject, "mRootWindowContainer") ?: return null
        val task = if (withOptions) {
            XposedHelpers.callMethod(mRootWindowContainer, "anyTaskForId", taskId, 2, options, true)
        } else {
            XposedHelpers.callMethod(mRootWindowContainer, "anyTaskForId", taskId, 0)
        } ?: return null
        val intent = XposedHelpers.getObjectField(task, "intent") as? Intent
        return intent?.component?.packageName
    }

    private fun patchActivityOptions(mContext: Context, options: ActivityOptions?, pkgName: String): ActivityOptions {
        var opt = options ?: ActivityOptions.makeBasic()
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

    @JvmStatic
    fun StickyFloatingWindowsHook(lpparam: SystemServerStartingParam) {
        val fwBlackList = listOf("com.miui.securitycenter", "com.miui.home", "com.android.camera")

        ModuleHelper.hookAllMethods("com.android.server.wm.ActivityStarterInjector", lpparam.classLoader, "modifyLaunchActivityOptionIfNeed", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || !Modifier.isPublic(param.member.modifiers) || param.getArgsCount() <= 5) return
                val intent = param.getArg(5) as? Intent ?: return
                val pkgName = intent.component?.packageName ?: return
                val mContext: Context? = try {
                    XposedHelpers.getObjectField(param.getArg(0), "mContext") as? Context
                } catch (ignore: Throwable) {
                    if (ignore is OutOfMemoryError || ignore is ThreadDeath || ignore is VirtualMachineError) throw ignore
                    val mService = XposedHelpers.getObjectField(param.getArg(0), "mService")
                    XposedHelpers.getObjectField(mService, "mContext") as? Context
                }
                if (mContext == null || fwBlackList.contains(pkgName)) return

                val options = param.result as? ActivityOptions
                val windowingMode = if (options == null) -1 else XposedHelpers.callMethod(options, "getLaunchWindowingMode") as? Int ?: -1

                if (windowingMode != 5 && fwApps.containsKey(pkgName)) {
                    try {
                        param.result = patchActivityOptions(mContext, options, pkgName)
                    } catch (t: Throwable) {
                        if (t is OutOfMemoryError || t is ThreadDeath || t is VirtualMachineError) throw t
                        XposedHelpers.log(t)
                    }
                } else if (windowingMode == 5 && !fwApps.containsKey(pkgName)) {
                    fwApps[pkgName] = Pair(0f, null)
                    storeFwAppsInSetting(mContext)
                }
            }
        })

        ModuleHelper.hookAllMethods("com.android.server.wm.ActivityTaskSupervisor", lpparam.classLoader, "startActivityFromRecents", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.getArgsCount() != 4) return
                val safeOptions = param.getArg(3) ?: return
                val pkg = XposedHelpers.removeAdditionalInstanceField(safeOptions, "startPackageName") as? String ?: return
                if (param.throwable != null || (param.result as? Int ?: return) < 0) return
                val service = XposedHelpers.getObjectField(param.thisObject, "mService")
                val context = XposedHelpers.getObjectField(service, "mContext") as? Context ?: return
                if (fwApps.putIfAbsent(pkg, Pair(0f, null)) == null) storeFwAppsInSetting(context)
            }

            override fun before(param: BeforeHookCallback) {
                if (param.getArgsCount() != 4) return
                val safeOptions = param.getArg(3) ?: return
                val options = XposedHelpers.callMethod(safeOptions, "getOptions", param.thisObject) as? ActivityOptions
                if (options != null) {
                    val windowToken = XposedHelpers.callMethod(options, "getLaunchRootTask")
                    if (windowToken != null) return
                }
                val pkgName = getTaskPackageName(param.thisObject ?: return, param.getArg(2) as? Int ?: return, options)
                if (pkgName == null || fwBlackList.contains(pkgName)) return
                val windowingMode = if (options == null) -1 else XposedHelpers.callMethod(options, "getLaunchWindowingMode") as? Int ?: -1
                if (windowingMode == 5) {
                    if (!fwApps.containsKey(pkgName)) XposedHelpers.setAdditionalInstanceField(safeOptions, "startPackageName", pkgName)
                } else if (fwApps.containsKey(pkgName)) {
                    val mService = XposedHelpers.getObjectField(param.thisObject, "mService")
                    val mContext = XposedHelpers.getObjectField(mService, "mContext") as? Context ?: return
                    val patched = patchActivityOptions(mContext, options, pkgName)
                    XposedHelpers.setObjectField(safeOptions, "mOriginalOptions", patched)
                    val intent = Intent(GlobalActions.ACTION_PREFIX + "dismissRecentsWhenFreeWindowOpen")
                    intent.putExtra("package", pkgName)
                    mContext.sendBroadcast(intent)
                }
            }
        })

        ModuleHelper.findAndHookMethod("com.android.server.wm.MiuiFreeFormGestureController\$FreeFormReceiver", lpparam.classLoader, "onReceive", Context::class.java, Intent::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val intent = param.getArg(1) as? Intent ?: return
                val action = intent.action
                if ("miui.intent.action_launch_fullscreen_from_freeform" == action) {
                    val parentThis = XposedHelpers.getSurroundingThis(param.thisObject)
                    XposedHelpers.setAdditionalInstanceField(parentThis, "skipFreeFormStateClear", true)
                }
            }
        })

        val controller = "com.android.server.wm.MiuiFreeFormGestureController"
        val legacy = XposedHelpers.findMethodExactIfExists(controller, lpparam.classLoader, "notifyFullScreenWidnowModeStart",
            Integer.TYPE, "com.android.server.wm.MiuiFreeFormActivityStack", java.lang.Boolean.TYPE)
        val fullscreen = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                // Both ROM families delegate the two-argument overload to the three-argument one.
                if (param.getArgsCount() != 3 || param.getArg(2) !is Boolean) return
                val skip = XposedHelpers.removeAdditionalInstanceField(param.thisObject, "skipFreeFormStateClear")
                if (skip == true || param.throwable != null) return
                val stack = param.getArg(1) ?: return
                val pkg = XposedHelpers.callMethod(stack, "getStackPackageName") as? String ?: return
                if (pkg in fwBlackList || !fwApps.containsKey(pkg)) return
                val service = XposedHelpers.getObjectField(param.thisObject, "mService")
                val context = XposedHelpers.getObjectField(service, "mContext") as? Context ?: return
                if (fwApps.remove(pkg) != null) storeFwAppsInSetting(context)
            }
        }
        if (legacy != null) {
            ModuleHelper.hookAllMethods(controller, lpparam.classLoader, "notifyFullScreenWidnowModeStart", fullscreen)
        } else {
            ModuleHelper.hookAllMethods(controller, lpparam.classLoader, "notifyFullScreenWindowModeStart", fullscreen)
        }

        ModuleHelper.hookAllMethods("com.android.server.wm.ActivityTaskManagerService", lpparam.classLoader, "launchSmallFreeFormWindow", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val taskId = XposedHelpers.getObjectField(param.getArg(0), "taskId")
                val mMiuiFreeFormManagerService = XposedHelpers.getObjectField(param.thisObject, "mMiuiFreeFormManagerService")
                val miuiFreeFormActivityStack = XposedHelpers.callMethod(mMiuiFreeFormManagerService, "getMiuiFreeFormActivityStack", taskId)
                val pkgName = XposedHelpers.callMethod(miuiFreeFormActivityStack, "getStackPackageName") as? String ?: return
                if (fwBlackList.contains(pkgName)) return
                if (!fwApps.containsKey(pkgName)) {
                    fwApps[pkgName] = Pair(0f, null)
                    val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                    storeFwAppsInSetting(mContext)
                }
            }
        })

        ModuleHelper.findAndHookMethod("com.android.server.wm.ActivityTaskManagerService", lpparam.classLoader, "onSystemReady", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val service = param.thisObject
                val mContext = XposedHelpers.getObjectField(service, "mContext") as? Context ?: return
                restoreFwAppsInSetting(mContext)
                val MiuiMultiWindowAdapter = XposedHelpers.findClass("android.util.MiuiMultiWindowAdapter", lpparam.classLoader)
                val blackList = XposedHelpers.getStaticObjectField(MiuiMultiWindowAdapter, "FREEFORM_BLACK_LIST") as? MutableList<*> ?: return
                blackList.clear()
                val freeformReceiver = object : android.content.BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        ModuleHelper.guarded {
                            val action = intent.action
                            if ("miui.intent.action_launch_fullscreen_from_freeform" == action) {
                                XposedHelpers.setAdditionalInstanceField(service, "skipFreeFormStateClear", true)
                            }
                        }
                    }
                }
                ModuleHelper.registerModuleReceiver(
                    mContext,
                    "system.freeFormFullscreenReceiver",
                    freeformReceiver,
                    IntentFilter("miui.intent.action_launch_fullscreen_from_freeform"),
                    Context.RECEIVER_EXPORTED
                )
            }
        })

        ModuleHelper.hookAllMethods("com.android.server.wm.ActivityTaskManagerService", lpparam.classLoader, "resizeTask", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val pkgName = getTaskPackageName(param.thisObject ?: return, param.getArg(0) as? Int ?: 0) ?: return
                val skipClear = XposedHelpers.getAdditionalInstanceField(param.thisObject, "skipFreeFormStateClear")
                var skipFreeFormStateClear = false
                if (skipClear != null) {
                    skipFreeFormStateClear = skipClear as? Boolean ?: false
                }
                if (skipFreeFormStateClear) {
                    XposedHelpers.setAdditionalInstanceField(param.thisObject, "skipFreeFormStateClear", false)
                } else {
                    if (fwBlackList.contains(pkgName)) return
                    val mMiuiFreeFormManagerService = XposedHelpers.getObjectField(param.thisObject, "mMiuiFreeFormManagerService")
                    val miuiFreeFormActivityStack = XposedHelpers.callMethod(mMiuiFreeFormManagerService, "getMiuiFreeFormActivityStack", param.getArg(0))
                    if (fwApps.containsKey(pkgName)) {
                        val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                        val sScale = XposedHelpers.callMethod(miuiFreeFormActivityStack, "getFreeFormScale") as? Float ?: 0f
                        fwApps[pkgName] = Pair(sScale, Rect(param.getArg(1) as? Rect ?: return))
                        storeFwAppsInSetting(mContext)
                    }
                }
            }
        })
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
                val allowed = values["pref_key_system_betterpopups_allowfloat_apps"] as? Set<*>
                val denied = values["pref_key_system_betterpopups_allowfloat_apps_black"] as? Set<*>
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
