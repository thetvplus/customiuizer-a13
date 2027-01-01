package tv.withaibuild.customiuizer.mods

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.UserHandle
import android.view.View
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.ref.WeakReference
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookScope
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.installHookGroup

@Suppress("UNUSED_PARAMETER")
object LauncherSystemHooks {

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
        val loader = lpparam.classLoader
        val launcher = XposedHelpers.findClassIfExists("com.miui.home.launcher.Launcher", loader)
        if (launcher != null) {
            ModuleHelper.guarded("sticky.shortcut") { installStickyShortcut(loader, launcher) }
            ModuleHelper.guarded("sticky.task") { installStickyTaskOptions(loader, launcher) }
        }

        val container = XposedHelpers.findClassIfExists("com.miui.home.recents.views.RecentsContainer", loader) ?: return
        val attach = XposedHelpers.findMethodExactIfExists(container, "onAttachedToWindow") ?: return
        val detach = XposedHelpers.findMethodExactIfExists(container, "onDetachedFromWindow") ?: return
        if (attach.declaringClass !== container || detach.declaringClass !== container) return
        val dismiss = XposedHelpers.findMethodExactIfExists(container, "dismissRecentsToLaunchTargetTaskOrHome",
            String::class.java, Boolean::class.javaPrimitiveType) ?: return
        if (dismiss.returnType != Void.TYPE) return
        val key = "launcher.dismissRecentsReceiver"
        var active: WeakReference<View>? = null
        val release = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (active?.get() !== param.thisObject) return
                active = null
                ModuleHelper.unregisterModuleReceiver(key)
            }
        }
        val bind = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.throwable != null) return
                val view = param.thisObject as? View ?: return
                if (!view.isAttachedToWindow || active?.get() === view) return
                val owner = WeakReference(view)
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        try {
                            if (active !== owner || intent.action != StickyWindowSettings.DISMISS_RECENTS) return
                            val current = owner.get()?.takeIf { it.isAttachedToWindow } ?: return
                            val pkg = intent.getStringExtra("package") ?: return
                            dismiss.invoke(current, pkg, true)
                        } catch (t: Throwable) {
                            RuntimeFatality.throwIfFatal(t)
                            XposedHelpers.log(t)
                        }
                    }
                }
                if (ModuleHelper.registerModuleReceiver(view.context, key, receiver,
                        IntentFilter(StickyWindowSettings.DISMISS_RECENTS), Context.RECEIVER_NOT_EXPORTED)) {
                    active = owner
                }
            }
        }
        ModuleHelper.guarded("sticky.recents") { installHookGroup(listOf(detach to release, attach to bind)) }
    }

    private fun installStickyShortcut(loader: ClassLoader, launcher: Class<*>) {
        val action = XposedHelpers.findClassIfExists("com.miui.home.launcher.Launcher\$PerformLaunchAction", loader) ?: return
        val run = XposedHelpers.findMethodExactIfExists(action, "run") ?: return
        if (run.declaringClass !== action || run.returnType != Void.TYPE) return
        val intent = XposedHelpers.findFieldIfExists(action, "mIntent") ?: return
        val outer = XposedHelpers.findFieldIfExists(action, "this\$0") ?: return
        val manager = XposedHelpers.findFieldIfExists(launcher, "mAppTransitionManager") ?: return
        val check = XposedHelpers.findMethodExactIfExists("com.miui.home.recents.QuickstepAppTransitionManagerImpl",
            loader, "hasControlRemoteAppTransitionPermission") ?: return
        if (check.returnType != Boolean::class.javaPrimitiveType) return
        val scope = HookScope()
        val animation = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (scope.owns(param.thisObject)) param.returnAndSkip(false)
            }
        }
        val launch = object : MethodHook() {
            override fun intercept(chain: XposedInterface.Chain): Any? {
                val target = ModuleHelper.guarded<Any?>(null) {
                    val pkg = (intent.get(chain.thisObject) as? Intent)?.component?.packageName ?: return@guarded null
                    val activity = outer.get(chain.thisObject) as? Activity ?: return@guarded null
                    if (StickyWindowSettings.contains(activity, pkg)) manager.get(activity) else null
                }
                return scope.proceed(chain, target)
            }
        }
        installHookGroup(listOf(check to animation, run to launch))
    }

    private fun installStickyTaskOptions(loader: ClassLoader, launcher: Class<*>) {
        val task = XposedHelpers.findClassIfExists("com.miui.home.recents.views.TaskView", loader) ?: return
        val options = XposedHelpers.findMethodExactIfExists(task, "getActivityOptions", launcher,
            Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType) ?: return
        val basePackage = XposedHelpers.findMethodExactIfExists(task, "getBasePackageName") ?: return
        if (options.declaringClass !== task || options.returnType != ActivityOptions::class.java ||
            basePackage.returnType != String::class.java) return
        ModuleHelper.hookMethod(options, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                // Only the animated launcher branch needs TaskView's own launch options.
                if (param.getArg(0) == null || param.getArg(1) != true || param.getArg(2) != true) return
                val view = param.thisObject as? View ?: return
                val pkg = basePackage.invoke(view) as? String ?: return
                if (StickyWindowSettings.contains(view.context, pkg)) param.args[2] = false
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
