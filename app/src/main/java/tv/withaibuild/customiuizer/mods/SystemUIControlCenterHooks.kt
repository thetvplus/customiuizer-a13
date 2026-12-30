package tv.withaibuild.customiuizer.mods

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.app.Application
import android.content.BroadcastReceiver
import android.content.pm.ApplicationInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.UserHandle
import android.util.TypedValue
import android.telephony.SubscriptionManager
import android.text.TextUtils
import android.util.AttributeSet
import android.util.DisplayMetrics
import android.util.SparseIntArray
import android.view.Display
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import miui.process.ForegroundInfo
import miui.process.ProcessManager
import miui.telephony.TelephonyManager
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.ResourceHooks
import tv.withaibuild.customiuizer.mods.utils.StepCounterController
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findField
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findMethodExact
import tv.withaibuild.customiuizer.mods.utils.installHookGroup
import tv.withaibuild.customiuizer.utils.HookUtils
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.ArrayList
import java.util.Locale

@Suppress("UNUSED_PARAMETER")
object SystemUIControlCenterHooks {

    private const val STATUS_BAR_CLS = "com.android.systemui.statusbar.phone.CentralSurfacesImpl"
    private var scaledTileWidthDim = -1f
    private const val VOLUME_BLUR_OWNED = "a13.volume.blur"

    internal fun installPluginHooks(host: ClassLoader, columns: Int, rows: Int, gestures: Boolean) {
        if (gestures) {
            ModuleHelper.findAndHookMethod(STATUS_BAR_CLS, host, "onTouchEvent", MotionEvent::class.java,
                StatusBarGesture(host, false))
        }
        val factoryMethod = XposedHelpers.findMethodExactIfExists(
            "com.android.systemui.shared.plugins.PluginInstance\$Factory", host, "getClassLoader",
            ApplicationInfo::class.java, ClassLoader::class.java
        ) ?: return
        if (factoryMethod.returnType != ClassLoader::class.java) return

        ModuleHelper.hookMethod(factoryMethod, object : MethodHook() {
            // PluginManagerImpl can clear the package cache and load a new copy in this process.
            private val installed = ArrayList<WeakReference<ClassLoader>>(1)

            @Synchronized
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val appInfo = param.getArg(0) as? ApplicationInfo ?: return
                if (appInfo.packageName != "miui.systemui.plugin") return
                val loader = param.result as? ClassLoader ?: return
                for (i in installed.lastIndex downTo 0) {
                    val previous = installed[i].get()
                    if (previous === loader) return
                    if (previous == null) installed.removeAt(i)
                }
                // Claim before any legacy installer can partially succeed or re-enter this callback.
                installed.add(WeakReference(loader))
                ModuleHelper.guarded("Control center plugin") { installPluginFeatures(loader) }
                if (columns > 4 || rows != 4) ModuleHelper.guarded("Control center grid") {
                    installGrid(loader, columns, rows)
                }
                if (gestures) {
                    ModuleHelper.findAndHookMethod(
                        "miui.systemui.controlcenter.windowview.ControlCenterWindowViewImpl", loader,
                        "handleMotionEvent", MotionEvent::class.java, Boolean::class.javaPrimitiveType,
                        StatusBarGesture(host, true)
                    )
                }
            }
        })
    }

    private fun installPluginFeatures(loader: ClassLoader) {
        if (MainModule.mPrefs.getBoolean("system_separatevolume") && MainModule.mPrefs.getBoolean("system_separatevolume_slider")) {
            ModuleHelper.guarded("notification volume") { SingleNotificationSliderHook(loader) }
        }
        if (MainModule.mPrefs.getBoolean("system_nosilentvibrate")) {
            ModuleHelper.findAndHookMethod("com.android.systemui.miui.volume.MiuiVolumeDialogImpl", loader, "vibrateH", HookerClassHelper.DO_NOTHING)
        }
        if (MainModule.mPrefs.getInt("system_volumedialogdelay_collapsed", 0) > 0 || MainModule.mPrefs.getInt("system_volumedialogdelay_expanded", 0) > 0) {
            VolumeDialogAutohideDelayHook(loader)
        }
        if (MainModule.mPrefs.getInt("system_volumeblur_collapsed", 0) > 0 || MainModule.mPrefs.getInt("system_volumeblur_expanded", 0) > 0) {
            ModuleHelper.guarded("volume blur") { BlurVolumeDialogBackgroundHook(loader) }
        }
        if (MainModule.mPrefs.getBoolean("system_volume_ios")) {
            ModuleHelper.guarded("iOS volume") { IosVolumeStyle.install(loader) }
        }
        if (MainModule.mPrefs.getBoolean("system_volumebar_blur_mtk")) {
            BlurMTKVolumeBarHook(loader)
        }
        if (MainModule.mPrefs.getBoolean("system_qs_force_systemfonts")) {
            ModuleHelper.findAndHookMethod("miui.systemui.util.SystemUIResourcesHelperImpl", loader, "getBoolean", String::class.java, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    if (param.getArg(0) == "header_big_time_use_system_font") param.returnAndSkip(true)
                }
            })
        }
        if (MainModule.mPrefs.getBoolean("system_qsnolabels")) {
            HideCCLabelsHook(loader)
        }
        if (MainModule.mPrefs.getBoolean("system_volumetimer")) {
            VolumeTimerValuesRes(loader)
        }
        if (MainModule.mPrefs.getBoolean("system_cc_tile_roundedrect")) {
            CCTileCornerHook(loader)
        }
        if (MainModule.mPrefs.getBoolean("system_cc_volume_showpct")) {
            ShowVolumePctHook(loader)
        }
        if (MainModule.mPrefs.getBoolean("system_cc_hidedate")) {
            HideCCDateView(loader)
        }
        if (MainModule.mPrefs.getBoolean("system_cc_clocktweak")) {
            initCCClockStyle(loader)
        }
        if (MainModule.mPrefs.getBoolean("system_cc_hide_shortcuticons")) {
            hideCCSettingsTilesEdit(loader)
        }
        if (MainModule.mPrefs.getStringAsInt("system_cc_bluetooth_tile_style", 1) > 1) {
            BluetoothTileStyleHook(loader)
        }
    }

    @JvmStatic
    fun VolumeDialogAutohideDelayHook(classLoader: ClassLoader) {
        val dialogClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.miui.volume.MiuiVolumeDialogImpl", classLoader
        ) ?: return
        val computeTimeout = XposedHelpers.findMethodExactIfExists(dialogClass, "computeTimeoutH") ?: return
        if (computeTimeout.returnType != Int::class.javaPrimitiveType) return
        val hovering = XposedHelpers.findFieldIfExists(dialogClass, "mHovering") ?: return
        val expanded = XposedHelpers.findFieldIfExists(dialogClass, "mExpanded") ?: return
        val showingSafety = XposedHelpers.findFieldIfExists(dialogClass, "mIsSafetyShowing")
            ?: XposedHelpers.findFieldIfExists(dialogClass, "mSafetyWarning") ?: return
        val accessibility = XposedHelpers.findFieldIfExists(dialogClass, "mAccessibilityMgr") ?: return
        val boolType = Boolean::class.javaPrimitiveType
        if (hovering.type != boolType || expanded.type != boolType || showingSafety.type != boolType) return
        if (!AccessibilityManager::class.java.isAssignableFrom(accessibility.type)) return

        ModuleHelper.hookMethod(computeTimeout, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val dialog = param.thisObject ?: return
                if (hovering.getBoolean(dialog)) return
                val warning = showingSafety.getBoolean(dialog)
                val key = if (warning || expanded.getBoolean(dialog)) "system_volumedialogdelay_expanded"
                    else "system_volumedialogdelay_collapsed"
                val timeout = MainModule.mPrefs.getInt(key, 0)
                if (timeout <= 0) return

                val manager = accessibility.get(dialog) as? AccessibilityManager ?: return
                val flags = if (warning) AccessibilityManager.FLAG_CONTENT_CONTROLS or AccessibilityManager.FLAG_CONTENT_TEXT
                    else AccessibilityManager.FLAG_CONTENT_CONTROLS
                param.returnAndSkip(manager.getRecommendedTimeoutMillis(timeout, flags))
            }
        })
    }

    @JvmStatic
    fun BlurVolumeDialogBackgroundHook(classLoader: ClassLoader) {
        val dialog = XposedHelpers.findClassIfExists("com.android.systemui.miui.volume.MiuiVolumeDialogImpl", classLoader) ?: return
        val windowField = XposedHelpers.findFieldIfExists(dialog, "mWindow") ?: return
        val expandedField = XposedHelpers.findFieldIfExists(dialog, "mExpanded") ?: return
        val showingField = XposedHelpers.findFieldIfExists(dialog, "mShowing") ?: return
        if (!Window::class.java.isAssignableFrom(windowField.type) ||
            expandedField.type != java.lang.Boolean.TYPE || showingField.type != java.lang.Boolean.TYPE) return
        val update = XposedHelpers.findMethodExactIfExists(dialog, "updateDialogWindowH", java.lang.Boolean.TYPE) ?: return
        val show = XposedHelpers.findMethodExactIfExists(dialog, "showVolumeDialogH", Integer.TYPE) ?: return
        val blur = XposedHelpers.findMethodExactIfExists(dialog, "startBlurAnim", java.lang.Float.TYPE,
            java.lang.Float.TYPE, Integer.TYPE) ?: return
        if (update.returnType != Void.TYPE || show.returnType != Void.TYPE || blur.returnType != Void.TYPE) return

        // showH can return early, or defer the real show until after reInit().
        val hook = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null) return
                val owner = param.thisObject ?: return
                if (!showingField.getBoolean(owner)) return
                val window = windowField.get(owner) as? Window ?: return
                val expanded = expandedField.getBoolean(owner)
                val showing = param.member == show
                val key = if (expanded && (showing || param.getArg(0) != true)) "system_volumeblur_expanded" else "system_volumeblur_collapsed"
                val percent = MainModule.mPrefs.getInt(key, 0).coerceIn(0, 100)
                if (percent > 0) {
                    blur.invoke(owner, 0f, percent / 100f, 0)
                    window.setDimAmount(0f)
                    if (!expanded) window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
                    XposedHelpers.setAdditionalInstanceField(window, VOLUME_BLUR_OWNED, true)
                } else if (XposedHelpers.removeAdditionalInstanceField(window, VOLUME_BLUR_OWNED) == true) {
                    // A window update already restored native dim and focus.
                    if (showing) update.invoke(owner, false)
                    if (!expanded) blur.invoke(owner, 0f, 0f, 0)
                }
            }
        }
        installHookGroup(listOf(update to hook, show to hook))
    }

    @JvmStatic
    fun BlurMTKVolumeBarHook(classLoader: ClassLoader) {
        ModuleHelper.findAndHookMethod("com.android.systemui.miui.volume.Util", classLoader, "isSupportBlurS", HookerClassHelper.returnConstant(true))
    }

    @JvmStatic
    fun SingleNotificationSliderHook(classLoader: ClassLoader) {
        val int = Integer.TYPE
        val bool = java.lang.Boolean.TYPE
        val util = XposedHelpers.findClassIfExists("com.android.systemui.miui.volume.Util", classLoader)
        if (util != null) {
            val flag = XposedHelpers.findFieldIfExists(util, "sIsNotificationSingle")
            val check = XposedHelpers.findMethodExactIfExists(util, "isNotificationSingle", Context::class.java, int)
            if (flag != null || check != null) {
                // The dialog checks the method, while layout and animation read the field directly.
                if (flag == null || flag.type != bool || !Modifier.isStatic(flag.modifiers) || Modifier.isFinal(flag.modifiers) ||
                    check == null || check.returnType != bool || !Modifier.isStatic(check.modifiers)) return
                val installed = ModuleHelper.hookMethod(check, HookerClassHelper.returnConstant(true)) ?: return
                try {
                    flag.setBoolean(null, true)
                } catch (failure: IllegalAccessException) {
                    installed.unhook()
                    throw failure
                }
                return
            }
        }

        val dialog = XposedHelpers.findClassIfExists("com.android.systemui.miui.volume.MiuiVolumeDialogImpl", classLoader) ?: return
        val add = XposedHelpers.findMethodExactIfExists(dialog, "addColumn", int, int, int, bool) ?: return
        val insert = XposedHelpers.findMethodExactIfExists(dialog, "addColumn", int, int, int, bool, bool) ?: return
        if (add.returnType != Void.TYPE || insert.returnType != Void.TYPE) return

        val res = MainModule.getResHooks()
        val on = res.addResource("ic_miui_volume_notification", R.drawable.ic_miui_volume_notification)
        val off = res.addResource("ic_miui_volume_notification_mute", R.drawable.ic_miui_volume_notification_mute)
        if (on == 0 || off == 0) return
        ModuleHelper.hookMethod(add, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (param.getArg(0) == AudioManager.STREAM_ALARM) {
                    insert.invoke(param.thisObject, AudioManager.STREAM_NOTIFICATION, on, off, true, false)
                }
            }
        }) ?: return
        res.setResReplacement("miui.systemui.plugin", "dimen", "miui_volume_content_width_expanded", R.dimen.miui_volume_content_width_expanded)
        res.setResReplacement("miui.systemui.plugin", "dimen", "miui_volume_ringer_layout_width_expanded", R.dimen.miui_volume_ringer_layout_width_expanded)
        res.setResReplacement("miui.systemui.plugin", "dimen", "miui_volume_column_width_expanded", R.dimen.miui_volume_column_width_expanded)
        res.setResReplacement("miui.systemui.plugin", "dimen", "miui_volume_column_margin_horizontal_expanded", R.dimen.miui_volume_column_margin_horizontal_expanded)
    }

    internal fun setupGridSize(context: Context, columns: Int) {
        val res = context.resources
        val width = res.getIdentifier("qs_control_center_tile_width", "dimen", "com.android.systemui")
        if (width == 0 || res.displayMetrics.density <= 0f) return
        scaledTileWidthDim = res.getDimension(width) / res.displayMetrics.density * 4 / columns
        val hooks = MainModule.getResHooks()
        for (pkg in arrayOf("com.android.systemui", "miui.systemui.plugin")) {
            hooks.setDensityReplacement(pkg, "dimen", "qs_control_center_tile_width", scaledTileWidthDim)
            hooks.setDensityReplacement(pkg, "dimen", "qs_control_tile_icon_bg_size", scaledTileWidthDim)
        }
        hooks.setDensityReplacement("miui.systemui.plugin", "dimen", "qs_cell_height", 85f)
    }

    private fun installGrid(loader: ClassLoader, cols: Int, rows: Int) {
        val pager = XposedHelpers.findClassIfExists("miui.systemui.controlcenter.qs.QSPager", loader) ?: return
        val columns = XposedHelpers.findFieldIfExists(pager, "columns") ?: return
        if (columns.type != Integer.TYPE) return
        if (cols > 4) {
            ModuleHelper.findAndHookConstructor("miui.systemui.controlcenter.qs.QSPager", loader, Context::class.java, AttributeSet::class.java, object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (!param.isSkipped && param.throwable == null) columns.setInt(param.thisObject, cols)
                }
            })
            if (!MainModule.mPrefs.getBoolean("system_qsnolabels")) {
                ModuleHelper.findAndHookMethod("miui.systemui.controlcenter.qs.tileview.StandardTileView", loader, "createLabel", Boolean::class.javaPrimitiveType, object : MethodHook() {
                    override fun after(param: AfterHookCallback) {
                        val label = XposedHelpers.getObjectField(param.thisObject, "label") as? TextView ?: return
                        label.maxLines = 1
                        label.setSingleLine(true)
                        label.ellipsize = TextUtils.TruncateAt.MARQUEE
                        label.marqueeRepeatLimit = 0
                        val labelContainer = XposedHelpers.getObjectField(param.thisObject, "labelContainer") as? View
                        labelContainer?.setPadding(4, 0, 4, 0)
                    }
                })
            }
        }
        if (rows == 4) return
        // MIUI 14 hard-codes four rows in distributeTiles. Keep its row views and page factory.
        val distribute = XposedHelpers.findMethodExactIfExists(pager, "distributeTiles") ?: return
        val create = XposedHelpers.findMethodExactIfExists(pager, "createPage") ?: return
        val padding = XposedHelpers.findMethodExactIfExists(pager, "updatePagesPadding") ?: return
        val header = XposedHelpers.findFieldIfExists(pager, "header") ?: return
        val headerRows = XposedHelpers.findMethodExactIfExists(header.type, "getRow") ?: return
        val remove = XposedHelpers.findMethodExactIfExists(create.returnType, "removeTiles") ?: return
        val set = XposedHelpers.findMethodExactIfExists(create.returnType, "setTiles", Collection::class.java, header.type) ?: return
        val rowCount = XposedHelpers.findFieldIfExists(pager, "rows") ?: return
        if (distribute.returnType != Void.TYPE || rowCount.type != Integer.TYPE || headerRows.returnType != Integer.TYPE) return

        ModuleHelper.hookMethod(distribute, object : MethodHook() {
            @Suppress("UNCHECKED_CAST")
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.throwable != null) return
                val owner = param.thisObject ?: return
                if (!XposedHelpers.getBooleanField(owner, "collapse")) return
                val records = XposedHelpers.getObjectField(owner, "records") as? ArrayList<*> ?: return
                val width = columns.getInt(owner)
                val group = header.get(owner)
                val top = if (group == null) 0 else headerRows.invoke(group) as Int
                if (width !in 1..6 || top !in 0 until minOf(rows, 4)) return
                if (records.size <= (minOf(rows, 4) - top) * width) return

                val pages = XposedHelpers.getObjectField(owner, "pages") as? ArrayList<Any> ?: return
                val adapter = XposedHelpers.getObjectField(owner, "adapter") ?: return
                val capacity = rows * width
                val count = 1 + (records.size + top * width - 1) / capacity
                val oldCount = pages.size
                if (pages.any { !create.returnType.isInstance(it) }) return
                // A three-row layout may need more pages. Prepare them before touching live tiles.
                val extra = if (count > oldCount) Array(count - oldCount) { create.invoke(owner) ?: return } else null
                for (page in pages) remove.invoke(page)
                if (extra != null) pages.addAll(extra)
                while (pages.size > count) pages.removeAt(pages.lastIndex)
                var start = 0
                for (i in 0 until count) {
                    val end = minOf(records.size, (i + 1) * capacity - top * width)
                    set.invoke(pages[i], records.subList(start, end), if (i == 0) group else null)
                    start = end
                }
                rowCount.setInt(owner, minOf(rows, top + (records.size + width - 1) / width))
                if (oldCount == count) return
                padding.invoke(owner)
                XposedHelpers.getObjectField(owner, "pageIndicator")?.let {
                    XposedHelpers.callMethod(it, "setNumPages", count)
                }
                XposedHelpers.callMethod(owner, "setAdapter", adapter)
                XposedHelpers.callMethod(adapter, "notifyDataSetChanged")
            }
        })
    }

    @JvmStatic
    fun QQSGridRes() {
        val cols = MainModule.mPrefs.getInt("system_qqsgridcolumns", 2)
        val colsResId = when (cols) {
            3 -> R.integer.quick_quick_settings_num_rows_3
            4 -> R.integer.quick_quick_settings_num_rows_4
            5 -> R.integer.quick_quick_settings_num_rows_5
            6 -> R.integer.quick_quick_settings_num_rows_6
            7 -> R.integer.quick_quick_settings_num_rows_7
            else -> R.integer.quick_quick_settings_num_rows_5
        }
        MainModule.getResHooks().setResReplacement("com.android.systemui", "integer", "quick_settings_qqs_count", colsResId)
    }

    @JvmStatic
    fun QSGridRes() {
        val cols = MainModule.mPrefs.getInt("system_qsgridcolumns", 2)
        val rows = MainModule.mPrefs.getInt("system_qsgridrows", 1)
        val colsRes = when (cols) {
            3 -> R.integer.quick_settings_num_columns_3
            4 -> R.integer.quick_settings_num_columns_4
            5 -> R.integer.quick_settings_num_columns_5
            6 -> R.integer.quick_settings_num_columns_6
            7 -> R.integer.quick_settings_num_columns_7
            else -> R.integer.quick_settings_num_columns_3
        }
        val rowsRes = when (rows) {
            2 -> R.integer.quick_settings_num_rows_2
            3 -> R.integer.quick_settings_num_rows_3
            4 -> R.integer.quick_settings_num_rows_4
            5 -> R.integer.quick_settings_num_rows_5
            else -> R.integer.quick_settings_num_rows_4
        }
        if (cols > 2) MainModule.getResHooks().setResReplacement("com.android.systemui", "integer", "quick_settings_num_columns", colsRes)
        if (rows > 1) MainModule.getResHooks().setResReplacement("com.android.systemui", "integer", "quick_settings_num_rows", rowsRes)
    }

    @JvmStatic
    fun QSGridLabelsHook(lpparam: PackageReadyParam) {
        ModuleHelper.hookAllMethods("com.android.systemui.qs.MiuiTileLayout", lpparam.classLoader, "addTile", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val viewGroup = param.thisObject as? ViewGroup ?: return
                updateLabelsVisibility(param.getArg(0), XposedHelpers.getIntField(param.thisObject, "mRows"), viewGroup.resources.configuration.orientation)
            }
        })

        ModuleHelper.hookAllMethods("com.android.systemui.qs.MiuiPagedTileLayout", lpparam.classLoader, "addTile", object : MethodHook() {
            @Suppress("UNCHECKED_CAST")
            override fun before(param: BeforeHookCallback) {
                val viewGroup = param.thisObject as? ViewGroup ?: return
                val mPages = XposedHelpers.getObjectField(param.thisObject, "mPages") as? ArrayList<Any> ?: return
                var mRows = 0
                if (mPages.size > 0) mRows = XposedHelpers.getIntField(mPages[0], "mRows")
                updateLabelsVisibility(param.getArg(0), mRows, viewGroup.resources.configuration.orientation)
            }
        })

        val rows = MainModule.mPrefs.getInt("system_qsgridrows", 1)
        if (rows == 4) {
            ModuleHelper.findAndHookMethod("com.android.systemui.qs.tileimpl.MiuiQSTileView", lpparam.classLoader, "createLabel", object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    val mLabelContainer = XposedHelpers.getObjectField(param.thisObject, "mLabelContainer") as? ViewGroup ?: return
                    mLabelContainer.setPadding(
                        mLabelContainer.paddingLeft,
                        Math.round(mLabelContainer.resources.displayMetrics.density * 2),
                        mLabelContainer.paddingRight,
                        mLabelContainer.paddingBottom
                    )
                }
            })
        }
    }

    private fun updateLabelsVisibility(mRecord: Any?, mRows: Int, orientation: Int) {
        if (mRecord == null) return
        val tileView = XposedHelpers.getObjectField(mRecord, "tileView")
        if (tileView != null) {
            var mLabelContainer: ViewGroup? = null
            try {
                mLabelContainer = XposedHelpers.getObjectField(tileView, "mLabelContainer") as? ViewGroup
            } catch (fatal: Throwable) {
                if (fatal is OutOfMemoryError || fatal is ThreadDeath || fatal is VirtualMachineError) throw fatal
}
            if (mLabelContainer != null) {
                mLabelContainer.visibility = if (
                    MainModule.mPrefs.getBoolean("system_qsnolabels") ||
                    (orientation == Configuration.ORIENTATION_PORTRAIT && mRows >= 5) ||
                    (orientation == Configuration.ORIENTATION_LANDSCAPE && mRows >= 3)
                ) View.GONE else View.VISIBLE
            }
        }
    }

    private fun HideCCLabelsHook(pluginLoader: ClassLoader) {
        MainModule.getResHooks().setDensityReplacement("miui.systemui.plugin", "dimen", "qs_cell_height", 85f)
        val QSController = XposedHelpers.findClassIfExists("miui.systemui.controlcenter.qs.tileview.StandardTileView", pluginLoader) ?: return
        ModuleHelper.hookAllMethods(QSController, "init", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (param.getArgsCount() != 1) return
                val mLabelContainer = XposedHelpers.getObjectField(param.thisObject, "labelContainer") as? View ?: return
                mLabelContainer.visibility = View.GONE
            }
        })
    }

    @JvmStatic
    fun VolumeTimerValuesRes(pluginLoader: ClassLoader) {
        ModuleHelper.findAndHookMethod("com.android.systemui.miui.volume.MiuiVolumeTimerDrawableHelper", pluginLoader, "initTimerString", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                val mTimeSegmentTitle = Array<String>(11) { "" }
                val timerOffId = mContext.resources.getIdentifier("timer_off", "string", "miui.systemui.plugin")
                val minuteId = mContext.resources.getIdentifier("timer_30_minutes", "string", "miui.systemui.plugin")
                val hourId = mContext.resources.getIdentifier("timer_1_hour", "string", "miui.systemui.plugin")
                mTimeSegmentTitle[0] = mContext.resources.getString(timerOffId)
                mTimeSegmentTitle[1] = mContext.resources.getString(minuteId, 30)
                mTimeSegmentTitle[2] = mContext.resources.getString(hourId, 1)
                mTimeSegmentTitle[3] = mContext.resources.getString(hourId, 2)
                mTimeSegmentTitle[4] = mContext.resources.getString(hourId, 3)
                mTimeSegmentTitle[5] = mContext.resources.getString(hourId, 4)
                mTimeSegmentTitle[6] = mContext.resources.getString(hourId, 5)
                mTimeSegmentTitle[7] = mContext.resources.getString(hourId, 6)
                mTimeSegmentTitle[8] = mContext.resources.getString(hourId, 8)
                mTimeSegmentTitle[9] = mContext.resources.getString(hourId, 10)
                mTimeSegmentTitle[10] = mContext.resources.getString(hourId, 12)
                XposedHelpers.setObjectField(param.thisObject, "mTimeSegmentTitle", mTimeSegmentTitle)
            }
        })
        ModuleHelper.findAndHookMethod("com.android.systemui.miui.volume.TimerItem", pluginLoader, "getTimePos", Int::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val timer = XposedHelpers.getObjectField(param.thisObject, "mTimerTime")
                val halfTimerWidth = (XposedHelpers.callMethod(timer, "getWidth") as? Int ?: 0) / 2.0f
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                val mTimerSeekbarWidth = ModuleHelper.getObjectFieldSilently(param.thisObject, "mTimerSeekbarWidth")
                val seekbarWidthResId = if (ModuleHelper.NOT_EXIST_SYMBOL.equals(mTimerSeekbarWidth)) {
                    mContext.resources.getIdentifier("miui_volume_timer_seelbar_width", "dimen", "miui.systemui.plugin")
                } else {
                    mTimerSeekbarWidth as? Int ?: 0
                }
                val mTimerSeekbarMarginLeft = mContext.resources.getIdentifier("miui_volume_timer_seekbar_margin_left", "dimen", "miui.systemui.plugin")
                val seekWidth = mContext.resources.getDimension(seekbarWidthResId)
                val marginLeft = mContext.resources.getDimensionPixelSize(mTimerSeekbarMarginLeft)
                val seg = XposedHelpers.getObjectField(param.thisObject, "mDeterminedSegment") as? Int ?: 0
                param.returnAndSkip(seekWidth / 10 * seg + marginLeft - halfTimerWidth)
            }
        })

        val segHook = object : MethodHook() {
            var prevSeg = 0
            override fun before(param: BeforeHookCallback) {
                prevSeg = XposedHelpers.getIntField(param.thisObject, "mCurrentSegment")
                if (prevSeg < 3 || (prevSeg == 3 && XposedHelpers.getIntField(param.thisObject, "mDeterminedSegment") == 3)) {
                    XposedHelpers.setIntField(param.thisObject, "mCurrentSegment", 0)
                }
            }
            override fun after(param: AfterHookCallback) {
                XposedHelpers.setIntField(param.thisObject, "mCurrentSegment", prevSeg)
            }
        }

        ModuleHelper.findAndHookMethod("com.android.systemui.miui.volume.MiuiVolumeTimerDrawableHelper", pluginLoader, "updateDrawables", segHook)
    }

    @JvmStatic
    fun CCTileCornerHook(pluginLoader: ClassLoader) {
        ModuleHelper.findAndHookMethod("miui.systemui.controlcenter.qs.tileview.ExpandableIconView", pluginLoader, "setCornerRadius", Float::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mContext = XposedHelpers.callMethod(param.thisObject, "getPluginContext") as? Context ?: return
                var radius = 18f
                if (scaledTileWidthDim > 0) {
                    radius *= scaledTileWidthDim / 65
                }
                param.args[0] = mContext.resources.displayMetrics.density * radius
            }
        })

        ModuleHelper.findAndHookMethod("miui.systemui.dagger.PluginComponentFactory", pluginLoader, "create", Context::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mContext = param.getArg(0) as? Context ?: return
                val enabledTileBackgroundResId = mContext.resources.getIdentifier("qs_background_enabled", "drawable", "miui.systemui.plugin")
                val enabledTileColorResId = mContext.resources.getIdentifier("qs_enabled_color", "color", "miui.systemui.plugin")
                val tintColor = mContext.resources.getColor(enabledTileColorResId, null)
                val modRes = ModuleHelper.getModuleRes(mContext)
                val imgHook = object : MethodHook() {
                    override fun before(param: BeforeHookCallback) {
                        val resId = param.getArg(0) as? Int ?: return
                        if (resId == enabledTileBackgroundResId && resId != 0) {
                            val enableTile = modRes.getDrawable(R.drawable.ic_qs_tile_bg_enabled, null)
                            enableTile?.setTint(tintColor)
                            param.returnAndSkip(enableTile)
                        }
                    }
                }
                ModuleHelper.findAndHookMethod("android.content.res.Resources", pluginLoader, "getDrawable", Int::class.javaPrimitiveType, imgHook)
                ModuleHelper.findAndHookMethod("android.content.res.Resources.Theme", pluginLoader, "getDrawable", Int::class.javaPrimitiveType, imgHook)
            }
        })
    }

    // Each input surface owns its gesture. Never retain a MotionEvent, window or plugin controller.
    private class StatusBarGesture(private val host: ClassLoader, private val center: Boolean) : MethodHook() {
        private var tracking = false
        private var action = 0
        private var sensitivity = 1f
        private var startX = 0f
        private var startY = 0f
        private var heightId = 0
        private var height = 0
        private var lastTapTime = 0L
        private var lastTapX = 0f
        private var brightness: BrightnessDrag? = null

        private fun finish(commit: Boolean) {
            val drag = brightness
            brightness = null
            action = 0
            tracking = false
            lastTapTime = 0L
            drag?.finish(commit)
        }

        private fun brightnessController(owner: Any): Any {
            val control = if (center) XposedHelpers.getObjectField(owner, "controlCenterController")
            else XposedHelpers.callStaticMethod(XposedHelpers.findClass("com.android.systemui.Dependency", host),
                "get", XposedHelpers.findClass("com.android.systemui.controlcenter.policy.ControlCenterControllerImpl", host))
            return XposedHelpers.callMethod(XposedHelpers.getObjectField(control, "brightnessController"), "get")
        }

        @SuppressLint("WrongConstant")
        override fun before(param: BeforeHookCallback) {
            if (center && param.getArg(1) == true) {
                if (tracking || action != 0) finish(false)
                return
            }
            val event = param.getArg(0) as? MotionEvent ?: return
            val owner = param.thisObject ?: return
            val phase = event.actionMasked
            if (phase == MotionEvent.ACTION_CANCEL) return finish(false)
            if (phase == MotionEvent.ACTION_DOWN) {
                if (tracking || action != 0) finish(false)
            } else if (!tracking && action == 0) return

            if (center) {
                val state = XposedHelpers.getObjectField(owner, "statusBarStateController")
                val mode = XposedHelpers.callMethod(state, "getState") as Int
                if (mode == 1 || mode == 2) return finish(false)
            }
            // Once one finger lifts, freeze the last two-finger value until UP or CANCEL.
            if (phase == MotionEvent.ACTION_POINTER_UP) {
                tracking = false
                lastTapTime = 0L
                return
            }
            if (phase == MotionEvent.ACTION_UP && action != 0) return finish(true)
            if (!tracking && phase != MotionEvent.ACTION_DOWN) return
            val context = if (center) (owner as View).context
                else XposedHelpers.getObjectField(owner, "mContext") as Context
            val res = context.resources
            when (phase) {
                MotionEvent.ACTION_DOWN -> {
                    if (heightId == 0) heightId = res.getIdentifier("status_bar_height", "dimen", "android")
                    if (heightId == 0) return
                    height = res.getDimensionPixelSize(heightId)
                    val blocked = if (center) event.y > height else XposedHelpers.getBooleanField(owner, "mPanelExpanded")
                    if (blocked) return finish(false)
                    startX = event.x
                    startY = event.y
                    tracking = true
                }
                MotionEvent.ACTION_UP -> {
                    tracking = false
                    val time = event.eventTime
                    if (lastTapTime != 0L && time - lastTapTime in 1L..249L && Math.abs(event.x - lastTapX) < 100f) {
                        lastTapTime = 0L
                        GlobalActions.handleAction(context, "system_statusbarcontrols_dt")
                    } else if (time - event.downTime in 601L..3999L && Math.abs(event.x - startX) < 100f) {
                        lastTapTime = 0L
                        if (MainModule.mPrefs.getBoolean("system_statusbarcontrols_longpress_vibrate")) {
                            HookUtils.performStrongVibration(context,
                                MainModule.mPrefs.getBoolean("system_statusbarcontrols_longpress_vibrate_ignoreoff"))
                        }
                        GlobalActions.handleAction(context, "system_statusbarcontrols_longpress")
                    } else {
                        lastTapTime = time
                        lastTapX = event.x
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.y - startY > height) return finish(false)
                    val metrics = res.displayMetrics
                    val delta = event.x - startX
                    val width = metrics.widthPixels.toFloat()
                    if (action == 0) {
                        if (Math.abs(delta) <= width / 10f) return
                        val key = when (event.pointerCount) {
                            1 -> "system_statusbarcontrols_single"
                            2 -> "system_statusbarcontrols_dual"
                            else -> return finish(false)
                        }
                        action = MainModule.mPrefs.getStringAsInt(key, 1)
                        val setting = when (action) {
                            2 -> "system_statusbarcontrols_sens_bright"
                            3 -> "system_statusbarcontrols_sens_vol"
                            else -> return finish(false)
                        }
                        sensitivity = when (MainModule.mPrefs.getStringAsInt(setting, 2)) {
                            1 -> 0.66f
                            3 -> 1.66f
                            else -> 1f
                        }
                        if (action == 2) brightness = BrightnessDrag(brightnessController(owner))
                    }
                    if (action == 2) {
                        brightness?.preview(delta / width * sensitivity * 0.618f)
                    } else if (action == 3) {
                        if (Math.abs(delta) < width / (sensitivity * 20 * metrics.density)) return
                        startX = event.x
                        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
                        audio.adjustVolume(if (delta > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                            1 shl 12 or AudioManager.FLAG_SHOW_UI or AudioManager.FLAG_ALLOW_RINGER_MODES or AudioManager.FLAG_VIBRATE)
                    }
                }
            }
        }
    }

    /** MIUI 14 previews on the controller's display. Its own slider clears an unchanged preview with NaN. */
    internal class BrightnessDrag(controller: Any) {
        private val manager = XposedHelpers.getObjectField(controller, "mDisplayManager")
        private val display = XposedHelpers.getIntField(controller, "mDisplayId")
        private val minimum = XposedHelpers.getFloatField(controller, "mMinimumBacklight")
        private val maximum = XposedHelpers.getFloatField(controller, "mMaximumBacklight")
        private val temporary = XposedHelpers.findMethodExact(manager.javaClass, "setTemporaryBrightness", Integer.TYPE, java.lang.Float.TYPE)
        private val persist = XposedHelpers.findMethodExact(manager.javaClass, "setBrightness", Integer.TYPE, java.lang.Float.TYPE)
        private val start = XposedHelpers.findMethodExact(manager.javaClass, "getBrightness", Integer.TYPE)
            .invoke(manager, display) as Float
        private var current = Float.NaN

        fun preview(delta: Float) {
            if (start !in minimum..maximum || !delta.isFinite()) return
            val next = (start + (maximum - minimum) * delta).coerceIn(minimum, maximum)
            if (next == current || current.isNaN() && next == start) return
            temporary.invoke(manager, display, next)
            current = next
        }

        fun finish(commit: Boolean) {
            if (current.isNaN()) return
            if (commit && current != start) {
                val saved = ModuleHelper.guarded("statusbar.commitBrightness", false) {
                    persist.invoke(manager, display, current)
                    true
                }
                if (saved) return
            }
            temporary.invoke(manager, display, Float.NaN)
        }
    }

    /** The window owns its label. A late stop from an old mirror cannot remove a newer one. */
    private class Percentage {
        private var label: WeakReference<TextView>? = null
        private var last = -1
        val visible: Boolean get() = label?.get()?.parent != null

        fun owns(owner: Any): Boolean {
            val text = label?.get() ?: return false
            return text.parent != null && text.tag === owner
        }

        fun hide() {
            label?.get()?.visibility = View.GONE
        }

        fun attach(container: ViewGroup, owner: Any) {
            val previous = label?.get()
            if (previous?.parent === container && previous.tag === owner) return
            if (previous != null) (previous.parent as? ViewGroup)?.removeView(previous)
            val context = container.context
            val density = context.resources.displayMetrics.density
            val text = TextView(context)
            text.tag = owner
            text.visibility = View.GONE
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f)
            text.gravity = Gravity.CENTER
            val lp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = Math.round(MainModule.mPrefs.getInt("system_showpct_top", 26) * density)
            lp.gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
            text.setPadding(Math.round(20 * density), Math.round(10 * density), Math.round(18 * density), Math.round(12 * density))
            ModuleHelper.guarded {
                val res = ModuleHelper.getModuleRes(context)
                text.setTextColor(res.getColor(R.color.color_on_surface_variant, context.theme))
                text.background = ResourcesCompat.getDrawable(res, R.drawable.input_background, context.theme)
            }
            container.addView(text, lp)
            last = -1
            label = WeakReference(text)
        }

        fun remove(owner: Any?) {
            val text = label?.get() ?: return
            if (text.tag !== owner) return
            label = null
            (text.parent as? ViewGroup)?.removeView(text)
        }

        @SuppressLint("SetTextI18n")
        fun update(value: Int, max: Int) {
            val text = label?.get() ?: return
            if (max <= 0) return hide()
            val percent = (value.coerceIn(0, max).toLong() * 100 / max).toInt()
            if (percent != last) {
                last = percent
                text.text = "$percent%"
            }
            if (text.visibility != View.VISIBLE) text.visibility = View.VISIBLE
        }
    }

    @JvmStatic
    fun BrightnessPctHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val percentage = Percentage()
        ModuleHelper.guarded("brightness mirror percentage") { installMirrorPercentage(loader, percentage) }
        ModuleHelper.guarded("control center brightness percentage") { installPanelPercentage(loader, percentage) }
    }

    private fun installMirrorPercentage(loader: ClassLoader, percentage: Percentage) {
        val mirror = XposedHelpers.findClass("com.android.systemui.statusbar.policy.BrightnessMirrorController", loader)
        val window = findField(mirror, "mStatusBarWindow")
        val show = mirror.getDeclaredMethod("showMirror")
        val hide = mirror.getDeclaredMethod("hideMirror")
        val lifecycle = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val owner = param.thisObject ?: return
                if (param.member == hide) return percentage.remove(owner)
                percentage.attach(window.get(owner) as? ViewGroup ?: return, owner)
            }
        }
        val hooks = mutableListOf<Pair<Method, MethodHook>>()
        for (name in listOf("BrightnessSliderController", "MiuiBrightnessSlider")) {
            val slider = "com.android.systemui.settings.brightness.$name"
            val listener = XposedHelpers.findClassIfExists("$slider\$2", loader) ?: continue
            val outer = XposedHelpers.findFieldIfExists(listener, "this\$0") ?: continue
            if (outer.type.name != slider) continue
            val controller = XposedHelpers.findFieldIfExists(outer.type, "mMirrorController") ?: continue
            if (controller.type != mirror) continue
            val start = XposedHelpers.findMethodExactIfExists(listener, "onStartTrackingTouch", SeekBar::class.java) ?: continue
            val change = XposedHelpers.findMethodExactIfExists(listener, "onProgressChanged",
                SeekBar::class.java, Integer.TYPE, java.lang.Boolean.TYPE) ?: continue
            // Both sliders notify their listeners before showing the mirror. Read the bar after that call.
            val update = object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null || param.isSkipped || !percentage.visible) return
                    val owner = controller.get(outer.get(param.thisObject)) ?: return
                    if (!percentage.owns(owner)) return
                    val bar = param.getArg(0) as? SeekBar ?: return
                    percentage.update(bar.progress, bar.max)
                }
            }
            hooks += start to update
            hooks += change to update
        }
        if (hooks.isEmpty()) return
        hooks += hide to lifecycle
        hooks += show to lifecycle
        installHookGroup(hooks)
    }

    private fun installPanelPercentage(loader: ClassLoader, percentage: Percentage) {
        val policy = "com.android.systemui.controlcenter.policy."
        val controller = XposedHelpers.findClass(policy + "MiuiBrightnessController", loader)
        val gamma = findField(XposedHelpers.findClass(policy + "BrightnessUtils", loader), "GAMMA_SPACE_MAX")
        val control = findField(controller, "mControl")
        val start = findMethodExact(controller, "onStart", Integer.TYPE)
        val stop = findMethodExact(controller, "onStop", Integer.TYPE)
        val bool = java.lang.Boolean.TYPE
        val change = findMethodExact(controller, "onChanged", control.type, bool, bool, Integer.TYPE, bool)
        val hook = object : MethodHook() {
            private var maximum = 0

            override fun after(param: AfterHookCallback) {
                val owner = param.thisObject ?: return
                if (param.member == stop) return percentage.remove(owner)
                if (param.throwable != null || param.isSkipped) return
                if (param.member == change) {
                    if (percentage.owns(owner)) percentage.update(param.getArg(3) as Int, maximum)
                    return
                }
                val slider = control.get(owner) ?: return
                val field = XposedHelpers.findFieldIfExists(slider.javaClass, "controlCenterWindowViewController") ?: return
                val reference = field.get(slider) ?: return
                val get = XposedHelpers.findMethodExactIfExists(reference.javaClass, "get")
                val panel = if (get == null) reference else get.invoke(reference) ?: return
                val container = XposedHelpers.callMethod(panel, "getView") as? ViewGroup ?: return
                // Reading the static value during package binding initializes SystemUI too early.
                if (maximum <= 0) maximum = gamma.getInt(null)
                if (maximum <= 0) return
                percentage.attach(container, owner)
                percentage.update(param.getArg(0) as Int, maximum)
            }
        }
        installHookGroup(listOf(stop to hook, change to hook, start to hook))
    }

    @JvmStatic
    fun ShowVolumePctHook(pluginLoader: ClassLoader) {
        val name = "com.android.systemui.miui.volume.MiuiVolumeDialogImpl"
        ModuleHelper.guarded("volume percentage") {
            val dialog = XposedHelpers.findClass(name, pluginLoader)
            val listener = XposedHelpers.findClass("$name\$VolumeSeekBarChangeListener", pluginLoader)
            VolumePercentage(dialog, listener).install()
        }
    }

    private class VolumePercentage(private val dialog: Class<*>, private val listener: Class<*>) : MethodHook() {
        private val percentage = Percentage()
        private val panel = findField(dialog, "mDialogView")
        private val showing = findField(dialog, "mShowing")
        private val active = findField(dialog, "mActiveStream")
        private val columns = findField(dialog, "mColumns")
        private val owner = findField(listener, "this\$0")
        private val column = findField(listener, "mColumn")
        private val stream = findField(column.type, "stream")
        private val slider = findField(column.type, "slider")
        private val tracking = findField(column.type, "tracking")
        private val animation = findField(column.type, "anim")
        private val target = findField(column.type, "animTargetProgress")
        private val state = findField(column.type, "ss")
        private val level = findField(state.type, "level")
        private val minimum = findField(state.type, "levelMin")
        private val maximum = findField(state.type, "levelMax")
        private var dragged: WeakReference<Any>? = null

        fun install() {
            check(owner.type == dialog)
            val show = findMethodExact(dialog, "showVolumeDialogH", Integer.TYPE)
            val dismiss = findMethodExact(dialog, "dismissH", Integer.TYPE)
            val destroy = dialog.getDeclaredMethod("destroy")
            val changed = findMethodExact(dialog, "onStateChangedH", findField(dialog, "mState").type)
            val progress = findMethodExact(listener, "onProgressChanged", SeekBar::class.java, Integer.TYPE, java.lang.Boolean.TYPE)
            val window = object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    val host = param.thisObject ?: return
                    if (param.member == destroy) return remove(host)
                    if (param.throwable != null || param.isSkipped) return
                    if (!showing.getBoolean(host)) return remove(host)
                    // The plugin may decline a dismissal during its opening animation.
                    if (param.member == dismiss) return
                    if (param.member == show) {
                        val view = panel.get(host) as? View ?: return
                        val parent = view.parent as? ViewGroup ?: return
                        if (!percentage.owns(host)) dragged = null
                        percentage.attach(parent, host)
                    }
                    if (percentage.owns(host) && !dragging()) refresh(host)
                }
            }
            installHookGroup(listOf(destroy to window, dismiss to window, changed to window, progress to this, show to window))
        }

        private fun remove(host: Any) {
            if (!percentage.owns(host)) return
            dragged = null
            percentage.remove(host)
        }

        private fun dragging() = dragged?.get()?.let { tracking.getBoolean(it) } == true

        // A show or an active stream change need not move the SeekBar.
        private fun refresh(host: Any) {
            val id = active.getInt(host)
            if (id == AudioManager.STREAM_ACCESSIBILITY) return percentage.hide()
            val rows = columns.get(host) as? List<*> ?: return percentage.hide()
            val row = rows.firstOrNull { it != null && stream.getInt(it) == id } ?: return percentage.hide()
            val ss = state.get(row) ?: return percentage.hide()
            val max = maximum.getInt(ss)
            percentage.update(level.getInt(ss).coerceAtLeast(minimum.getInt(ss)), max)
        }

        override fun after(param: AfterHookCallback) {
            if (param.throwable != null || param.isSkipped) return
            val source = param.thisObject ?: return
            val host = owner.get(source) ?: return
            if (!percentage.owns(host)) return
            val row = column.get(source) ?: return
            val bar = param.getArg(0) as? SeekBar ?: return
            if (slider.get(row) !== bar) return
            val id = stream.getInt(row)
            if (id == AudioManager.STREAM_ACCESSIBILITY) return
            val progress = if (param.getArg(2) == true) {
                if (dragged?.get() !== row && tracking.getBoolean(row)) dragged = WeakReference(row)
                param.getArg(1) as Int
            } else {
                if (dragging() || id != active.getInt(host) || (animation.get(row) as? ObjectAnimator)?.isRunning != true) return
                target.getInt(row)
            }
            val ss = state.get(row) ?: return percentage.hide()
            val max = bar.max
            val levels = max / 1000
            if (levels <= 0 || maximum.getInt(ss) <= 0) return percentage.hide()
            val value = progress.coerceIn(minimum.getInt(ss).coerceIn(0, levels) * 1000, max)
            val implied = when (value) {
                0 -> 0
                max -> levels
                else -> (value.toFloat() / max * (levels - 1)).toInt() + 1
            }
            percentage.update(implied, levels)
        }
    }

    @JvmStatic
    fun HideCCDateView(pluginLoader: ClassLoader) {
        val hideDateView = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val dateView = XposedHelpers.getObjectField(param.thisObject, "dateView") as? TextView ?: return
                XposedHelpers.setObjectField(dateView, "mVisibility", 8)
                dateView.visibility = View.GONE
            }
        }
        val fixClockView = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val clockView = XposedHelpers.getObjectField(param.thisObject, "clockView") as? TextView ?: return
                val ConstraintSetClass = pluginLoader.loadClass("androidx.constraintlayout.widget.ConstraintSet")
                val constraintSet = XposedHelpers.newInstance(ConstraintSetClass)
                val headerView = XposedHelpers.getObjectField(param.thisObject, "view")
                XposedHelpers.callMethod(constraintSet, "clone", headerView)
                val clockId = clockView.id
                XposedHelpers.callMethod(constraintSet, "clear", clockId, 7)
                XposedHelpers.callMethod(constraintSet, "applyTo", headerView)
            }
        }
        ModuleHelper.findAndHookMethod("miui.systemui.controlcenter.windowview.MainPanelHeaderController", pluginLoader, "updateVisibility", hideDateView)
        ModuleHelper.findAndHookMethod("miui.systemui.controlcenter.windowview.MainPanelHeaderController", pluginLoader, "updateConstraint", fixClockView)
    }

    @JvmStatic
    fun hideCCSettingsTilesEdit(pluginLoader: ClassLoader) {
        val hideIcons = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val headerView = XposedHelpers.callMethod(param.thisObject, "getView") as? ViewGroup ?: return
                var iconId = headerView.resources.getIdentifier("settings_shortcut", "id", "miui.systemui.plugin")
                var iconView = headerView.findViewById<ImageView>(iconId)
                iconView?.visibility = View.GONE
                iconId = headerView.resources.getIdentifier("tiles_edit", "id", "miui.systemui.plugin")
                iconView = headerView.findViewById(iconId)
                iconView?.visibility = View.GONE
            }
        }
        ModuleHelper.findAndHookMethod("miui.systemui.controlcenter.windowview.MainPanelHeaderController", pluginLoader, "updateVisibility", hideIcons)

        if (MainModule.mPrefs.getBoolean("system_cc_custom_clock_action")) {
            ModuleHelper.findAndHookMethod("miui.systemui.controlcenter.windowview.MainPanelHeaderController", pluginLoader, "addClockViews", object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    val clockView = XposedHelpers.getObjectField(param.thisObject, "clockView") as? TextView ?: return
                    clockView.setOnClickListener {
                        ModuleHelper.guarded {
                            val activityStarter = XposedHelpers.getObjectField(param.thisObject, "activityStarter")
                            val addFlags = Intent("android.settings.SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            XposedHelpers.callMethod(activityStarter, "postStartActivityDismissingKeyguard", addFlags, 350)
                        }
                    }
                    clockView.setOnLongClickListener {
                        ModuleHelper.guarded(false) {
                            val lazyQsCustomizer = XposedHelpers.getObjectField(param.thisObject, "qsCustomizer")
                            val qsCustomizer = XposedHelpers.callMethod(lazyQsCustomizer, "get")
                            XposedHelpers.callMethod(qsCustomizer, "show")
                            val hapticFeedback = XposedHelpers.getObjectField(param.thisObject, "hapticFeedback")
                            XposedHelpers.callMethod(hapticFeedback, "postLongClick")
                            true
                        }
                    }
                }
            })
        }
    }

    @JvmStatic
    fun initCCClockStyle(pluginLoader: ClassLoader) {
        val defaultClockSize = 9
        val ccClockFontSize = MainModule.mPrefs.getInt("system_cc_clock_fontsize", defaultClockSize)
        if (ccClockFontSize > defaultClockSize) {
            ModuleHelper.findAndHookMethod("miui.systemui.controlcenter.windowview.MainPanelHeaderController", pluginLoader, "updateClocksAppearance", object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    val clock = XposedHelpers.getObjectField(param.thisObject, "clockView") as? TextView ?: return
                    clock.setTextSize(TypedValue.COMPLEX_UNIT_DIP, ccClockFontSize.toFloat())
                    clock.setLineSpacing(0f, 1f)
                }
            })
        }
        val defaultVerticalOffset = 10
        val verticalOffset = MainModule.mPrefs.getInt("system_cc_clock_verticaloffset", defaultVerticalOffset)
        if (verticalOffset != defaultVerticalOffset) {
            val topMargin = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                (verticalOffset - defaultVerticalOffset).toFloat(),
                Resources.getSystem().displayMetrics
            ).toInt()
            val verticalOffsetHook = object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    val clock = XposedHelpers.getObjectField(param.thisObject, "clockView") as? TextView ?: return
                    val ConstraintSetClass = pluginLoader.loadClass("androidx.constraintlayout.widget.ConstraintSet")
                    val constraintSet = XposedHelpers.newInstance(ConstraintSetClass)
                    val headerView = XposedHelpers.getObjectField(param.thisObject, "view")
                    XposedHelpers.callMethod(constraintSet, "clone", headerView)
                    val clockId = clock.id
                    XposedHelpers.callMethod(constraintSet, "setMargin", clockId, 4, -topMargin)
                    XposedHelpers.callMethod(constraintSet, "applyTo", headerView)
                }
            }
            ModuleHelper.findAndHookMethod("miui.systemui.controlcenter.windowview.MainPanelHeaderController", pluginLoader, "updateConstraint", verticalOffsetHook)
        }
    }

    @JvmStatic
    fun HideSafeVolumeDlgHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.volume.VolumeDialogControllerImpl", lpparam.classLoader, "onShowSafetyWarningW", Int::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mAudio = XposedHelpers.getObjectField(param.thisObject, "mAudio")
                XposedHelpers.callMethod(mAudio, "disableSafeMediaVolume")
                param.returnAndSkip(null)
            }
        })
    }

    @JvmStatic
    fun SwitchCCAndNotificationHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView", lpparam.classLoader, "handleEvent", MotionEvent::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val useCC = XposedHelpers.callMethod(XposedHelpers.getObjectField(param.thisObject, "mPanelController"), "isExpandable") as? Boolean ?: false
                if (useCC) {
                    val bar = param.thisObject as? FrameLayout ?: return
                    val mControlPanelWindowManager = XposedHelpers.getObjectField(param.thisObject, "mControlPanelWindowManager")
                    val dispatchToControlPanel = XposedHelpers.callMethod(mControlPanelWindowManager, "dispatchToControlPanel", param.getArg(0), bar.width) as? Boolean ?: false
                    XposedHelpers.callMethod(mControlPanelWindowManager, "setTransToControlPanel", dispatchToControlPanel)
                    param.returnAndSkip(dispatchToControlPanel)
                    return
                }
                param.returnAndSkip(false)
            }
        })
        ModuleHelper.findAndHookMethod("com.android.systemui.controlcenter.phone.ControlPanelWindowManager", lpparam.classLoader, "dispatchToControlPanel", MotionEvent::class.java, Float::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val added = XposedHelpers.getBooleanField(param.thisObject, "added")
                if (added) {
                    val useCC = XposedHelpers.getBooleanField(XposedHelpers.getObjectField(param.thisObject, "mControlCenterController"), "useControlCenter")
                    if (useCC) {
                        val motionEvent = param.getArg(0) as? MotionEvent ?: return
                        if (motionEvent.actionMasked == 0) {
                            XposedHelpers.setObjectField(param.thisObject, "mDownX", motionEvent.rawX)
                        }
                        val controlCenterWindowView = XposedHelpers.getObjectField(param.thisObject, "mControlPanel")
                        if (controlCenterWindowView == null) {
                            param.returnAndSkip(false)
                        } else {
                            val mDownX = XposedHelpers.getFloatField(param.thisObject, "mDownX")
                            val width = param.getArg(1) as? Float ?: 0f
                            if (mDownX < width / 2.0f) {
                                param.returnAndSkip(XposedHelpers.callMethod(controlCenterWindowView, "handleMotionEvent", motionEvent, true))
                            } else {
                                param.returnAndSkip(false)
                            }
                        }
                        return
                    }
                }
                param.returnAndSkip(false)
            }
        })
    }

    @JvmStatic
    fun ShowCCStepCountHook(lpparam: PackageReadyParam) {
        val updateStyleHook = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val headView = param.thisObject as? View ?: return
                val (carrierId, tag) = if (headView.javaClass.simpleName.contains("ControlCenterStatusBar")) {
                    "carrierText" to "StepInControlCenter"
                } else {
                    "mCarrierText" to "StepInNotification"
                }
                val mCarrierText = XposedHelpers.getObjectField(param.thisObject, carrierId) as? TextView ?: return
                val mSystemIconContainer = mCarrierText.parent as? LinearLayout ?: return
                var stepView = mSystemIconContainer.findViewWithTag(tag) as? TextView
                if (stepView == null) {
                    StepCounterController.removeStepViewByTag(tag)
                    stepView = TextView(headView.context)
                    val res = headView.resources
                    val styleId = res.getIdentifier("TextAppearance.StatusBar.Clock", "style", "com.android.systemui")
                    stepView.setTextAppearance(styleId)
                    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT)
                    val horizMargin = TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        3f,
                        res.displayMetrics
                    )
                    lp.rightMargin = horizMargin.toInt()
                    lp.gravity = Gravity.CENTER_VERTICAL
                    mSystemIconContainer.addView(stepView, mSystemIconContainer.indexOfChild(mCarrierText), lp)
                    stepView.gravity = Gravity.CENTER_VERTICAL
                    stepView.tag = tag
                    StepCounterController.addStepView(stepView)
                }
                stepView.setTextColor(mCarrierText.textColors)
            }
        }
        if (MainModule.mPrefs.getBoolean("system_drawer_show_stepcount")) {
            ModuleHelper.findAndHookMethod("com.android.systemui.qs.MiuiNotificationHeaderView", lpparam.classLoader, "themeChanged", updateStyleHook)
        }
        if (MainModule.mPrefs.getBoolean("system_cc_show_stepcount")) {
            ModuleHelper.findAndHookMethod("com.android.systemui.controlcenter.phone.widget.ControlCenterStatusBar", lpparam.classLoader, "updateHeaderColor", updateStyleHook)
        }
    }

    @JvmStatic
    fun BluetoothTileStyleHook(pluginLoader: ClassLoader) {
        val tileResIds = IntArray(1)
        ModuleHelper.findAndHookMethod("miui.systemui.dagger.PluginComponentFactory", pluginLoader, "create", Context::class.java, Context::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val pluginContext = param.getArg(1) as? Context ?: return
                tileResIds[0] = pluginContext.resources.getIdentifier("big_tile", "layout", "miui.systemui.plugin")
            }
        })
        ModuleHelper.hookAllMethods("miui.systemui.controlcenter.dagger.ControlCenterViewModule", pluginLoader, "createBigTileGroup", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mView = param.result as? ViewGroup ?: return
                val li = XposedHelpers.callMethod(param.getArg(0), "injectable", param.getArg(1)) as? LayoutInflater ?: return
                val btTileView = li.inflate(tileResIds[0], null)
                mView.addView(btTileView, 2)
                btTileView.tag = "big_tile_bt"
            }
        })
        val styleId = MainModule.mPrefs.getStringAsInt("system_cc_bluetooth_tile_style", 1)
        val updateStyleHook = object : MethodHook() {
            private var inited = false

            override fun after(param: AfterHookCallback) {
                val mView = XposedHelpers.callMethod(param.thisObject, "getView") as? ViewGroup ?: return
                val bigTileB = XposedHelpers.getObjectField(param.thisObject, "bigTileB") as? View ?: return
                if (!inited) {
                    inited = true
                    val factory = XposedHelpers.getObjectField(param.thisObject, "tileViewFactory")
                    val btTileView = mView.findViewWithTag("big_tile_bt") as? View ?: return
                    val btTileId = ResourceHooks.getFakeResId("bt_big_tile")
                    btTileView.id = btTileId
                    val btController = XposedHelpers.callMethod(factory, "create", btTileView, "bt")
                    XposedHelpers.setAdditionalInstanceField(param.thisObject, "btTileView", btTileView)
                    XposedHelpers.setAdditionalInstanceField(param.thisObject, "btController", btController)

                    val ConstraintSetClass = pluginLoader.loadClass("androidx.constraintlayout.widget.ConstraintSet")
                    val constraintSet = XposedHelpers.newInstance(ConstraintSetClass)
                    XposedHelpers.callMethod(constraintSet, "clone", mView)
                    val bigTileA = XposedHelpers.getObjectField(param.thisObject, "bigTileA") as? View ?: return
                    if (styleId == 2) {
                        XposedHelpers.callMethod(constraintSet, "connect", bigTileB.id, 7, btTileId, 6)
                        XposedHelpers.callMethod(constraintSet, "connect", btTileId, 6, bigTileB.id, 7)
                        XposedHelpers.callMethod(constraintSet, "connect", btTileId, 7, bigTileA.id, 7)
                        XposedHelpers.callMethod(constraintSet, "connect", btTileId, 3, bigTileB.id, 3)
                        XposedHelpers.callMethod(constraintSet, "connect", btTileId, 4, 0, 4)
                        XposedHelpers.callMethod(constraintSet, "setMargin", btTileId, 6, HookUtils.dp2px(10f).toInt())
                        val labelResId = mView.resources.getIdentifier("label_container", "id", "miui.systemui.plugin")
                        bigTileB.findViewById<View>(labelResId)?.visibility = View.GONE
                        btTileView.findViewById<View>(labelResId)?.visibility = View.GONE
                        val iconResId = mView.resources.getIdentifier("status_icon", "id", "miui.systemui.plugin")
                        val layoutParams1 = bigTileB.findViewById<View>(iconResId)?.layoutParams as? LinearLayout.LayoutParams
                        layoutParams1?.leftMargin = HookUtils.dp2px(3f).toInt()
                        val layoutParams2 = btTileView.findViewById<View>(iconResId)?.layoutParams as? LinearLayout.LayoutParams
                        layoutParams2?.leftMargin = HookUtils.dp2px(3f).toInt()
                    } else {
                        XposedHelpers.callMethod(constraintSet, "connect", bigTileB.id, 4, btTileId, 3)
                        XposedHelpers.callMethod(constraintSet, "connect", btTileId, 6, bigTileA.id, 6)
                        XposedHelpers.callMethod(constraintSet, "connect", btTileId, 7, bigTileA.id, 7)
                        XposedHelpers.callMethod(constraintSet, "connect", btTileId, 3, bigTileB.id, 4)
                        XposedHelpers.callMethod(constraintSet, "connect", btTileId, 4, 0, 4)
                    }
                    XposedHelpers.callMethod(constraintSet, "constrainWidth", btTileId, 0)
                    XposedHelpers.callMethod(constraintSet, "constrainHeight", btTileId, 0)
                    XposedHelpers.callMethod(constraintSet, "applyTo", mView)
                }
                if (styleId == 3) {
                    val layoutParams = bigTileB.layoutParams as? ViewGroup.MarginLayoutParams
                    val verticalMargin = HookUtils.dp2px(4f).toInt()
                    layoutParams?.topMargin = verticalMargin
                    layoutParams?.bottomMargin = verticalMargin
                }
            }
        }
        ModuleHelper.findAndHookMethod("miui.systemui.controlcenter.qs.tileview.BigTileGroupController", pluginLoader, "updateResources", updateStyleHook)
        ModuleHelper.findAndHookMethod("miui.systemui.controlcenter.qs.tileview.BigTileGroupController", pluginLoader, "setListening", Boolean::class.javaPrimitiveType, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val btController = XposedHelpers.getAdditionalInstanceField(param.thisObject, "btController")
                if (btController != null) {
                    XposedHelpers.callMethod(btController, "setListening", param.getArg(0))
                }
            }
        })
        ModuleHelper.findAndHookMethod("miui.systemui.controlcenter.qs.tileview.BigTileGroupController", pluginLoader, "getRowViews", Int::class.javaPrimitiveType, object : MethodHook() {
            @Suppress("UNCHECKED_CAST")
            override fun after(param: AfterHookCallback) {
                val row = param.getArg(0) as? Int ?: return
                val btTileView = XposedHelpers.getAdditionalInstanceField(param.thisObject, "btTileView")
                if (row == 1 && btTileView != null) {
                    (param.result as? ArrayList<Any>)?.add(btTileView)
                }
            }
        })
        ModuleHelper.findAndHookMethod("miui.systemui.controlcenter.qs.tileview.BigTileGroupController", pluginLoader, "getChildControllers", object : MethodHook() {
            @Suppress("UNCHECKED_CAST")
            override fun after(param: AfterHookCallback) {
                val btController = XposedHelpers.getAdditionalInstanceField(param.thisObject, "btController")
                if (btController != null) {
                    (param.result as? ArrayList<Any>)?.add(btController)
                }
            }
        })
    }
}
