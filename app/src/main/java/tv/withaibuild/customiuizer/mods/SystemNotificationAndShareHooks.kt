package tv.withaibuild.customiuizer.mods

import android.app.Notification
import android.app.WallpaperColors
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.os.BundleCompat
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.HookUtils

object SystemNotificationAndShareHooks {

    private const val PALETTE = "a13.notificationPalette"

    internal class NotificationPalette(
        info: ApplicationInfo, val dark: Boolean, val protection: Int, val primary: Int, val secondary: Int, background: Int
    ) {
        val uid = info.uid
        val pkg = info.packageName
        val tint = ColorUtils.setAlphaComponent(background, 158)

        fun applyTo(builder: Notification.Builder, reset: Boolean) {
            val params = XposedHelpers.getObjectField(builder, "mParams")
            if (reset) XposedHelpers.callMethod(params, "reset")
            XposedHelpers.callMethod(builder, "getColors", params)
            val colors = XposedHelpers.getObjectField(builder, "mColors")
            XposedHelpers.setIntField(colors, "mProtectionColor", protection)
            XposedHelpers.setIntField(colors, "mPrimaryTextColor", primary)
            XposedHelpers.setIntField(colors, "mSecondaryTextColor", secondary)
        }

        fun attachTo(notification: Notification) {
            XposedHelpers.setAdditionalInstanceField(notification, PALETTE, this)
        }
    }

    private fun selectedApp(n: Notification): ApplicationInfo? {
        val info = BundleCompat.getParcelable(n.extras, "android.appInfo", ApplicationInfo::class.java) ?: return null
        if (info.uid < 0 || info.packageName.isNullOrEmpty()) return null
        val prefs = MainModule.mPrefs
        val selected = (prefs["system_colorizenotifs_apps"] as? Set<*>)?.contains(info.packageName) == true
        return when (prefs.getStringAsInt("system_colorizenotifs", 1)) {
            2 -> if (selected) null else info
            3 -> if (selected) info else null
            else -> null
        }
    }

    private fun palette(n: Notification, context: Context): NotificationPalette? {
        val colors = XposedHelpers.getAdditionalInstanceField(n, PALETTE) as? NotificationPalette ?: return null
        val info = selectedApp(n) ?: return null
        if (colors.uid != info.uid || colors.pkg != info.packageName ||
            colors.dark != context.resources.configuration.isNightModeActive) return null
        return colors
    }

    private fun rowPalette(row: View): NotificationPalette? {
        val entry = XposedHelpers.getObjectField(row, "mEntry") ?: return null
        val sbn = XposedHelpers.getObjectField(entry, "mSbn") as? StatusBarNotification ?: return null
        return palette(sbn.notification ?: return null, row.context)
    }

    @JvmStatic
    fun ColorizeNotificationCardHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val rowClass = "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow"
        val inflater = "com.android.systemui.statusbar.notification.row.NotificationContentInflaterInjector"
        val builderClass = Notification.Builder::class.java
        val scheme = XposedHelpers.findClassIfExists("com.android.systemui.monet.ColorScheme", loader)
        val style = XposedHelpers.findClassIfExists("com.android.systemui.monet.Style", loader)
        val content = style?.enumConstants?.firstOrNull { (it as Enum<*>).name == "CONTENT" }
        val icons = XposedHelpers.findClassIfExists("com.miui.systemui.graphics.AppIconsManager", loader)
        val getIcon = icons?.let { XposedHelpers.findMethodExactIfExists(it, "getAppIconBitmap", String::class.java, Integer.TYPE) }

        ModuleHelper.findAndHookConstructor("android.app.Notification\$Builder", loader, Context::class.java, Notification::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val n = param.getArg(1) as? Notification ?: return
                val context = param.getArg(0) as? Context ?: return
                palette(n, context)?.applyTo(param.thisObject as? Notification.Builder ?: return, false)
            }
        })

        ModuleHelper.findAndHookMethod(rowClass, loader, "updateNotificationColor", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val row = param.thisObject as? View ?: return
                val colors = rowPalette(row) ?: return
                XposedHelpers.setIntField(row, "mNotificationColor", colors.secondary)
                param.returnAndSkip(null)
            }
        })

        // Let SystemUI clear filters and choose summary backgrounds when rows are reused.
        ModuleHelper.findAndHookMethod(rowClass, loader, "onNotificationUpdated", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val row = param.thisObject as? View ?: return
                val tint = rowPalette(row)?.tint ?: return
                if (XposedHelpers.getIntField(row, "mCurrentBackgroundTint") != tint) {
                    XposedHelpers.callMethod(row, "setBackgroundTintColor", tint)
                }
            }
        })

        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.notification.row.HybridGroupManager", loader,
            "bindFromNotificationWithStyle", "com.android.systemui.statusbar.notification.row.HybridNotificationView",
            View::class.java, StatusBarNotification::class.java, Integer.TYPE, ViewGroup::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val view = param.result as? View ?: return
                val n = (param.getArg(2) as? StatusBarNotification)?.notification ?: return
                val colors = palette(n, view.context) ?: return
                val title = XposedHelpers.getObjectField(view, "mTitleView") as? TextView ?: return
                val text = XposedHelpers.getObjectField(view, "mTextView") as? TextView ?: return
                title.setTextColor(colors.primary)
                text.setTextColor(colors.secondary)
            }
        })

        ModuleHelper.findAndHookMethod(inflater, loader, "handle3thThemeColor", Context::class.java, builderClass, object : MethodHook() {
            private var manager: Any? = null

            override fun before(param: BeforeHookCallback) {
                val context = param.getArg(0) as? Context ?: return
                val builder = param.getArg(1) as? Notification.Builder ?: return
                val n = XposedHelpers.getObjectField(builder, "mN") as? Notification ?: return
                XposedHelpers.removeAdditionalInstanceField(n, PALETTE)
                val info = selectedApp(n) ?: return
                if (scheme == null || content == null || icons == null) return
                if (XposedHelpers.callMethod(n, "isColorized") == true || XposedHelpers.callMethod(n, "isMediaNotification") == true) return
                val owner = manager ?: run {
                    val dependency = XposedHelpers.findClassIfExists("com.android.systemui.Dependency", loader) ?: return
                    XposedHelpers.callStaticMethod(dependency, "get", icons)?.also { manager = it } ?: return
                }
                val bitmap = if (getIcon != null) {
                    getIcon.invoke(owner, info.packageName, info.uid / 100_000)
                } else {
                    if (UserHandle.getUserHandleForUid(info.uid) != Process.myUserHandle()) return
                    XposedHelpers.callMethod(owner, "getAppIconBitmap", info.packageName)
                } as? Bitmap ?: return
                val wc = WallpaperColors.fromBitmap(bitmap)
                var seed = wc.primaryColor.toArgb()
                if (Color.luminance(seed) > 0.9) seed = wc.secondaryColor?.toArgb() ?: seed
                val dark = context.resources.configuration.isNightModeActive
                val cs = XposedHelpers.newInstance(scheme, seed, dark, content)
                val accent = XposedHelpers.callMethod(cs, "getAccent1") as? List<*> ?: return
                val neutral = XposedHelpers.getObjectField(cs, "neutral1") as? List<*> ?: return
                val secondary = XposedHelpers.getObjectField(cs, "neutral2") as? List<*> ?: return
                val background = accent.getOrNull(if (dark) 5 else 6) as? Int ?: return
                val protection = neutral.getOrNull(1) as? Int ?: return
                val colors = NotificationPalette(info, dark, ColorUtils.blendARGB(protection, background, 0.7f),
                    neutral.getOrNull(if (dark) 1 else 10) as? Int ?: return,
                    secondary.getOrNull(if (dark) 3 else 8) as? Int ?: return, background)
                XposedHelpers.callMethod(builder, "makeNotificationGroupHeader")
                colors.applyTo(builder, true)
                colors.attachTo(n)
                param.returnAndSkip(null)
            }
        })

        // The injector can also return the app's custom RemoteViews or a copy of a focus view.
        val template = XposedHelpers.findClassIfExists(inflater + "\$BuilderRemoteViews", loader) ?: return
        val textColorHook = object : MethodHook() {
            private var titleId = 0
            private var textId = 0
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val views = param.result as? RemoteViews ?: return
                if (!template.isInstance(views)) return
                // In the four-argument form the last Context belongs to the posting app.
                val context = param.getArg(if (param.getArgsCount() == 2) 1 else 2) as? Context ?: return
                val builder = param.getArg(0) as? Notification.Builder ?: return
                val n = XposedHelpers.getObjectField(builder, "mN") as? Notification ?: return
                val colors = palette(n, context) ?: return
                if (titleId == 0 || textId == 0) {
                    titleId = context.resources.getIdentifier("title", "id", "com.android.systemui")
                    textId = context.resources.getIdentifier("text", "id", "com.android.systemui")
                    if (titleId == 0 || textId == 0) return
                }
                views.setTextColor(titleId, colors.primary)
                views.setTextColor(textId, colors.secondary)
            }
        }
        ModuleHelper.findAndHookMethodSilently(inflater, loader, "createMiuiContentView",
            builderClass, Boolean::class.javaPrimitiveType, Context::class.java, textColorHook)
        ModuleHelper.findAndHookMethodSilently(inflater, loader, "createMiuiContentView",
            builderClass, Boolean::class.javaPrimitiveType, Context::class.java, Context::class.java, textColorHook)
        ModuleHelper.findAndHookMethod(inflater, loader, "createMiuiExpandedView", builderClass, Context::class.java, textColorHook)
        ModuleHelper.findAndHookMethod(inflater, loader, "createMiuiPublicView", builderClass, Context::class.java, textColorHook)
    }

    private const val ACTION_BUTTON_HEIGHT_DP = 39

    @JvmStatic
    fun CompactNotificationsHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val wrapper = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.notification.row.wrapper.NotificationViewWrapper", loader) ?: return
        val view = XposedHelpers.findFieldIfExists(wrapper, "mView") ?: return
        ModuleHelper.findAndHookMethod(wrapper, "wrap", Context::class.java, View::class.java,
            "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow", object : MethodHook() {
                private var containerId = 0

                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null || param.isSkipped) return
                    val root = view.get(param.result ?: return) as? View ?: return
                    if (containerId == 0) {
                        containerId = root.resources.getIdentifier("actions_container", "id", "android")
                        if (containerId == 0) return
                    }
                    val container = root.findViewById<View>(containerId) as? FrameLayout ?: return
                    val actions = container.getChildAt(0) as? ViewGroup ?: return
                    val layout = actions.layoutParams as? FrameLayout.LayoutParams ?: return
                    val height = Math.round(root.resources.displayMetrics.density * ACTION_BUTTON_HEIGHT_DP)
                    if (layout.height != height) {
                        layout.height = height
                        actions.layoutParams = layout
                    }
                    if (actions.paddingLeft != 0 || actions.paddingRight != 0 ||
                        actions.paddingTop != 0 || actions.paddingBottom != 0) actions.setPadding(0, 0, 0, 0)
                    for (index in 0 until actions.childCount) {
                        val button = actions.getChildAt(index)
                        val params = button.layoutParams as? ViewGroup.MarginLayoutParams ?: continue
                        if (params.height == height && params.bottomMargin == 0 && params.topMargin == 0) continue
                        params.height = height
                        params.bottomMargin = 0
                        params.topMargin = 0
                        button.layoutParams = params
                    }
                }
            })
    }

    @JvmStatic
    fun QSHapticHook(lpparam: PackageReadyParam) {
        val tile = XposedHelpers.findClassIfExists("com.android.systemui.qs.tileimpl.QSTileImpl", lpparam.classLoader) ?: return
        val state = XposedHelpers.findFieldIfExists(tile, "mState") ?: return
        val availability = XposedHelpers.findFieldIfExists(state.type, "state") ?: return
        val context = XposedHelpers.findFieldIfExists(tile, "mContext") ?: return
        ModuleHelper.findAndHookMethod(tile, "click", View::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val prefs = MainModule.mPrefs
                val mode = prefs.getStringAsInt("system_qshaptics", 1)
                if (mode !in 2..3) return
                val owner = param.thisObject ?: return
                if (availability.getInt(state.get(owner) ?: return) == 0) return
                HookUtils.performVibration(context.get(owner) as? Context, mode == 3, prefs.getBoolean("system_qshaptics_ignore"))
            }
        })
    }

    @JvmStatic
    fun createAdjustAutogroupingSummaryHook(): MethodHook = object : MethodHook() {
        @Suppress("UNCHECKED_CAST")
        override fun before(param: BeforeHookCallback) {
            val opt = MainModule.mPrefs.getString("system_autogroupnotif", "1").toInt()
            if (opt == 2) {
                param.returnAndSkip(null)
                return
            }
            val mUngroupedNotifications = XposedHelpers.getObjectField(param.thisObject, "mUngroupedNotifications") as? Map<Int, Map<String, LinkedHashSet<String>>> ?: return
            val obj = mUngroupedNotifications[param.getArg(0)]
            if (obj != null) {
                val list = obj[param.getArg(1)]
                if (list != null && list.size < opt) param.returnAndSkip(null)
            }
        }
    }

    @JvmStatic
    fun createAdjustNotificationBundlingHook(): MethodHook = object : MethodHook() {
        override fun before(param: BeforeHookCallback) {
            val list = param.getArg(0) as? List<*>
            val opt = MainModule.mPrefs.getString("system_autogroupnotif", "1").toInt()
            if (opt == 2 || (list != null && list.size < opt)) param.returnAndSkip(null)
        }
    }

    @JvmStatic
    fun AutoGroupNotificationsHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.android.server.notification.GroupHelper", lpparam.classLoader, "adjustAutogroupingSummary", Int::class.javaPrimitiveType, String::class.java, String::class.java, Boolean::class.javaPrimitiveType, createAdjustAutogroupingSummaryHook())

        ModuleHelper.findAndHookMethod("com.android.server.notification.GroupHelper", lpparam.classLoader, "adjustNotificationBundling", List::class.java, Boolean::class.javaPrimitiveType, createAdjustNotificationBundlingHook())
    }
}
