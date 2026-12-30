package tv.withaibuild.customiuizer.mods

import android.app.Activity
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import android.view.View
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.HookUtils

@Suppress("UNUSED_PARAMETER")
object LauncherSystemHooks {

    internal fun isFloatingWindowBlockedPackage(packageName: String): Boolean {
        return packageName == "com.miui.securitycenter" ||
            packageName == "com.miui.home" ||
            packageName == "com.android.camera"
    }

    @JvmStatic
    fun NoClockHideHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.home.launcher.Launcher", lpparam.classLoader, "updateStatusBarClock", Long::class.javaPrimitiveType, HookerClassHelper.DO_NOTHING)
    }

    @JvmStatic
    fun FixAppInfoLaunchHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val shortcutItem = XposedHelpers.findClassIfExists("com.miui.home.launcher.shortcuts.ShortcutMenuItem", loader)
        val shortcut = shortcutItem?.let {
            XposedHelpers.findMethodExactIfExists(
                "com.miui.home.launcher.shortcuts.ShortcutMenuManager", loader,
                "startAppDetailsActivity", it, View::class.java
            )
        }
        if (shortcut != null && shortcut.returnType == Void.TYPE) {
            ModuleHelper.findAndHookMethod(shortcut.declaringClass, shortcut.name, shortcutItem, View::class.java, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val item = param.getArg(0) ?: return
                    val view = param.getArg(1) as? View ?: return
                    val component = XposedHelpers.callMethod(item, "getComponentName") as? ComponentName ?: return
                    val userHandle = XposedHelpers.callMethod(item, "getUserHandle") as? UserHandle
                    ModuleHelper.openAppInfo(view.context, component.packageName, userHandle?.hashCode() ?: 0)
                    param.returnAndSkip(null)
                }
            })
            return
        }

        if (lpparam.packageName != "com.mi.android.globallauncher") return
        ModuleHelper.hookAllMethods("com.miui.home.launcher.util.Utilities", loader, "startDetailsActivityForInfo", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val itemInfo = param.getArg(0) ?: return
                val component: ComponentName? = try {
                    XposedHelpers.callMethod(itemInfo, "getComponentName") as? ComponentName
                } catch (t: Throwable) {
                    RuntimeFatality.throwIfFatal(t)
                    try {
                        XposedHelpers.callMethod(XposedHelpers.getObjectField(itemInfo, "intent"), "getComponent") as? ComponentName
                    } catch (t: Throwable) {
                        RuntimeFatality.throwIfFatal(t)
                        try {
                            XposedHelpers.getObjectField(itemInfo, "providerName") as? ComponentName
                        } catch (t: Throwable) {
                            RuntimeFatality.throwIfFatal(t)
                            XposedHelpers.getObjectField(XposedHelpers.getObjectField(itemInfo, "providerInfo"), "provider") as? ComponentName
                        }
                    }
                }
                if (component == null) return
                val context = param.getArg(1) as? Context ?: return
                val userHandle = XposedHelpers.callMethod(itemInfo, "getUser") as? UserHandle
                ModuleHelper.openAppInfo(context, component.packageName, userHandle?.hashCode() ?: 0)
                param.returnAndSkip(true)
            }
        })
    }

    @JvmStatic
    fun HideFromRecentsHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val wrapper = XposedHelpers.findClassIfExists(
            "com.android.systemui.shared.recents.system.ActivityManagerWrapper", loader
        ) ?: return
        val group = XposedHelpers.findClassIfExists(
            "com.android.systemui.shared.recents.model.GroupedRecentTaskInfoCompat", loader
        ) ?: return
        val filter = XposedHelpers.findMethodExactIfExists(wrapper, "needRemoveTask", group) ?: return
        val mainTask = XposedHelpers.findFieldIfExists(group, "mMainTaskInfo") ?: return
        if (filter.returnType != Boolean::class.javaPrimitiveType || mainTask.type != ActivityManager.RecentTaskInfo::class.java) return
        ModuleHelper.hookMethod(filter, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.throwable != null || param.result != false) return
                val selected = MainModule.mPrefs.getStringSet("system_hidefromrecents_apps")
                if (selected.isEmpty()) return
                val task = mainTask.get(param.getArg(0) ?: return) as? ActivityManager.RecentTaskInfo ?: return
                val component = task.topActivity ?: run {
                    // MIUI also checks for a missing base intent on a restored task.
                    val base: Intent? = task.baseIntent
                    base?.component ?: return
                }
                if (component.packageName in selected) param.result = true
            }
        })
    }

    @JvmStatic
    fun CloseDrawerOnLaunchHook(lpparam: PackageReadyParam) {
        val hook = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val launcher = XposedHelpers.getObjectField(param.thisObject, "mLauncher") ?: return
                XposedHelpers.callMethod(launcher, "hideAppView")
            }
        }
        ModuleHelper.findAndHookMethod("com.miui.home.launcher.allapps.category.fragment.AppsListFragment", lpparam.classLoader, "onClick", View::class.java, hook)
        ModuleHelper.findAndHookMethod("com.miui.home.launcher.allapps.category.fragment.RecommendCategoryAppListFragment", lpparam.classLoader, "onClick", View::class.java, hook)
    }

    @JvmStatic
    fun StickyFloatingWindowsLauncherHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.home.recents.views.RecentsContainer", lpparam.classLoader, "onAttachedToWindow", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val recents = param.thisObject ?: return
                val mContext = XposedHelpers.callMethod(recents, "getContext") as? Context ?: return
                val dismissRecentsReceiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        try {
                            val pkgName = intent.getStringExtra("package")
                            if (pkgName != null) {
                                XposedHelpers.callMethod(recents, "dismissRecentsToLaunchTargetTaskOrHome", pkgName, true)
                            }
                        } catch (t: Throwable) {
                            RuntimeFatality.throwIfFatal(t)
                            XposedHelpers.log(t)
                        }
                    }
                }
                ModuleHelper.registerModuleReceiver(
                    mContext,
                    "launcher.dismissRecentsReceiver",
                    dismissRecentsReceiver,
                    IntentFilter(GlobalActions.ACTION_PREFIX + "dismissRecentsWhenFreeWindowOpen"),
                    Context.RECEIVER_EXPORTED
                )
            }
        })

        ModuleHelper.findAndHookMethod("com.miui.home.launcher.Launcher\$PerformLaunchAction", lpparam.classLoader, "run", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val intent = XposedHelpers.getObjectField(param.thisObject, "mIntent") as? android.content.Intent ?: return
                val pkgName = intent.component?.packageName ?: return
                if (isFloatingWindowBlockedPackage(pkgName)) return
                val launcher = XposedHelpers.getSurroundingThis(param.thisObject) ?: return
                val mAppTransitionManager = XposedHelpers.getObjectField(launcher, "mAppTransitionManager")
                val fwApps = XposedHelpers.getAdditionalInstanceField(launcher, "fwApps") as? String
                if (fwApps != null && fwApps.contains(pkgName)) {
                    XposedHelpers.setAdditionalInstanceField(mAppTransitionManager, "isFwApps", true)
                }
            }

            override fun after(param: AfterHookCallback) {
                val launcher = XposedHelpers.getSurroundingThis(param.thisObject) ?: return
                val mAppTransitionManager = XposedHelpers.getObjectField(launcher, "mAppTransitionManager")
                XposedHelpers.removeAdditionalInstanceField(mAppTransitionManager, "isFwApps")
            }
        })

        ModuleHelper.findAndHookMethod("com.miui.home.launcher.Launcher", lpparam.classLoader, "launch", "com.miui.home.launcher.ShortcutInfo", View::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val act = param.thisObject as? Activity ?: return
                var fwApps = Settings.Global.getString(act.contentResolver, HookUtils.modulePkg + ".fw.apps")
                if (fwApps == null) fwApps = ""
                XposedHelpers.setAdditionalInstanceField(param.thisObject, "fwApps", fwApps)
            }
        })

        ModuleHelper.findAndHookMethod("com.miui.home.recents.QuickstepAppTransitionManagerImpl", lpparam.classLoader, "hasControlRemoteAppTransitionPermission", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val isFwApps = XposedHelpers.getAdditionalInstanceField(param.thisObject, "isFwApps")
                if (isFwApps != null) {
                    param.returnAndSkip(false)
                }
            }
        })

        ModuleHelper.hookAllMethods("com.miui.home.recents.views.TaskView", lpparam.classLoader, "getActivityOptions", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val pkgName = XposedHelpers.callMethod(param.thisObject, "getBasePackageName") as? String ?: return
                if (isFloatingWindowBlockedPackage(pkgName)) return
                val taskView = param.thisObject as? View ?: return
                val fwApps = Settings.Global.getString(taskView.context.contentResolver, HookUtils.modulePkg + ".fw.apps")
                if (fwApps != null && fwApps.contains(pkgName)) {
                    param.returnAndSkip(XposedHelpers.callMethod(param.thisObject, "getActivityLaunchOptions", taskView))
                }
            }
        })
    }

    @JvmStatic
    fun HideStatusBarInRecentsHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.home.launcher.common.DeviceLevelUtils", lpparam.classLoader, "isHideStatusBarWhenEnterRecents", HookerClassHelper.returnConstant(true))
        ModuleHelper.findAndHookMethod("com.miui.home.launcher.DeviceConfig", lpparam.classLoader, "keepStatusBarShowingForBetterPerformance", HookerClassHelper.returnConstant(false))
    }

    @JvmStatic
    fun DisableLauncherLogHook(lpparam: PackageReadyParam) {
        ModuleHelper.hookAllMethods("com.miui.home.launcher.AnalyticalDataCollectorJobService", lpparam.classLoader, "onStartJob", HookerClassHelper.returnConstant(false))
        ModuleHelper.findAndHookMethod("com.miui.home.launcher.AnalyticalDataCollector", lpparam.classLoader, "canTrackLaunchAppEvent", HookerClassHelper.returnConstant(false))
        val oneTrackInterfaceUtils = XposedHelpers.findClassIfExists("com.miui.home.launcher.common.OneTrackInterfaceUtils", lpparam.classLoader)
        if (oneTrackInterfaceUtils != null) {
            try {
                XposedHelpers.setStaticObjectField(oneTrackInterfaceUtils, "IS_ENABLE", false)
            } catch (t: Throwable) {
                RuntimeFatality.throwIfFatal(t)
                XposedHelpers.log("DisableLauncherLogHook", t.message)
            }
        }
    }
}
