package tv.withaibuild.customiuizer.mods

import android.content.Context
import android.graphics.Typeface
import android.telephony.SubscriptionManager
import android.util.SparseIntArray
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.DeviceInfoMonitor
import tv.withaibuild.customiuizer.mods.utils.DualRowSignal
import tv.withaibuild.customiuizer.mods.utils.DualRowSignalOverlay
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.CustomMethodUnhooker
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.ResourceHooks
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.StepCounterController
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.installHookGroup
import tv.withaibuild.customiuizer.utils.HookUtils
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.ArrayList
import java.util.concurrent.atomic.AtomicReference

@Suppress("UNUSED_PARAMETER")
object SystemUIStatusBarHooks {

    @JvmField
    var newStyle: Boolean = false

    private var statusbarTextIconLayoutResId = 0
    private val textIconTagId = ResourceHooks.getFakeResId("text_icon_tag")
    private val mStatusbarTextIcons = ArrayList<WeakReference<View>>()

    private data class TextIcon(val atRight: Boolean, val iconType: Int)

    @JvmStatic
    fun setupStatusBar(mContext: Context) {
        statusbarTextIconLayoutResId = if (newStyle) {
            MainModule.getResHooks().addResource("statusbar_text_icon", R.layout.statusbar_text_icon_new)
        } else {
            MainModule.getResHooks().addResource("statusbar_text_icon", R.layout.statusbar_text_icon)
        }
        if (MainModule.mPrefs.getBoolean("system_statusbar_topmargin")) {
            val topMargin = MainModule.mPrefs.getInt("system_statusbar_topmargin_val", 1)
            MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "status_bar_padding_top", topMargin.toFloat())
        }
        if (MainModule.mPrefs.getBoolean("system_statusbar_horizmargin")) {
            MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "status_bar_padding_start", 0f)
            MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "status_bar_padding_end", 0f)
        }
        if (MainModule.mPrefs.getBoolean("system_cc_enable_style_switch")) {
            MainModule.getResHooks().setObjectReplacement("com.android.systemui", "integer", "force_use_control_panel", 0)
        }
        if (MainModule.mPrefs.getBoolean("system_qs_force_systemfonts")) {
            MainModule.getResHooks().setObjectReplacement("com.android.systemui", "bool", "header_big_time_use_system_font", true)
        }
        if (MainModule.mPrefs.getBoolean("system_compactnotif")) {
            MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "notification_row_extra_padding", 0f)
        }
        if (MainModule.mPrefs.getBoolean("system_volumetimer")) {
            MainModule.getResHooks().setResReplacement("miui.systemui.plugin", "array", "miui_volume_timer_segments", R.array.miui_volume_timer_segments)
        }
        if (MainModule.mPrefs.getBoolean("system_cc_tile_roundedrect")) {
            MainModule.getResHooks().setResReplacement("miui.systemui.plugin", "drawable", "qs_background_unavailable", R.drawable.ic_qs_tile_bg_disabled)
            MainModule.getResHooks().setResReplacement("miui.systemui.plugin", "drawable", "qs_background_disabled", R.drawable.ic_qs_tile_bg_disabled)
            MainModule.getResHooks().setResReplacement("miui.systemui.plugin", "drawable", "qs_background_warning", R.drawable.ic_qs_tile_bg_warning)
        }
        val iconSize = MainModule.mPrefs.getInt("system_statusbar_iconsize", 6)
        if (iconSize > 6) {
            MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "status_bar_icon_size", iconSize.toFloat())
            MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "status_bar_clock_size", iconSize + 0.4f)
            MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "status_bar_icon_drawing_size", iconSize.toFloat())
            MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "status_bar_icon_drawing_size_dark", iconSize.toFloat())
            val notifyPadding = 2.5f * iconSize / 13
            MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "status_bar_notification_icon_padding", notifyPadding)
            val iconHeight = 20.5f * iconSize / 13
            MainModule.getResHooks().setDensityReplacement("com.android.systemui", "dimen", "status_bar_icon_height", iconHeight)
        }
        if (MainModule.mPrefs.getBoolean("system_cc_show_stepcount")) {
            StepCounterController.initContext(mContext)
        }
    }

    @JvmStatic
    fun getSlotNameByType(mIconType: Int): String {
        return when (mIconType) {
            91 -> "battery_info"
            92 -> "device_temp"
            else -> ""
        }
    }

    @JvmStatic
    fun MonitorDeviceInfoHook(lpparam: PackageReadyParam) {
        // Fixed settings: master toggles and left/right slot position determine which hooks are
        // installed and where the icon lives. Changing them requires a SystemUI restart.
        val showBatteryDetail = MainModule.mPrefs.getBoolean("system_statusbar_batterytempandcurrent")
        val showDeviceTemp = MainModule.mPrefs.getBoolean("system_statusbar_showdevicetemperature")
        val dark = XposedHelpers.findClassIfExists(
            "com.android.systemui.plugins.DarkIconDispatcher",
            lpparam.classLoader
        )
        val dependency = XposedHelpers.findClassIfExists(
            "com.android.systemui.Dependency",
            lpparam.classLoader
        )
        val StatusBarIconHolder = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.phone.StatusBarIconHolder",
            lpparam.classLoader
        )
        val batteryAtRight = MainModule.mPrefs.getBoolean("system_statusbar_batterytempandcurrent_atright")
        val tempAtRight = MainModule.mPrefs.getBoolean("system_statusbar_showdevicetemperature_atright")
        val textIcons = ArrayList<TextIcon>()
        if (showBatteryDetail) textIcons.add(TextIcon(batteryAtRight, 91))
        if (showDeviceTemp) textIcons.add(TextIcon(tempAtRight, 92))

        val hasRightIcon = textIcons.any { it.atRight }
        val hasLeftIcon = textIcons.any { !it.atRight }

        if (hasRightIcon && !MainModule.mPrefs.getBoolean("system_statusbar_dualrows")) {
            val iconHolderClass = StatusBarIconHolder
            if (iconHolderClass != null) {
            ModuleHelper.hookAllConstructors(NETWORK_SPEED_CONTROLLER, lpparam.classLoader, object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    val iconController = XposedHelpers.getObjectField(param.thisObject, "mStatusBarIconController")
                    for (ti in textIcons) {
                        if (ti.atRight) {
                            val slotIndex = XposedHelpers.callMethod(iconController, "getSlotIndex", getSlotNameByType(ti.iconType)) as Int
                            var iconHolder = XposedHelpers.callMethod(iconController, "getIcon", slotIndex, 0)
                            if (iconHolder == null) {
                                iconHolder = XposedHelpers.newInstance(iconHolderClass)
                                XposedHelpers.setObjectField(iconHolder, "mType", ti.iconType)
                                XposedHelpers.callMethod(iconController, "setIcon", slotIndex, iconHolder)
                            }
                        }
                    }
                }
            })

            ModuleHelper.hookAllMethods("com.android.systemui.statusbar.phone.StatusBarIconController\$IconManager", lpparam.classLoader, "addHolder", object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    if (param.getArgsCount() != 4) return
                    val iconHolder = param.getArg(3)
                    val type = XposedHelpers.callMethod(iconHolder, "getType") as Int
                    if (type == 91 || type == 92) {
                        val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                        val lp = XposedHelpers.callMethod(param.thisObject, "onCreateLayoutParams") as? LinearLayout.LayoutParams ?: return
                        var createIcon: TextIcon? = null
                        for (ti in textIcons) {
                            if (ti.iconType == type) {
                                createIcon = ti
                                break
                            }
                        }
                        val iconView = createStatusbarTextIcon(mContext, lp, createIcon ?: return)
                        val i = param.getArg(0) as Int
                        val mGroup = XposedHelpers.getObjectField(param.thisObject, "mGroup") as? ViewGroup ?: return
                        bindStatusbarTextIcon(iconView)
                        mGroup.addView(iconView, i.coerceIn(0, mGroup.childCount))
                        param.returnAndSkip(iconView)
                    }
                }
            })
            }
        }

        if (hasLeftIcon && dark != null && dependency != null) ModuleHelper.guarded("Left status bar readings") {
            val fragment = XposedHelpers.findClass("com.android.systemui.statusbar.phone.MiuiCollapsedStatusBarFragment", lpparam.classLoader)
            val anchor = XposedHelpers.findField(fragment, if (newStyle) "mClockView" else "mDripNetworkSpeedSplitter")
            val init = fragment.getDeclaredMethod("initMiuiViewsOnViewCreated", View::class.java)
            val show = fragment.getDeclaredMethod("showSystemIconArea", Boolean::class.javaPrimitiveType)
            val hide = fragment.getDeclaredMethod("hideSystemIconArea", Boolean::class.javaPrimitiveType)

            fun visibility(visible: Boolean) = object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null || param.isSkipped) return
                    val parent = (anchor.get(param.thisObject) as? View)?.parent as? ViewGroup ?: return
                    for (index in 0 until parent.childCount) {
                        val view = parent.getChildAt(index)
                        val icon = view.getTag(textIconTagId) as? TextIcon ?: continue
                        if (!icon.atRight) XposedHelpers.callMethod(view, "setVisibilityByController", visible)
                    }
                }
            }

            val add = object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null || param.isSkipped) return
                    val baseAnchor = anchor.get(param.thisObject) as? View ?: return
                    val leftIconsContainer = baseAnchor.parent as? LinearLayout ?: return
                    val bvIndex = leftIconsContainer.indexOfChild(baseAnchor)
                    val lp = baseAnchor.layoutParams as? LinearLayout.LayoutParams ?: return
                    val dispatcher = XposedHelpers.callStaticMethod(dependency, "get", dark) ?: return
                    for (ti in textIcons) {
                        if (ti.atRight) continue
                        val present = (0 until leftIconsContainer.childCount).any {
                            leftIconsContainer.getChildAt(it).getTag(textIconTagId) == ti
                        }
                        if (present) continue
                        val iconView = createStatusbarTextIcon(baseAnchor.context, LinearLayout.LayoutParams(lp), ti)
                        val insertIdx = (bvIndex + 1).coerceIn(0, leftIconsContainer.childCount)
                        bindStatusbarTextIcon(iconView, dispatcher)
                        leftIconsContainer.addView(iconView, insertIdx)
                    }
                }
            }
            installHookGroup(listOf(show to visibility(true), hide to visibility(false), init to add))
        }

        val NetworkSpeedViewClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.views.NetworkSpeedView",
            lpparam.classLoader
        )
        if (NetworkSpeedViewClass != null) {
            ModuleHelper.findAndHookMethod(NetworkSpeedViewClass, "getSlot", object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val nsView = param.thisObject as? View ?: return
                    val tagData = nsView.getTag(textIconTagId)
                    if (tagData != null) {
                        val ti = tagData as? TextIcon
                        param.returnAndSkip(getSlotNameByType(ti?.iconType ?: 0))
                    }
                }
            })
        }

        DeviceInfoMonitor.hook(lpparam, showBatteryDetail, showDeviceTemp)
    }

    private fun getIconTextView(iconView: View): TextView {
        return if (newStyle) {
            XposedHelpers.getObjectField(iconView, "mNetworkSpeedNumberText") as TextView
        } else {
            iconView as TextView
        }
    }

    /**
     * Style and layout settings are applied once when the icon view is created.
     * Runtime changes to font size, margins, alignment, or fixed width require
     * a SystemUI restart.
     */
    private fun initStatusbarTextIcon(mContext: Context, lp: LinearLayout.LayoutParams, ti: TextIcon, iconView: View) {
        XposedHelpers.setObjectField(iconView, "mVisibleByController", true)
        XposedHelpers.setObjectField(iconView, "mShown", true)
        val iconTextView = getIconTextView(iconView)
        val res = mContext.resources
        val styleId = res.getIdentifier("TextAppearance.StatusBar.Clock", "style", "com.android.systemui")
        if (styleId != 0) iconTextView.setTextAppearance(styleId)
        val subKey = if (ti.iconType == 91) "batterytempandcurrent" else "showdevicetemperature"
        val fontSize = MainModule.mPrefs.getInt("system_statusbar_${subKey}_fontsize", 16) * 0.5f
        val opt = MainModule.mPrefs.getStringAsInt("system_statusbar_${subKey}_content", 1)
        if ((opt == 1 || opt == 4 || opt == 5) && !MainModule.mPrefs.getBoolean("system_statusbar_${subKey}_singlerow")) {
            iconTextView.maxLines = 2
            iconTextView.setLineSpacing(0f, if (fontSize > 8.5f) 0.85f else 0.9f)
        }
        iconTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, fontSize)
        if (MainModule.mPrefs.getBoolean("system_statusbar_${subKey}_bold")) {
            iconTextView.typeface = Typeface.DEFAULT_BOLD
        }
        var leftMargin = MainModule.mPrefs.getInt("system_statusbar_${subKey}_leftmargin", 8)
        leftMargin = HookUtils.dp2px(leftMargin * 0.5f).toInt()
        var rightMargin = MainModule.mPrefs.getInt("system_statusbar_${subKey}_rightmargin", 8)
        rightMargin = HookUtils.dp2px(rightMargin * 0.5f).toInt()
        var topMargin = 0
        val verticalOffset = MainModule.mPrefs.getInt("system_statusbar_${subKey}_verticaloffset", 8)
        if (verticalOffset != 8) {
            topMargin = HookUtils.dp2px((verticalOffset - 8) * 0.5f).toInt()
        }
        iconTextView.setPaddingRelative(leftMargin, topMargin, rightMargin, 0)
        val fixedWidth = MainModule.mPrefs.getInt("system_statusbar_${subKey}_fixedcontent_width", 10)
        if (fixedWidth > 10) {
            lp.width = HookUtils.dp2px(fixedWidth.toFloat()).toInt()
        }
        iconView.layoutParams = lp

        val align = MainModule.mPrefs.getStringAsInt("system_statusbar_${subKey}_align", 1)
        when (align) {
            2 -> iconTextView.textAlignment = View.TEXT_ALIGNMENT_TEXT_START
            3 -> iconTextView.textAlignment = View.TEXT_ALIGNMENT_CENTER
            4 -> iconTextView.textAlignment = View.TEXT_ALIGNMENT_TEXT_END
        }
    }

    private fun createStatusbarTextIcon(mContext: Context, lp: LinearLayout.LayoutParams, ti: TextIcon): View {
        val iconView = LayoutInflater.from(mContext).inflate(statusbarTextIconLayoutResId, null)
        iconView.setTag(textIconTagId, ti)
        if (!newStyle) {
            XposedHelpers.setObjectField(iconView, "mVisibilityByDisableInfo", 0)
        } else {
            val mNumber = iconView.findViewWithTag<View>("network_speed_number")
            XposedHelpers.setObjectField(iconView, "mNetworkSpeedNumberText", mNumber)
            val mUnit = iconView.findViewWithTag<View>("network_speed_unit")
            XposedHelpers.setObjectField(iconView, "mNetworkSpeedUnitText", mUnit)
        }
        initStatusbarTextIcon(mContext, lp, ti, iconView)
        return iconView
    }

    // Views inserted directly have no DarkIconManager. A manager-owned holder already has
    // its own add/remove path and only needs to subscribe to the current readings.
    private fun bindStatusbarTextIcon(view: View, dispatcher: Any? = null) {
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                val icon = view.getTag(textIconTagId) as? TextIcon ?: return
                mStatusbarTextIcons.add(WeakReference(view))
                if (dispatcher != null) ModuleHelper.guarded("Attach status bar reading") {
                    XposedHelpers.callMethod(dispatcher, "addDarkReceiver", view)
                }
                ModuleHelper.guarded("Restore status bar reading") {
                    val (show, text) = DeviceInfoMonitor.currentReading(icon.iconType)
                    displayReading(view, show, text)
                }
            }

            override fun onViewDetachedFromWindow(view: View) {
                mStatusbarTextIcons.removeAll { it.get() == null || it.get() === view }
                if (dispatcher != null) ModuleHelper.guarded("Detach status bar reading") {
                    XposedHelpers.callMethod(dispatcher, "removeDarkReceiver", view)
                }
            }
        }
        view.addOnAttachStateChangeListener(listener)
        if (view.isAttachedToWindow) listener.onViewAttachedToWindow(view)
    }

    @JvmStatic
    internal fun updateDeviceInfoIcon(type: Int, show: Boolean, text: String) {
        val it = mStatusbarTextIcons.iterator()
        while (it.hasNext()) {
            val ref = it.next()
            val iconView = ref.get()
            if (iconView == null) {
                it.remove()
                continue
            }
            val icon = iconView.getTag(textIconTagId) as? TextIcon ?: continue
            if (icon.iconType == type) displayReading(iconView, show, text)
        }
    }

    private fun displayReading(view: View, show: Boolean, text: String) {
        XposedHelpers.callMethod(view, "setBlocked", !show)
        if (!show) return
        if (newStyle) XposedHelpers.callMethod(view, "setNetworkSpeed", text, "")
        else XposedHelpers.callMethod(view, "setNetworkSpeed", text)
    }

    @JvmStatic
    fun DualRowStatusbarHook(lpparam: PackageReadyParam) {
        ModuleHelper.guarded("Dual row status bar") { DualRowStatusBar(lpparam.classLoader).install() }
    }

    internal fun addDeviceInfoIcons(row: LinearLayout, loader: ClassLoader) {
        val prefs = MainModule.mPrefs
        fun atRight(key: String) = prefs.getBoolean(key) && prefs.getBoolean(key + "_atright")
        val battery = atRight("system_statusbar_batterytempandcurrent")
        val temperature = atRight("system_statusbar_showdevicetemperature")
        if (!battery && !temperature) return
        val dark = XposedHelpers.findClassIfExists("com.android.systemui.plugins.DarkIconDispatcher", loader) ?: return
        val dependency = XposedHelpers.findClassIfExists("com.android.systemui.Dependency", loader) ?: return
        val dispatcher = XposedHelpers.callStaticMethod(dependency, "get", dark) ?: return
        fun add(type: Int) {
            val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            val view = createStatusbarTextIcon(row.context, params, TextIcon(true, type))
            bindStatusbarTextIcon(view, dispatcher)
            row.addView(view, row.childCount - 1)
        }
        if (temperature) add(92)
        if (battery) add(91)
    }

    @JvmStatic
    fun DualRowSignalHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val viewClass = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.StatusBarMobileView", loader) ?: return
        val stateClass = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.phone.StatusBarSignalPolicy\$MobileIconState", loader) ?: return
        val state = try {
            DualRowSignal(stateClass)
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            return
        }
        val apply = XposedHelpers.findMethodExactIfExists(viewClass, "applyMobileState", stateClass)?.takeIf {
            it.returnType == Void.TYPE
        } ?: return
        val initState = XposedHelpers.findMethodExactIfExists(viewClass, "initViewState", stateClass)?.takeIf {
            it.returnType == Void.TYPE
        } ?: return
        val updateState = XposedHelpers.findMethodExactIfExists(viewClass, "updateState", stateClass)?.takeIf {
            it.returnType == Boolean::class.javaPrimitiveType
        } ?: return
        val recolor = XposedHelpers.findMethodExactIfExists(viewClass, "updateImageDrawable")?.takeIf {
            it.returnType == Void.TYPE
        } ?: return
        // Projection precedes optional left-side forwarding on the ordinary controller.
        val setIcons = XposedHelpers.findMethodExactIfExists(
            StatusBarIconPlacement.RIGHT, loader, "setMobileIcons", String::class.java, List::class.java
        )?.takeIf { it.returnType == Void.TYPE } ?: return
        val appCreate = XposedHelpers.findMethodExactIfExists(
            "com.android.systemui.SystemUIApplication", loader, "onCreate"
        ) ?: return
        val mobile = XposedHelpers.findFieldIfExists(viewClass, "mMobile")?.takeIf {
            ImageView::class.java.isAssignableFrom(it.type)
        } ?: return
        val roaming = XposedHelpers.findFieldIfExists(viewClass, "mSmallRoaming")?.takeIf {
            ImageView::class.java.isAssignableFrom(it.type)
        } ?: return
        val hd = XposedHelpers.findFieldIfExists(viewClass, "mSmallHd")?.takeIf {
            View::class.java.isAssignableFrom(it.type)
        } ?: return
        val light = XposedHelpers.findFieldIfExists(viewClass, "mLight")?.takeIf {
            it.type == Boolean::class.javaPrimitiveType
        } ?: return
        val tint = XposedHelpers.findFieldIfExists(viewClass, "mUseTint")?.takeIf {
            it.type == Boolean::class.javaPrimitiveType
        } ?: return

        val resources = AtomicReference<DualSignalResources>()
        val installHandles = ArrayList<CustomMethodUnhooker>(7)
        fun hook(method: Method, callback: MethodHook): Boolean {
            val handle = ModuleHelper.hookMethod(method, callback) ?: return false
            installHandles.add(handle)
            return true
        }

        fun overlay(view: View): DualRowSignalOverlay? =
            view.getTag(R.id.a13_dual_signal_overlay) as? DualRowSignalOverlay

        fun draw(view: View, renderer: DualRowSignalOverlay, assets: DualSignalResources) {
            val color = when {
                assets.drawables.size == 3 && tint.getBoolean(view) -> 2
                !light.getBoolean(view) -> 1
                else -> 0
            }
            val icons = assets.drawables[color]
            val count = DualRowSignal.LEVEL_COUNT
            renderer.show(icons[renderer.levels / count], icons[count + renderer.levels % count])
        }

        val restoreNative = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val view = param.thisObject as? View ?: return
                overlay(view)?.restore()
            }
        }
        var installed = false
        try {
            if (!hook(initState, restoreNative) || !hook(updateState, restoreNative)) return
            if (!hook(apply, object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    val assets = resources.get() ?: return
                    val view = param.thisObject as? View ?: return
                    val current = overlay(view)
                    val levels = if (param.throwable == null) DualRowSignal.levels(param.getArg(0)) else null
                    if (levels == null) {
                        if (current != null) {
                            current.restore()
                            view.setTag(R.id.a13_dual_signal_overlay, null)
                        }
                        return
                    }
                    val renderer = current ?: DualRowSignalOverlay(
                        mobile.get(view) as? ImageView ?: return,
                        roaming.get(view) as? ImageView ?: return,
                        hd.get(view) as? View ?: return
                    ).also { view.setTag(R.id.a13_dual_signal_overlay, it) }
                    renderer.levels = levels
                    draw(view, renderer, assets)
                }
            })) return
            if (!hook(recolor, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val view = param.thisObject as? View ?: return
                    overlay(view)?.restore()
                }

                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null) return
                    val view = param.thisObject as? View ?: return
                    val renderer = overlay(view) ?: return
                    val assets = resources.get() ?: return
                    draw(view, renderer, assets)
                }
            })) return
            val shouldHide = ::shouldHideMobileSignal
            if (!hook(setIcons, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val assets = resources.get() ?: return
                    val states = param.getArg(1) as? List<*> ?: return
                    val projected = state.project(states, assets.nativeLevels, shouldHide) ?: return
                    param.args[1] = projected
                }
            })) return

            val rightMargin = MainModule.mPrefs.getInt("system_statusbar_dualsimin2rows_rightmargin", 0)
            val leftMargin = MainModule.mPrefs.getInt("system_statusbar_dualsimin2rows_leftmargin", 0)
            val iconScale = MainModule.mPrefs.getInt("system_statusbar_dualsimin2rows_scale", 10)
            val verticalOffset = MainModule.mPrefs.getInt("system_statusbar_dualsimin2rows_verticaloffset", 8)
            if (rightMargin > 0 || leftMargin > 0 || iconScale != 10 || verticalOffset != 8) {
                val init = XposedHelpers.findMethodExactIfExists(viewClass, "init") ?: return
                if (!hook(init, object : MethodHook() {
                    override fun after(param: AfterHookCallback) {
                        if (param.throwable != null || resources.get() == null) return
                        val view = param.thisObject as? LinearLayout ?: return
                        val density = view.resources.displayMetrics
                        val left = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, leftMargin * 0.5f, density)
                        val right = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, rightMargin * 0.5f, density)
                        if (leftMargin > 0 || rightMargin > 0) view.setPadding(left.toInt(), 0, right.toInt(), 0)
                        val primary = mobile.get(view) as? View ?: return
                        if (verticalOffset != 8) {
                            val offset = TypedValue.applyDimension(
                                TypedValue.COMPLEX_UNIT_DIP, (verticalOffset - 8) * 0.5f, density
                            )
                            (primary.parent as? FrameLayout)?.translationY = offset
                        }
                        if (iconScale != 10) {
                            val secondary = roaming.get(view) as? View ?: return
                            val height = TypedValue.applyDimension(
                                TypedValue.COMPLEX_UNIT_DIP, 20 * iconScale / 10f, density
                            ).toInt()
                            for (image in arrayOf(primary, secondary)) {
                                val params = image.layoutParams as? FrameLayout.LayoutParams
                                    ?: FrameLayout.LayoutParams(-2, -1)
                                params.height = height
                                params.gravity = Gravity.CENTER
                                image.layoutParams = params
                            }
                        }
                    }
                })) return
            }

            val singleMobileType = MainModule.mPrefs.getBoolean("system_statusbar_mobiletype_single")
            val style = MainModule.mPrefs.getString("system_statusbar_dualsimin2rows_style", "")
            val suffix = if (style.isEmpty()) "" else "_$style"
            val colors = if (style == "theme") arrayOf("", "_dark") else arrayOf("", "_dark", "_tint")
            if (!hook(appCreate, object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null || resources.get() != null) return
                    val context = param.thisObject as? Context ?: return
                    val nativeLevels = SparseIntArray(7)
                    val count = DualRowSignal.LEVEL_COUNT
                    for (level in 0..count) {
                        val name = if (level == count) "stat_sys_signal_null" else "stat_sys_signal_$level"
                        val id = context.resources.getIdentifier(name, "drawable", lpparam.packageName)
                        if (id != 0) nativeLevels.put(id, level)
                    }
                    if (nativeLevels.size() == 0) return
                    val moduleResources = ModuleHelper.getModuleRes(context)
                    val resourceHooks = MainModule.getResHooks()
                    val drawables = Array(colors.size) { color ->
                        IntArray(2 * count) { index ->
                            val name = "statusbar_signal_${index / count + 1}_${index % count}${colors[color]}$suffix"
                            val id = moduleResources.getIdentifier(name, "drawable", HookUtils.modulePkg)
                            if (id == 0) return
                            resourceHooks.addResource(name, id).takeIf { it != 0 } ?: return
                        }
                    }
                    if (!singleMobileType) {
                        resourceHooks.setDensityReplacement("com.android.systemui", "dimen", "status_bar_mobile_type_half_to_top_distance", 3f)
                        resourceHooks.setDensityReplacement("com.android.systemui", "dimen", "status_bar_mobile_left_inout_over_strength", 0f)
                        resourceHooks.setDensityReplacement("com.android.systemui", "dimen", "status_bar_mobile_type_middle_to_strength_start", -0.4f)
                    }
                    resources.set(DualSignalResources(nativeLevels, drawables))
                }
            })) return
            installed = true
        } finally {
            if (!installed) {
                for (handle in installHandles.asReversed()) {
                    try {
                        handle.unhook()
                    } catch (t: Throwable) {
                        RuntimeFatality.throwIfFatal(t)
                        XposedHelpers.log(t)
                    }
                }
            }
        }
    }

    private class DualSignalResources(val nativeLevels: SparseIntArray, val drawables: Array<IntArray>)

    @JvmStatic
    fun StatusBarClockPositionHook(lpparam: PackageReadyParam) {
        val position = MainModule.mPrefs.getStringAsInt("system_statusbar_clock_position", 1)
        if (position !in 2..3) return
        val center = position == 2
        ModuleHelper.guarded("status bar clock position") {
            val base = XposedHelpers.findClass("com.android.systemui.statusbar.phone.PhoneStatusBarView", lpparam.classLoader)
            val miui = XposedHelpers.findClass("com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView", lpparam.classLoader)
            // Both A13 layouts bind R.id.clock to the base class. Only MIUI 14 also stores mMiuiClock.
            val clock = XposedHelpers.findField(base, "mClock")
            val cutout = XposedHelpers.findField(base, "mCutoutSpace")
            val type = XposedHelpers.findField(miui, "mCurrentStatusBarType")
            if (type.type != Integer.TYPE) return@guarded
            val icons = XposedHelpers.findField(miui, "mSystemIconArea")
            val left = XposedHelpers.findField(miui, "mStatusBarLeftContainer")
            val drip = XposedHelpers.findFieldIfExists(miui, "mDripStatusBarLeftStatusIconArea")
            val notifications = XposedHelpers.findFieldIfExists(miui, "mDripStatusBarNotificationIconArea")
            val hooks = mutableListOf<Pair<Method, MethodHook>>()
            hooks += base.getDeclaredMethod("updateLayoutForCutout") to object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null) return
                    val bar = param.thisObject as? View ?: return
                    if (!miui.isInstance(bar)) return
                    val area = icons.get(bar) as? View ?: return
                    val row = area.parent as? ClockIconRow ?: return
                    val gap = cutout.get(bar) as? View ?: return
                    val start = left.get(bar) as? View ?: return
                    if (row.parent !== gap.parent || start.parent !== row.parent) return
                    row.align(bar, start, gap, area, type.getInt(bar) == 0, center, notifications?.get(bar) as? View)
                }
            }
            if (center) {
                hooks += miui.getDeclaredMethod("updateNotificationIconAreaInnnerParent") to object : MethodHook() {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val bar = chain.thisObject
                        if (type.getInt(bar) != 0 || (icons.get(bar) as? View)?.parent !is ClockIconRow) {
                            return chain.proceed()
                        }
                        // Route notifications to the left only for this call, including on nested updates.
                        type.setInt(bar, 1)
                        try {
                            return chain.proceed()
                        } finally {
                            type.setInt(bar, 0)
                        }
                    }
                }
            }
            hooks += miui.getDeclaredMethod("onFinishInflate") to object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null) return
                    val bar = param.thisObject
                    ClockIconRow.place(clock.get(bar) as? View ?: return,
                        left.get(bar) as? LinearLayout ?: return, cutout.get(bar) as? View ?: return,
                        icons.get(bar) as? View ?: return, drip?.get(bar) as? View, center)
                }
            }
            installHookGroup(hooks)
        }
    }

    @JvmStatic
    fun NoNetworkSpeedSeparatorHook(lpparam: PackageReadyParam) {
        val hideSplitterHook = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val tv = param.thisObject as? TextView ?: return
                tv.visibility = View.GONE
                param.returnAndSkip(null)
            }
        }
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.views.NetworkSpeedSplitter", lpparam.classLoader, "onClockVisibilityChanged", Int::class.javaPrimitiveType, hideSplitterHook)
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.views.NetworkSpeedSplitter", lpparam.classLoader, "onNetworkSpeedVisibilityChanged", Int::class.javaPrimitiveType, hideSplitterHook)
    }

    private const val NETWORK_SPEED_CONTROLLER = "com.android.systemui.statusbar.policy.NetworkSpeedController"

    private fun speedFormat(controller: Class<*>): Method? =
        XposedHelpers.findMethodExactIfExists(controller, "formatSpeed", Context::class.java, Long::class.javaPrimitiveType)
            ?.takeIf { it.returnType == String::class.java || it.returnType == Array<String>::class.java }

    private fun slowSpeedThreshold(): Long =
        MainModule.mPrefs.getInt("system_detailednetspeed_lowlevel", 1).coerceIn(1, 1024) * 1024L

    @JvmStatic
    fun FormatNetworkSpeedHook(lpparam: PackageReadyParam) {
        val controller = XposedHelpers.findClassIfExists(NETWORK_SPEED_CONTROLLER, lpparam.classLoader) ?: return
        val format = speedFormat(controller) ?: return
        ModuleHelper.hookMethod(format, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val text = param.result ?: return
                val bytes = param.getArg(1) as? Long ?: return
                val prefs = MainModule.mPrefs
                val hide = prefs.getBoolean("system_detailednetspeed_low") && bytes < slowSpeedThreshold()
                val result = NetworkSpeedText.format(text, hide, prefs.getBoolean("system_detailednetspeed_secunit"),
                    prefs.getBoolean("system_detailednetspeed_fakedualrow"))
                if (text !== result) param.result = result
            }
        })
    }

    private val dualRowWeights = Array(5) { (3 + it).toFloat() to (7 - it).toFloat() }

    @JvmStatic
    internal fun resolveDualRowsCutoutWeights(leftRatio: Int): Pair<Float, Float> =
        dualRowWeights[leftRatio.coerceIn(3, 7) - 3]

    @JvmStatic
    fun MobileTypeSingleHook(lpparam: PackageReadyParam) {
        val singleTypeHook = object : MethodHook(XposedInterface.PRIORITY_HIGHEST) {
            override fun before(param: BeforeHookCallback) {
                val mobileIconState = param.getArg(0)
                XposedHelpers.setObjectField(mobileIconState, "showMobileDataTypeSingle", true)
            }

            override fun after(param: AfterHookCallback) {
                val mMobileLeftContainer = XposedHelpers.getObjectField(param.thisObject, "mMobileLeftContainer")
                XposedHelpers.callMethod(mMobileLeftContainer, "setVisibility", 8)
            }
        }
        ModuleHelper.hookAllMethods("com.android.systemui.statusbar.StatusBarMobileView", lpparam.classLoader, "initViewState", singleTypeHook)
        ModuleHelper.hookAllMethods("com.android.systemui.statusbar.StatusBarMobileView", lpparam.classLoader, "updateState", singleTypeHook)

        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.StatusBarMobileView", lpparam.classLoader, "init", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                val res = mContext.resources
                val mMobileGroup = XposedHelpers.getObjectField(param.thisObject, "mMobileGroup") as? LinearLayout ?: return
                val mMobileTypeSingle = XposedHelpers.getObjectField(param.thisObject, "mMobileTypeSingle") as? TextView ?: return
                if (!MainModule.mPrefs.getBoolean("system_statusbar_mobiletype_single_atleft")) {
                    mMobileGroup.removeView(mMobileTypeSingle)
                    mMobileGroup.addView(mMobileTypeSingle)
                }
                val mlp = mMobileTypeSingle.layoutParams as? ViewGroup.MarginLayoutParams ?: ViewGroup.MarginLayoutParams(0, 0)
                val leftMargin = MainModule.mPrefs.getInt("system_statusbar_mobiletype_single_leftmargin", 4)
                val marginLeft = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    leftMargin * 0.5f,
                    res.displayMetrics
                )
                mlp.leftMargin = marginLeft.toInt()
                val rightMargin = MainModule.mPrefs.getInt("system_statusbar_mobiletype_single_rightmargin", 0)
                if (rightMargin > 0) {
                    val marginRight = TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        rightMargin * 0.5f,
                        res.displayMetrics
                    )
                    mlp.rightMargin = marginRight.toInt()
                }
                val verticalOffset = MainModule.mPrefs.getInt("system_statusbar_mobiletype_single_verticaloffset", 8)
                if (verticalOffset != 8) {
                    val marginTop = TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        (verticalOffset - 8) * 0.5f,
                        res.displayMetrics
                    )
                    mlp.topMargin = marginTop.toInt()
                }
                mMobileTypeSingle.layoutParams = mlp
                val fontSize = MainModule.mPrefs.getInt("system_statusbar_mobiletype_single_fontsize", 27)
                mMobileTypeSingle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, fontSize * 0.5f)
                if (MainModule.mPrefs.getBoolean("system_statusbar_mobiletype_single_bold")) {
                    mMobileTypeSingle.typeface = Typeface.DEFAULT_BOLD
                }
            }
        })
    }

    @JvmStatic
    fun HorizMarginHook(lpparam: PackageReadyParam) {
        val horizHook = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val leftMargin = MainModule.mPrefs.getInt("system_statusbar_horizmargin_left", 16)
                val marginLeft = HookUtils.dp2px(leftMargin.toFloat())
                val rightMargin = MainModule.mPrefs.getInt("system_statusbar_horizmargin_right", 16)
                val marginRight = HookUtils.dp2px(rightMargin.toFloat())
                param.returnAndSkip(android.util.Pair(marginLeft.toInt(), marginRight.toInt()))
            }
        }
        val StatusBarWindowViewCls = "com.android.systemui.statusbar.window.StatusBarWindowView"
        ModuleHelper.hookAllMethods(StatusBarWindowViewCls, lpparam.classLoader, "paddingNeededForCutoutAndRoundedCorner", horizHook)
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.phone.StatusBarContentInsetsProvider", lpparam.classLoader, "getStatusBarContentInsetsForCurrentRotation", horizHook)
    }

    @JvmStatic
    fun HideIconsClockHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.phone.MiuiCollapsedStatusBarFragment", lpparam.classLoader, "showClock", Boolean::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                XposedHelpers.callMethod(param.thisObject, "hideClockInternal", 8, false)
                if (!newStyle) {
                    XposedHelpers.callMethod(param.thisObject, "hideNetworkSpeedSplitter", 8, false)
                }
                param.returnAndSkip(null)
            }
        })
    }

    @JvmStatic
    fun HideIconsVoWiFiHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethodSilently("com.android.systemui.MiuiOperatorCustomizedPolicy\$MiuiOperatorConfig", lpparam.classLoader, "getHideVowifi", HookerClassHelper.returnConstant(true))
    }

    @JvmStatic
    fun HideIconsSignalHook(lpparam: PackageReadyParam) {
        val beforeUpdate = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mobileIconState = param.getArg(0)
                if (shouldHideMobileSignal(mobileIconState ?: return)) {
                    XposedHelpers.setObjectField(mobileIconState, "visible", false)
                    return
                }
                if (MainModule.mPrefs.getBoolean("system_statusbaricons_roaming")) {
                    XposedHelpers.setObjectField(mobileIconState, "roaming", false)
                }
                if (MainModule.mPrefs.getBoolean("system_statusbaricons_volte")) {
                    XposedHelpers.setObjectField(mobileIconState, "volte", false)
                    XposedHelpers.setObjectField(mobileIconState, "speechHd", false)
                }
            }
        }
        ModuleHelper.hookAllMethods("com.android.systemui.statusbar.StatusBarMobileView", lpparam.classLoader, "initViewState", beforeUpdate)
        ModuleHelper.hookAllMethods("com.android.systemui.statusbar.StatusBarMobileView", lpparam.classLoader, "updateState", beforeUpdate)
    }

    private fun shouldHideMobileSignal(state: Any): Boolean {
        val prefs = MainModule.mPrefs
        if (prefs.getBoolean("system_statusbaricons_signal") &&
            (!prefs.getBoolean("system_statusbaricons_signal_wificonnected") ||
                XposedHelpers.getBooleanField(state, "wifiAvailable"))) return true
        val hideFirst = prefs.getBoolean("system_statusbaricons_sim1")
        val hideSecond = prefs.getBoolean("system_statusbaricons_sim2")
        val hideWithoutData = prefs.getBoolean("system_statusbaricons_sim_nodata")
        if (!hideFirst && !hideSecond && !hideWithoutData) return false
        val subId = XposedHelpers.getIntField(state, "subId")
        if (hideWithoutData && subId != SubscriptionManager.getDefaultDataSubscriptionId()) return true
        if (!hideFirst && !hideSecond) return false
        val slot = SubscriptionManager.getSlotIndex(subId)
        return (hideFirst && slot == 0) || (hideSecond && slot == 1)
    }

    private fun checkSlot(slotName: String?): Boolean {
        return try {
            ("headset" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_headset")) ||
            ("wireless_headset" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_wireless_headset")) ||
            ("volume" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_sound")) ||
            ("zen" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_dnd")) ||
            ("alarm_clock" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_alarm")) ||
            ("managed_profile" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_profile")) ||
            ("vpn" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_vpn")) ||
            ("airplane" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_airplane")) ||
            ("nfc" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_nfc")) ||
            ("second_space" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_secondspace")) ||
            ("location" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_gps")) ||
            ("wifi" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_wifi")) ||
            ("slave_wifi" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_dualwifi")) ||
            ("hotspot" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_hotspot")) ||
            ("no_sim" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_nosims")) ||
            ("bluetooth_handsfree_battery" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_btbattery")) ||
            ("ble_unlock_mode" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_ble_unlock")) ||
            ("hd" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_volte"))
        } catch (t: Throwable) {
            if (t is OutOfMemoryError || t is ThreadDeath || t is VirtualMachineError) throw t
            XposedHelpers.log(t)
            false
        }
    }

    @JvmStatic
    fun HideIconsHook(lpparam: PackageReadyParam) {
        val iconHook = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val iconType = param.getArg(0) as? String ?: return
                if (checkSlot(iconType)) {
                    param.args[1] = false
                }
            }
        }
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.phone.StatusBarIconControllerImpl", lpparam.classLoader, "setIconVisibility", String::class.java, Boolean::class.javaPrimitiveType, iconHook)
        if (!newStyle) {
            ModuleHelper.findAndHookMethodSilently("com.android.systemui.statusbar.phone.MiuiDripLeftStatusBarIconControllerImpl", lpparam.classLoader, "setIconVisibility", String::class.java, Boolean::class.javaPrimitiveType, iconHook)
        }
    }

    @JvmStatic
    fun HideIconsFromSystemManager(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.phone.StatusBarIconControllerImpl", lpparam.classLoader, "setIcon", String::class.java, "com.android.internal.statusbar.StatusBarIcon", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val slotName = param.getArg(0) as? String ?: return
                if (
                    ("stealth" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_privacy")) ||
                    ("mute" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_mute")) ||
                    ("speakerphone" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_speaker")) ||
                    ("call_record" == slotName && MainModule.mPrefs.getBoolean("system_statusbaricons_record"))
                ) {
                    XposedHelpers.setObjectField(param.getArg(1), "visible", false)
                }
            }
        })
    }

    private const val NET_SPEED_STATE_TAG = "customiuizerNetSpeedState"

    @JvmStatic
    fun NetSpeedIntervalHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod(NETWORK_SPEED_CONTROLLER, lpparam.classLoader, "postUpdateNetworkSpeedDelay", Long::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val originInterval = param.getArg(0) as? Long ?: return
                if (originInterval == 4000L) {
                    val seconds = MainModule.mPrefs.getInt("system_netspeedinterval", 4)
                    if (seconds in 1..10 && seconds != 4) param.args[0] = seconds * 1000L
                }
            }
        })
    }

    @JvmStatic
    fun DetailedNetSpeedHook(lpparam: PackageReadyParam) {
        val controller = XposedHelpers.findClassIfExists(NETWORK_SPEED_CONTROLLER, lpparam.classLoader) ?: return
        val textType = speedFormat(controller)?.returnType ?: return
        val update = XposedHelpers.findMethodExactIfExists(controller, "updateText", textType)
            ?.takeIf { it.returnType == Void.TYPE } ?: return
        val measureSpeed = XposedHelpers.findMethodExactIfExists(controller, "updateNetworkSpeed")
            ?.takeIf { it.returnType == Void.TYPE } ?: return
        val context = XposedHelpers.findFieldIfExists(controller, "mContext") ?: return
        val reader = NetworkSpeedSampler.Reader()
        val measure = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val owner = param.thisObject ?: return
                val sampler = XposedHelpers.getAdditionalInstanceField(owner, NET_SPEED_STATE_TAG) as? NetworkSpeedSampler
                    ?: NetworkSpeedSampler().also { XposedHelpers.setAdditionalInstanceField(owner, NET_SPEED_STATE_TAG, it) }
                val counters = ModuleHelper.guarded<NetworkSpeedSampler.Counters?>("Read network speed", null) {
                    (context.get(owner) as? Context)?.let(reader::read)
                }
                sampler.update(counters)
            }
        }

        val display = object : MethodHook() {
            private var formatter: NetworkSpeedText.Formatter? = null

            override fun before(param: BeforeHookCallback) {
                val owner = param.thisObject ?: return
                val empty = when (val input = param.getArg(0)) {
                    is String -> input.isEmpty()
                    is Array<*> -> {
                        if (input.size != 2 || input[0] !is String || input[1] !is String) return
                        input[0] == "" && input[1] == ""
                    }
                    else -> return
                }
                // clearNetworkSpeed also calls updateText. Keep its empty value and discard the old baseline.
                if (empty) {
                    XposedHelpers.removeAdditionalInstanceField(owner, NET_SPEED_STATE_TAG)
                    return
                }
                val sample = (XposedHelpers.getAdditionalInstanceField(owner, NET_SPEED_STATE_TAG) as? NetworkSpeedSampler)
                    ?.rates ?: return
                val host = context.get(owner) as? Context ?: return
                val format = NetworkSpeedText.Formatter.forContext(host, formatter)
                formatter = format
                val prefs = MainModule.mPrefs
                val shortUnit = prefs.getBoolean("system_detailednetspeed_secunit")
                val hideLow = prefs.getBoolean("system_detailednetspeed_low")
                val threshold = slowSpeedThreshold()
                val icons = prefs.getStringAsInt("system_detailednetspeed_icon", 2)
                val tx = format.line(sample.tx, true, threshold, hideLow, shortUnit, icons)
                val rx = format.line(sample.rx, false, threshold, hideLow, shortUnit, icons)
                val text = tx + "\n" + rx
                param.args[0] = if (textType == String::class.java) text else arrayOf(text, "")
            }
        }
        ModuleHelper.guarded("Detailed network speed") {
            installHookGroup(listOf(update to display, measureSpeed to measure))
        }
    }

    @JvmStatic
    fun ForceClockUseSystemFontsHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.clock.MiuiBaseClock", lpparam.classLoader, "updateViewsTextSize", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mTimeText = XposedHelpers.getObjectField(param.thisObject, "mTimeText") as? TextView ?: return
                mTimeText.typeface = Typeface.DEFAULT
            }
        })
        ModuleHelper.findAndHookMethod("com.miui.clock.MiuiLeftTopLargeClock", lpparam.classLoader, "onLanguageChanged", String::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mTimeText = XposedHelpers.getObjectField(param.thisObject, "mCurrentDateLarge") as? TextView ?: return
                mTimeText.typeface = Typeface.DEFAULT
            }
        })
    }

    @JvmStatic
    fun HideMobileNetworkIndicatorHook(lpparam: PackageReadyParam) {
        val singleMobileType = MainModule.mPrefs.getBoolean("system_statusbar_mobiletype_single")
        val showOnWifi = MainModule.mPrefs.getBoolean("system_statusbar_mobiletype_show_wificonnected")
        val hideMobileActivity = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val opt = MainModule.mPrefs.getStringAsInt("system_mobiletypeicon", 1)
                val hideIndicator = MainModule.mPrefs.getBoolean("system_networkindicator_mobile")
                val mMobileType = XposedHelpers.getObjectField(param.thisObject, "mMobileType") as? View ?: return
                val mobileIconState = param.getArg(0)
                val dataConnected = XposedHelpers.getObjectField(mobileIconState, "dataConnected") as? Boolean ?: false
                val wifiAvailable = XposedHelpers.getObjectField(mobileIconState, "wifiAvailable") as? Boolean ?: false
                if (opt == 3) {
                    if (singleMobileType) {
                        val mMobileTypeSingle = XposedHelpers.getObjectField(param.thisObject, "mMobileTypeSingle") as? TextView
                        mMobileTypeSingle?.visibility = View.GONE
                    } else {
                        mMobileType.visibility = View.GONE
                    }
                } else if (opt == 1) {
                    val viz = if (dataConnected && (!wifiAvailable || showOnWifi)) View.VISIBLE else View.GONE
                    if (singleMobileType) {
                        val mMobileTypeSingle = XposedHelpers.getObjectField(param.thisObject, "mMobileTypeSingle") as? TextView
                        mMobileTypeSingle?.visibility = viz
                    } else {
                        mMobileType.visibility = viz
                    }
                } else if (opt == 2) {
                    val viz = if (!wifiAvailable || showOnWifi) View.VISIBLE else View.GONE
                    if (singleMobileType) {
                        val mMobileTypeSingle = XposedHelpers.getObjectField(param.thisObject, "mMobileTypeSingle") as? TextView
                        mMobileTypeSingle?.visibility = viz
                    } else {
                        mMobileType.visibility = viz
                    }
                }
                val mLeftInOut = XposedHelpers.getObjectField(param.thisObject, "mLeftInOut") as? View ?: return
                if (hideIndicator) {
                    val mRightInOut = XposedHelpers.getObjectField(param.thisObject, "mRightInOut") as? View ?: return
                    mLeftInOut.visibility = View.GONE
                    mRightInOut.visibility = View.GONE
                }
                if (wifiAvailable && showOnWifi && !miui.os.Build.IS_INTERNATIONAL_BUILD && (dataConnected || opt == 2)) {
                    val mSmallHd = XposedHelpers.getObjectField(param.thisObject, "mSmallHd") as? View ?: return
                    mSmallHd.visibility = View.GONE
                }
                if (!singleMobileType) {
                    val mMobileLeftContainer = XposedHelpers.getObjectField(param.thisObject, "mMobileLeftContainer") as? View ?: return
                    mMobileLeftContainer.visibility = if (mMobileType.visibility == View.GONE && mLeftInOut.visibility == View.GONE) View.GONE else View.VISIBLE
                }
            }
        }
        ModuleHelper.hookAllMethods("com.android.systemui.statusbar.StatusBarMobileView", lpparam.classLoader, "initViewState", hideMobileActivity)
        ModuleHelper.hookAllMethods("com.android.systemui.statusbar.StatusBarMobileView", lpparam.classLoader, "updateState", hideMobileActivity)
    }
}
