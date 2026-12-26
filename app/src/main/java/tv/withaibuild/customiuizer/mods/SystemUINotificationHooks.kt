package tv.withaibuild.customiuizer.mods

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ComponentName
import android.service.notification.StatusBarNotification
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.UserHandle
import android.util.MiuiMultiWindowUtils
import android.view.Display
import android.view.View
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import miui.app.MiuiFreeFormManager
import miui.process.ProcessManager
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.PowerMenuResource
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.PrefPair
import java.io.File
import java.lang.reflect.Modifier

@Suppress("UNUSED_PARAMETER")
object SystemUINotificationHooks {

    private fun rethrowNotificationFatal(t: Throwable) {
        var current: Throwable? = t
        var depth = 0
        while (current != null && depth < 8) {
            if (current is OutOfMemoryError) throw current
            if (current is ThreadDeath) throw current
            if (current is VirtualMachineError) throw current
            val next = current.cause
            if (next == current) return
            current = next
            depth++
        }
    }

    @JvmStatic
    fun HideDismissViewHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.phone.MiuiNotificationPanelViewController", lpparam.classLoader, "updateDismissView", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mDismissView = XposedHelpers.getObjectField(param.getThisObject(), "mDismissView") as? View
                if (mDismissView != null) {
                    mDismissView.visibility = View.GONE
                    param.returnAndSkip(null)
                }
            }
        })
    }

    @JvmStatic
    fun HideNoficationAccessIconHook(lpparam: PackageReadyParam) {
        val hideViewHook = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mShortCut = XposedHelpers.getObjectField(param.getThisObject(), "mShortCut") as? View
                if (mShortCut != null) {
                    mShortCut.visibility = View.GONE
                    param.returnAndSkip(null)
                }
            }
        }
        ModuleHelper.findAndHookMethod("com.android.systemui.qs.MiuiQSHeaderView", lpparam.classLoader, "updateShortCutVisibility", hideViewHook)
        ModuleHelper.findAndHookMethod("com.android.systemui.qs.MiuiNotificationHeaderView", lpparam.classLoader, "updateShortCutVisibility", hideViewHook)
    }

    @JvmStatic
    fun ReplaceShortcutAppHook(lpparam: PackageReadyParam) {
        val openAppHook = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mContext = ModuleHelper.findContext(lpparam)
                var user = 0
                var pkgAppName = ""
                when (param.member.name) {
                    "startCalendarApp" -> {
                        user = MainModule.mPrefs.getInt("system_calendar_app_user", 0)
                        pkgAppName = MainModule.mPrefs.getString("system_calendar_app", "")
                    }
                    "startClockApp" -> {
                        user = MainModule.mPrefs.getInt("system_clock_app_user", 0)
                        pkgAppName = MainModule.mPrefs.getString("system_clock_app", "")
                    }
                    "startSettingsApp" -> {
                        user = MainModule.mPrefs.getInt("system_shortcut_app_user", 0)
                        pkgAppName = MainModule.mPrefs.getString("system_shortcut_app", "")
                    }
                }
                if (pkgAppName.isNotEmpty()) {
                    val pkg = PrefPair.first(pkgAppName)
                    val cls = PrefPair.second(pkgAppName)
                    if (cls.isEmpty()) return

                    val name = ComponentName(pkg, cls)
                    val intent = Intent(Intent.ACTION_MAIN)
                    intent.addCategory(Intent.CATEGORY_LAUNCHER)
                    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                    intent.component = name
                    if (user != 0) {
                        try {
                            val Dependency = XposedHelpers.findClass("com.android.systemui.Dependency", lpparam.classLoader)
                            val StatusbarClsForDep = "com.android.systemui.statusbar.phone.CentralSurfaces"
                            val mStatusBar = XposedHelpers.callStaticMethod(Dependency, "get", XposedHelpers.findClass(StatusbarClsForDep, lpparam.classLoader))
                            XposedHelpers.callMethod(mStatusBar, "collapsePanels")
                            XposedHelpers.callMethod(mContext, "startActivityAsUser", intent, XposedHelpers.newInstance(UserHandle::class.java, user))
                        } catch (t: Throwable) {
                            if (t is OutOfMemoryError || t is ThreadDeath || t is VirtualMachineError) throw t
                            XposedHelpers.log(t)
                        }
                    } else {
                        val activiyStarter = XposedHelpers.callStaticMethod(
                            XposedHelpers.findClass("com.android.systemui.Dependency", mContext.classLoader),
                            "get",
                            XposedHelpers.findClass("com.android.systemui.plugins.ActivityStarter", mContext.classLoader)
                        )
                        XposedHelpers.callMethod(activiyStarter, "startActivity", intent, true)
                    }
                    param.returnAndSkip(null)
                }
            }
        }
        if (MainModule.mPrefs.getString("system_shortcut_app", "").isNotEmpty()) {
            ModuleHelper.findAndHookMethod("com.miui.systemui.util.CommonUtil", lpparam.classLoader, "startSettingsApp", openAppHook)
        }
        if (MainModule.mPrefs.getString("system_calendar_app", "").isNotEmpty()) {
            ModuleHelper.findAndHookMethod("com.miui.systemui.util.CommonUtil", lpparam.classLoader, "startCalendarApp", Context::class.java, openAppHook)
        }
        if (MainModule.mPrefs.getString("system_clock_app", "").isNotEmpty()) {
            ModuleHelper.findAndHookMethod("com.miui.systemui.util.CommonUtil", lpparam.classLoader, "startClockApp", openAppHook)
        }
    }

    @JvmStatic
    fun OpenNotifyInFloatingWindowHook(lpparam: PackageReadyParam) {
        if (!MainModule.mPrefs.getBoolean("system_notify_openinfw")) return
        val loader = lpparam.classLoader
        val starter = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.phone.MiuiStatusBarNotificationActivityStarter", loader
        ) ?: return
        val start = XposedHelpers.findMethodExactIfExists(
            starter, "startNotificationIntent", PendingIntent::class.java, Intent::class.java,
            "com.android.systemui.statusbar.notification.collection.NotificationEntry",
            "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow",
            Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType
        ) ?: return
        val windows = XposedHelpers.findClassIfExists("android.util.MiuiMultiWindowUtils", loader) ?: return
        val options = XposedHelpers.findMethodExactIfExists(
            windows, "getActivityOptions", Context::class.java, String::class.java
        ) ?: return
        if (start.returnType != Void.TYPE || !Modifier.isStatic(options.modifiers) ||
            options.returnType != ActivityOptions::class.java) return

        val context = XposedHelpers.findFieldIfExists(starter, "mContext") ?: return
        val keyguard = XposedHelpers.findFieldIfExists(starter, "mKeyguardStateController") ?: return
        val showing = XposedHelpers.findMethodExactIfExists(keyguard.type, "isShowing") ?: return
        val overLockscreen = XposedHelpers.findFieldIfExists(starter, "mIsCollapsingToShowActivityOverLockscreen") ?: return
        val users = XposedHelpers.findFieldIfExists(starter, "mLockscreenUserManager") ?: return
        val currentUser = XposedHelpers.findMethodExactIfExists(users.type, "getCurrentUserId") ?: return
        val params = start.parameterTypes
        val sbn = XposedHelpers.findFieldIfExists(params[2], "mSbn") ?: return
        val rowEntry = XposedHelpers.findMethodExactIfExists(params[3], "getEntry") ?: return
        val removed = XposedHelpers.findMethodExactIfExists(params[3], "isRemoved") ?: return

        // The A13 starter reads options synchronously, then sends its own fill-in intent.
        class Click(val context: Context, val creator: String, val target: () -> String?)
        val active = ThreadLocal<Click>()
        val optionHook = ModuleHelper.hookMethod(options, object : MethodHook() {
            override fun intercept(chain: XposedInterface.Chain): Any? {
                val click = active.get()
                if (click == null || click.context !== chain.getArg(0) || click.creator != chain.getArg(1)) {
                    return chain.proceed()
                }
                active.remove()
                val original = chain.proceed()
                if (original != null) return original
                return ModuleHelper.guarded<ActivityOptions?>(null) {
                    val pkg = click.target() ?: return@guarded null
                    val prefs = MainModule.mPrefs
                    if (!prefs.getBoolean("system_notify_openinfw")) return@guarded null
                    val apps = prefs.getObject("system_notify_openinfw_apps", null) as? Set<*>
                    if (prefs.getBoolean("system_notify_openinfw_in_whitelist") != (apps?.contains(pkg) == true)) {
                        return@guarded null
                    }
                    val top = ProcessManager.getForegroundInfo()?.mForegroundPackageName
                    if (top == pkg || top == "com.miui.home") return@guarded null
                    val ctx = click.context
                    val display = if (ctx.isUiContext) ctx.display.displayId else Display.DEFAULT_DISPLAY
                    val stacks = MiuiFreeFormManager.getAllFreeFormStackInfosOnDisplay(display)
                    if (stacks != null && (stacks.size >= 2 || stacks.any { it.packageName == pkg })) return@guarded null
                    MiuiMultiWindowUtils.getActivityOptions(ctx, pkg, true, false)
                }
            }
        }) ?: return
        val startHook = ModuleHelper.hookMethod(start, object : MethodHook() {
            override fun intercept(chain: XposedInterface.Chain): Any? {
                val click = ModuleHelper.guarded<Click?>(null) {
                    // The last flag is heads-up state on A13. Lockscreen state belongs to the starter.
                    if (chain.getArg(5) != true) return@guarded null
                    val owner = chain.thisObject ?: return@guarded null
                    val pending = chain.getArg(0) as? PendingIntent ?: return@guarded null
                    val creator = pending.creatorPackage?.takeIf { it.isNotEmpty() } ?: return@guarded null
                    val entry = chain.getArg(2) ?: return@guarded null
                    val row = chain.getArg(3) ?: return@guarded null
                    val notification = sbn.get(entry) as? StatusBarNotification ?: return@guarded null
                    if (!pending.isActivity) return@guarded null

                    Click(context.get(owner) as Context, creator) {
                        val content = notification.notification
                        if (content.contentIntent != pending || content.fullScreenIntent != null) return@Click null
                        if (overLockscreen.getBoolean(owner) || showing.invoke(keyguard.get(owner)) != false ||
                            rowEntry.invoke(row) !== entry || removed.invoke(row) != false ||
                            sbn.get(entry) !== notification) return@Click null
                        val user = currentUser.invoke(users.get(owner)) as Int
                        if (user !in 0..(Int.MAX_VALUE / 100000) ||
                            notification.user != UserHandle.getUserHandleForUid(user * 100000) ||
                            pending.creatorUserHandle != notification.user) return@Click null
                        // ExpandedNotification.getPackageName() returns the substituted package on MIUI.
                        val pkg = notification.packageName
                        if (pkg != notification.opPkg) pkg.takeIf { it.isNotEmpty() } else creator
                    }
                }
                val previous = active.get()
                if (click == null && previous == null) return chain.proceed()
                active.set(click)
                return try {
                    chain.proceed()
                } finally {
                    if (previous == null) active.remove() else active.set(previous)
                }
            }
        })
        if (startHook == null) ModuleHelper.guarded("OpenNotifyInFloatingWindowHook") { optionHook.unhook() }
    }

    @JvmStatic
    fun DisableHeadsUpWhenMuteHook(lpparam: PackageReadyParam) {
        val key = "system_betterpopups_disablewhenmute"
        if (!MainModule.mPrefs.getBoolean(key)) return
        val loader = lpparam.classLoader
        val peek = XposedHelpers.findMethodExactIfExists(
            "com.android.systemui.statusbar.notification.interruption.MiuiNotificationInterruptStateProviderImpl",
            loader, "shouldPeek",
            "com.android.systemui.statusbar.notification.collection.NotificationEntry",
            "com.android.systemui.statusbar.notification.ExpandedNotification"
        ) ?: return
        val updateVolumeZen = XposedHelpers.findMethodExactIfExists(
            "com.android.systemui.statusbar.phone.MiuiPhoneStatusBarPolicy", loader, "updateVolumeZen"
        ) ?: return
        val muteVisible = XposedHelpers.findFieldIfExists(updateVolumeZen.declaringClass, "mMuteVisible") ?: return
        if (peek.returnType != Boolean::class.javaPrimitiveType ||
            !StatusBarNotification::class.java.isAssignableFrom(peek.parameterTypes[1]) ||
            updateVolumeZen.returnType != Void.TYPE ||
            muteVisible.type != Boolean::class.javaPrimitiveType || Modifier.isStatic(muteVisible.modifiers)
        ) return

        val ringerState = object {
            @Volatile var muted = false
        }
        val ringerHook = ModuleHelper.hookMethod(updateVolumeZen, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                ringerState.muted = muteVisible.getBoolean(param.thisObject)
            }
        }) ?: return

        val peekHook = ModuleHelper.hookMethod(peek, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (!ringerState.muted || param.throwable != null || param.isSkipped || param.result != true ||
                    !MainModule.mPrefs.getBoolean(key)
                ) return
                val notification = (param.getArg(1) as? StatusBarNotification)?.notification ?: return
                // Fullscreen fallback consults the same heads-up decision.
                if (notification.fullScreenIntent == null) param.result = false
            }
        })
        if (peekHook == null) ModuleHelper.guarded("DisableHeadsUpWhenMuteHook") { ringerHook.unhook() }
    }

    @JvmStatic
    fun ExtendedPowerMenuHook(lpparam: PackageReadyParam) {
        val resource = PowerMenuResource()
        if (ModuleHelper.findAndHookMethod("com.miui.maml.ScreenElementRoot", lpparam.classLoader, "issueExternCommand", String::class.java, Double::class.javaObjectType, String::class.java, object : MethodHook() {
            @SuppressLint("MissingPermission")
            override fun before(param: BeforeHookCallback) {
                if (resource.path == null || !MainModule.mPrefs.getBoolean("system_epm")) return
                val cmd = param.getArg(0) as? String ?: return
                if (cmd != "recovery" && cmd != "bootloader" && cmd != "softreboot") return
                val scrContext = XposedHelpers.getObjectField(param.getThisObject(), "mContext")
                val mContext = XposedHelpers.getObjectField(scrContext, "mContext") as? Context ?: return
                val pm = mContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                val mService = XposedHelpers.getObjectField(pm, "mService")
                val mSystemExternCommandListener = XposedHelpers.getObjectField(param.getThisObject(), "mSystemExternCommandListener")

                var custom = false
                when (cmd) {
                    "recovery" -> {
                        XposedHelpers.callMethod(mService, "reboot", false, "recovery", false)
                        custom = true
                    }
                    "bootloader" -> {
                        XposedHelpers.callMethod(mService, "reboot", false, "bootloader", false)
                        custom = true
                    }
                    "softreboot" -> {
                        XposedHelpers.callMethod(mService, "reboot", false, null, false)
                        custom = true
                    }
                }

                if (custom) {
                    mSystemExternCommandListener?.let {
                        try {
                            XposedHelpers.callMethod(it, "onCommand", param.getArg(0), param.getArg(1), param.getArg(2))
                        } catch (t: Throwable) {
                            rethrowNotificationFatal(t)
                            XposedHelpers.log(t)
                        }
                    }
                    param.returnAndSkip(null)
                }
            }
        }) == null) return

        if (ModuleHelper.findAndHookMethod("com.android.systemui.plugins.PluginEnablerImpl", lpparam.classLoader, "isEnabled", ComponentName::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (!MainModule.mPrefs.getBoolean("system_epm")) return
                val componentName = param.getArg(0) as? ComponentName ?: return
                // Plugin activation is a cold path. Check before suppressing native UI,
                // not only later when constructing its resource loader.
                if (componentName.className.contains("GlobalActions") && resource.pathForLoader() != null) {
                    param.returnAndSkip(false)
                }
            }
        }) == null) return

        ModuleHelper.findAndHookMethod("com.android.systemui.SystemUIApplication", lpparam.classLoader, "onCreate", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.getThrowable() != null) return
                val context = param.getThisObject() as? Context ?: return
                // Once the native plugin is suppressed, ordinary cache eviction must
                // not remove the replacement before its resource loader is created.
                resource.prepare(File(context.filesDir, "extended_power_menu"), {
                    ModuleHelper.getModuleRes(context).openRawResource(R.raw.extended_power_menu)
                }) { file ->
                    ModuleHelper.findAndHookConstructor("com.miui.maml.util.ZipResourceLoader", lpparam.classLoader, String::class.java, object : MethodHook() {
                        override fun before(param: BeforeHookCallback) {
                            if (!MainModule.mPrefs.getBoolean("system_epm") ||
                                param.getArg(0) != "/system/media/theme/default/powermenu") return
                            val path = resource.pathForLoader() ?: return
                            param.getArgs()[0] = path
                        }
                    }) != null
                }
            }
        })
    }
}
