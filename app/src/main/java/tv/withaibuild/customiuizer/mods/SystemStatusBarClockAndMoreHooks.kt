package tv.withaibuild.customiuizer.mods

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.PowerManager
import android.service.notification.StatusBarNotification
import android.text.format.DateFormat
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicLong
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers

object SystemStatusBarClockAndMoreHooks {

    internal fun replaceClockHourToken(format: String, hourToken: String): String {
        var start = format.indexOf('h')
        while (start >= 0) {
            var end = start + 1
            while (end < format.length && format[end] == 'h') {
                end++
            }
            if (end < format.length && format[end] == ':') {
                return StringBuilder(format.length - (end - start) + hourToken.length)
                    .append(format, 0, start)
                    .append(hourToken)
                    .append(format, end, format.length)
                    .toString()
            }
            start = format.indexOf('h', end)
        }
        return format
    }

    internal class StatusBarClockFormatCache {
        private val unresolvedResId = Int.MIN_VALUE
        private var resIdNoAmpm = unresolvedResId
        private var resIdWithAmpm = unresolvedResId
        private var cachedRawFormat: String? = null
        private var cachedShowSeconds = false
        private var cachedIs24 = false
        private var cachedHourIn2d = false
        private var cachedResolvedFormat: String? = null

        fun resolveResourceId(resources: Resources, showAmpm: Boolean): Int {
            if (showAmpm) {
                if (resIdWithAmpm == unresolvedResId) {
                    resIdWithAmpm = resources.getIdentifier("fmt_time_12hour_minute_pm", "string", "com.android.systemui")
                }
                return resIdWithAmpm
            } else {
                if (resIdNoAmpm == unresolvedResId) {
                    resIdNoAmpm = resources.getIdentifier("fmt_time_12hour_minute", "string", "com.android.systemui")
                }
                return resIdNoAmpm
            }
        }

        fun resolveFormat(
            rawFormat: String,
            showSeconds: Boolean,
            is24: Boolean,
            hourIn2d: Boolean
        ): String {
            val cached = cachedResolvedFormat
            if (cached != null &&
                rawFormat == cachedRawFormat &&
                showSeconds == cachedShowSeconds &&
                is24 == cachedIs24 &&
                hourIn2d == cachedHourIn2d
            ) {
                return cached
            }
            var fmtString = rawFormat
            if (showSeconds) {
                fmtString = fmtString.replaceFirst(":mm", ":mm:ss")
            }
            var hourStr = "h"
            if (is24) {
                hourStr = "H"
            }
            if (hourIn2d) {
                hourStr += hourStr
            }
            val resolved = replaceClockHourToken(fmtString, hourStr)
            cachedRawFormat = rawFormat
            cachedShowSeconds = showSeconds
            cachedIs24 = is24
            cachedHourIn2d = hourIn2d
            cachedResolvedFormat = resolved
            return resolved
        }
    }

    @JvmStatic
    fun StatusBarClockTweakHook(lpparam: PackageReadyParam) {
        val statusbarClockTweak = MainModule.mPrefs.getBoolean("system_statusbar_clocktweak")
        val ccClockTweak = MainModule.mPrefs.getBoolean("system_cc_clocktweak")
        val scheduleHook = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val clockController = param.thisObject ?: return
                val mContext = XposedHelpers.getObjectField(clockController, "mContext") as? Context ?: return
                val state = secondTickerState(clockController)
                state.setScreen(isScreenOn(mContext))

                val controllerRef = WeakReference(clockController)
                val screenAndTimeReceiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        ModuleHelper.guarded("SystemStatusBarClockAndMoreHooks.clockScreenAndTimeReceiver") {
                            val controller = controllerRef.get() ?: return@guarded
                            val controllerContext = XposedHelpers.getObjectField(controller, "mContext") as? Context ?: return@guarded
                            val state = secondTickerState(controller)
                            val action = decideClockLifecycleAction(intent.action, isScreenOn(controllerContext))
                            when (action) {
                                ClockLifecycleAction.START_OR_RESTART -> {
                                    state.setScreen(true)
                                    applyClockLifecycleAction(controller, controllerContext, action)
                                }
                                ClockLifecycleAction.STOP -> {
                                    state.setScreen(false)
                                    applyClockLifecycleAction(controller, controllerContext, action)
                                }
                                ClockLifecycleAction.IGNORE -> {}
                            }
                        }
                    }
                }

                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_TIME_CHANGED)
                    addAction(Intent.ACTION_TIMEZONE_CHANGED)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                }
                val registered = ModuleHelper.registerOwnedReceiver(
                    mContext,
                    clockController,
                    "systemui.clockScreenAndTimeReceiver",
                    screenAndTimeReceiver,
                    filter,
                    Context.RECEIVER_NOT_EXPORTED
                )
                if (!registered) {
                    secondTickerState(clockController).stop()
                    stopSecondTimer(clockController)
                    XposedHelpers.log("SystemStatusBarClockAndMoreHooks", "Screen/time receiver registration failed; clock ticker stopped.")
                } else if (isScreenOn(mContext)) {
                    startOrRestartSecondTicker(clockController)
                }
            }
        }
        if (ccClockTweak || statusbarClockTweak) {
            ModuleHelper.hookAllConstructors("com.android.systemui.statusbar.policy.MiuiStatusBarClockController", lpparam.classLoader, scheduleHook)
            ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.policy.MiuiStatusBarClockController", lpparam.classLoader, "fireTimeChange", object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val clockController = param.thisObject
                    val mClockListeners = XposedHelpers.getObjectField(clockController, "mClockListeners") as? List<*> ?: return
                    for (clock in mClockListeners) {
                        if (clock == null) continue
                        val showSeconds = XposedHelpers.getAdditionalInstanceField(clock, "showSeconds")
                        if (showSeconds == null) {
                            XposedHelpers.callMethod(clock, "onTimeChange")
                        }
                    }
                    param.returnAndSkip(null)
                }
            })
        }
        val ccDateFormat = MainModule.mPrefs.getString("system_cc_dateformat", "")
        val ccDateCustom = ccDateFormat.isNotEmpty()
        val hideDateView = MainModule.mPrefs.getBoolean("system_cc_hidedate")
        ModuleHelper.hookAllConstructors("com.android.systemui.statusbar.views.MiuiClock", lpparam.classLoader, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val clock = param.thisObject as? TextView ?: return
                if (param.getArgsCount() != 3) return
                val clockId = clock.resources.getIdentifier("clock", "id", "com.android.systemui")
                val bigClockId = clock.resources.getIdentifier("big_time", "id", "com.android.systemui")
                val dateClockId = clock.resources.getIdentifier("date_time", "id", "com.android.systemui")
                val horizDateClockId = clock.resources.getIdentifier("horizontal_date_time", "id", "com.android.systemui")
                val thisClockId = clock.id
                if (clockId == thisClockId && statusbarClockTweak) {
                    XposedHelpers.setAdditionalInstanceField(clock, "clockName", "clock")
                    XposedHelpers.setAdditionalInstanceField(clock, "statusBarClockFormatCache", StatusBarClockFormatCache())
                    if (getShowSeconds()) {
                        XposedHelpers.setAdditionalInstanceField(clock, "showSeconds", true)
                    }
                } else if (bigClockId == thisClockId && ccClockTweak) {
                    XposedHelpers.setAdditionalInstanceField(clock, "clockName", "ccClock")
                    if (getCCShowSeconds()) {
                        XposedHelpers.setAdditionalInstanceField(clock, "showSeconds", true)
                    }
                    initClockStyle(clock)
                } else if ((dateClockId == thisClockId || thisClockId == horizDateClockId) && (ccDateCustom || hideDateView)) {
                    XposedHelpers.setAdditionalInstanceField(clock, "clockName", "ccDate")
                }
            }
        })
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.views.MiuiClock", lpparam.classLoader, "updateTime", object : MethodHook(XposedInterface.PRIORITY_HIGHEST) {
            override fun before(param: BeforeHookCallback) {
                val clock = param.thisObject as? TextView ?: return
                val clockName = XposedHelpers.getAdditionalInstanceField(clock, "clockName") as? String ?: return
                val mContext = clock.context
                val mMiuiStatusBarClockController = XposedHelpers.getObjectField(clock, "mMiuiStatusBarClockController")
                val mCalendar = XposedHelpers.getObjectField(mMiuiStatusBarClockController, "mCalendar")
                var timeFmt: String? = null
                if ("ccClock" == clockName && ccClockTweak) {
                    val customFormat = MainModule.mPrefs.getString("system_cc_clock_customformat", "")
                    if (customFormat.isNotEmpty()) {
                        timeFmt = customFormat
                    }
                } else if ("ccDate" == clockName && (!hideDateView && ccDateCustom)) {
                    timeFmt = ccDateFormat
                } else if ("clock" == clockName && statusbarClockTweak) {
                    val customFormat = MainModule.mPrefs.getString("system_statusbar_clock_customformat", "")
                    var enableCustomFormat = MainModule.mPrefs.getBoolean("system_statusbar_clock_customformat_enable")
                    enableCustomFormat = enableCustomFormat && customFormat.isNotEmpty()
                    if (enableCustomFormat) {
                        timeFmt = customFormat
                    } else {
                        val showSeconds = MainModule.mPrefs.getBoolean("system_statusbar_clock_show_seconds")
                        val is24 = MainModule.mPrefs.getBoolean("system_statusbar_clock_24hour_format")
                        val showAmpm = MainModule.mPrefs.getBoolean("system_statusbar_clock_show_ampm")
                        val hourIn2d = MainModule.mPrefs.getBoolean("system_statusbar_clock_leadingzero")
                        val formatCache = XposedHelpers.getAdditionalInstanceField(clock, "statusBarClockFormatCache") as? StatusBarClockFormatCache
                        if (formatCache != null) {
                            val fmtResId = formatCache.resolveResourceId(mContext.resources, showAmpm)
                            val rawFormat = mContext.getString(fmtResId)
                            timeFmt = formatCache.resolveFormat(rawFormat, showSeconds, is24, hourIn2d)
                        } else {
                            val fmt = if (showAmpm) "fmt_time_12hour_minute_pm" else "fmt_time_12hour_minute"
                            val fmtResId = mContext.resources.getIdentifier(fmt, "string", "com.android.systemui")
                            var fmtString = mContext.getString(fmtResId)
                            if (showSeconds) {
                                fmtString = fmtString.replaceFirst(":mm", ":mm:ss")
                            }
                            var hourStr = "h"
                            if (is24) {
                                hourStr = "H"
                            }
                            if (hourIn2d) {
                                hourStr += hourStr
                            }
                            timeFmt = replaceClockHourToken(fmtString, hourStr)
                        }
                    }
                }
                if (timeFmt != null) {
                    val formatSb = StringBuilder(timeFmt)
                    val textSb = StringBuilder()
                    XposedHelpers.callMethod(mCalendar, "format", mContext, textSb, formatSb)
                    clock.text = textSb.toString()
                    param.returnAndSkip(null)
                }
            }
        })
        if (hideDateView) {
            ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.views.MiuiClock", lpparam.classLoader, "setClockVisibility", Int::class.javaPrimitiveType, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val clock = param.thisObject as? TextView ?: return
                    val clockName = XposedHelpers.getAdditionalInstanceField(param.thisObject, "clockName") as? String
                    if ("ccDate" == clockName) {
                        XposedHelpers.setObjectField(param.thisObject, "mVisibility", 8)
                        clock.visibility = View.GONE
                        param.returnAndSkip(null)
                    }
                }
            })
        }
        if (statusbarClockTweak) ModuleHelper.guarded("Status bar clock style") {
            val host = XposedHelpers.findClass("com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView", lpparam.classLoader)
            val clock = XposedHelpers.findField(host, "mClock")
            ModuleHelper.findAndHookMethod(host, "onAttachedToWindow", object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null || param.isSkipped) return
                    initClockStyle(clock.get(param.thisObject) as? TextView ?: return)
                }
            })
        }
        if (ccClockTweak) {
            val ccClockFontSize = MainModule.mPrefs.getInt("system_cc_clock_fontsize", 9)
            val clockMarginTop = MainModule.mPrefs.getInt("system_cc_clock_topmargin_indrawer", 0)
            val defaultVerticalOffset = 10
            val verticalOffset = MainModule.mPrefs.getInt("system_cc_clock_verticaloffset", defaultVerticalOffset)
            if (ccClockFontSize > 9 || clockMarginTop > 0 || verticalOffset != defaultVerticalOffset) {
                val setSizeHook = object : MethodHook() {
                    override fun after(param: AfterHookCallback) {
                        val clock = XposedHelpers.getObjectField(param.thisObject, "mBigTime") as? TextView ?: return
                        if (ccClockFontSize > 9) {
                            clock.setTextSize(TypedValue.COMPLEX_UNIT_DIP, ccClockFontSize.toFloat())
                        }
                        val clsName = (param.thisObject ?: return).javaClass.simpleName
                        if (clockMarginTop > 0 && "MiuiNotificationHeaderView" == clsName) {
                            val lp = clock.layoutParams as? LinearLayout.LayoutParams ?: return
                            val marginTop = TypedValue.applyDimension(
                                TypedValue.COMPLEX_UNIT_DIP,
                                clockMarginTop.toFloat(),
                                clock.resources.displayMetrics
                            )
                            lp.topMargin = marginTop.toInt()
                            clock.layoutParams = lp
                        }
                        if (verticalOffset != defaultVerticalOffset) {
                            val marginTop = TypedValue.applyDimension(
                                TypedValue.COMPLEX_UNIT_DIP,
                                (verticalOffset - defaultVerticalOffset).toFloat(),
                                clock.resources.displayMetrics
                            )
                            clock.translationY = marginTop
                        }
                    }
                }
                ModuleHelper.findAndHookMethod("com.android.systemui.qs.MiuiNotificationHeaderView", lpparam.classLoader, "updateResources", setSizeHook)
                ModuleHelper.findAndHookMethod("com.android.systemui.qs.MiuiQSHeaderView", lpparam.classLoader, "updateResources", setSizeHook)
            }
        }
    }

    private fun initClockStyle(mClock: TextView) {
        val res = mClock.resources
        val clockName = XposedHelpers.getAdditionalInstanceField(mClock, "clockName") as? String ?: return
        val subKey = if (clockName == "clock") "statusbar" else "cc"
        val statusBarClock = clockName == "clock"
        val enableCustomFormat = !statusBarClock || MainModule.mPrefs.getBoolean("system_${subKey}_clock_customformat_enable")
        val customFormat = MainModule.mPrefs.getString("system_${subKey}_clock_customformat", "")
        val dualRows = enableCustomFormat && customFormat.contains("\n")
        if (statusBarClock) {
            val dimStep = 0.5f
            val fontSize = MainModule.mPrefs.getInt("system_statusbar_clock_fontsize", 13)
            if (fontSize > 13) {
                mClock.setTextSize(TypedValue.COMPLEX_UNIT_DIP, fontSize * dimStep)
            }
            if (dualRows) {
                mClock.setLineSpacing(0f, if (0.5 * fontSize > 8.5f) 0.85f else 0.9f)
            }
            val align = MainModule.mPrefs.getStringAsInt("system_${subKey}_clock_align", 1)
            if (align == 2) {
                mClock.textAlignment = View.TEXT_ALIGNMENT_TEXT_START
            } else if (align == 3) {
                mClock.textAlignment = View.TEXT_ALIGNMENT_CENTER
            } else if (align == 4) {
                mClock.textAlignment = View.TEXT_ALIGNMENT_TEXT_END
            }
            if (MainModule.mPrefs.getBoolean("system_${subKey}_clock_bold")) {
                mClock.typeface = Typeface.DEFAULT_BOLD
            }
            val leftMargin = MainModule.mPrefs.getInt("system_statusbar_clock_leftmargin", 0)
            val leftMarginPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                leftMargin * dimStep,
                res.displayMetrics
            ).toInt()
            val rightMargin = MainModule.mPrefs.getInt("system_statusbar_clock_rightmargin", 0)
            val rightMarginPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                rightMargin * dimStep,
                res.displayMetrics
            ).toInt()
            val defaultVerticalOffset = 8
            val verticalOffset = MainModule.mPrefs.getInt("system_statusbar_clock_verticaloffset", defaultVerticalOffset)
            if (verticalOffset != defaultVerticalOffset) {
                val marginTop = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    (verticalOffset - defaultVerticalOffset) * dimStep,
                    res.displayMetrics
                )
                mClock.translationY = marginTop
            }

            if (MainModule.mPrefs.getBoolean("system_statusbar_clock_chip")) {
                val lp = mClock.layoutParams as? LinearLayout.LayoutParams ?: return
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                lp.gravity = Gravity.CENTER_VERTICAL or Gravity.START
                if (leftMarginPx > 0) {
                    lp.leftMargin = leftMarginPx
                }
                if (rightMarginPx > 0) {
                    lp.rightMargin = rightMarginPx
                }
                mClock.layoutParams = lp

                val useMonet = MainModule.mPrefs.getBoolean("system_statusbar_clock_chip_usemonet")
                val enableCustomText = MainModule.mPrefs.getBoolean("system_statusbar_clock_chip_customtextcolor")
                if (useMonet || enableCustomText) {
                    XposedHelpers.setObjectField(mClock, "mUseWallpaperTextColor", true)
                }

                var startColor = MainModule.mPrefs.getInt("system_statusbar_clock_chip_startcolor", 0x8F7C4DFF.toInt())
                var endColor = MainModule.mPrefs.getInt("system_statusbar_clock_chip_endcolor", 0x2FA7FFEB.toInt())
                if (useMonet) {
                    mClock.setTextColor(mClock.resources.getColor(android.R.color.system_accent1_0, null))
                    startColor = mClock.resources.getColor(android.R.color.system_accent1_600, null)
                    endColor = startColor
                } else if (enableCustomText) {
                    val textcolor = MainModule.mPrefs.getInt("system_statusbar_clock_chip_textcolor", 0xFFFFFFFF.toInt())
                    mClock.setTextColor(textcolor)
                }
                val chipDrawable = GradientDrawable()
                val verticalOrientation = MainModule.mPrefs.getBoolean("system_statusbar_clock_chip_orientation_vertical")
                chipDrawable.orientation = if (verticalOrientation) GradientDrawable.Orientation.TOP_BOTTOM else GradientDrawable.Orientation.LEFT_RIGHT
                chipDrawable.colors = intArrayOf(startColor, endColor)
                chipDrawable.shape = GradientDrawable.RECTANGLE
                var horizPadding = MainModule.mPrefs.getInt("system_statusbar_clock_chip_horizpadding", 0)
                var vertPadding = MainModule.mPrefs.getInt("system_statusbar_clock_chip_verticalpadding", 0)
                if (horizPadding > 0) {
                    horizPadding = TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        horizPadding.toFloat(),
                        res.displayMetrics
                    ).toInt()
                }
                if (vertPadding > 0 || horizPadding > 0) {
                    chipDrawable.setPadding(horizPadding, vertPadding, horizPadding, vertPadding)
                }
                var radiusPx = MainModule.mPrefs.getInt("system_statusbar_clock_chip_radius", 0)
                if (radiusPx > 0) {
                    radiusPx = TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        radiusPx.toFloat(),
                        res.displayMetrics
                    ).toInt()
                    chipDrawable.cornerRadius = radiusPx.toFloat()
                }
                mClock.background = chipDrawable
            } else {
                if (leftMarginPx > 0 || rightMarginPx > 0) {
                    val lp = mClock.layoutParams as? LinearLayout.LayoutParams ?: return
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    lp.gravity = Gravity.CENTER_VERTICAL or Gravity.START
                    if (leftMarginPx > 0) {
                        lp.leftMargin = leftMarginPx
                    }
                    if (rightMarginPx > 0) {
                        lp.rightMargin = rightMarginPx
                    }
                    mClock.layoutParams = lp
                }
            }
        }
        if (dualRows) {
            mClock.setSingleLine(false)
            mClock.maxLines = 2
        }

        val fixedWidth = MainModule.mPrefs.getInt("system_${subKey}_clock_fixedcontent_width", 10)
        if (fixedWidth > 10) {
            val lp = mClock.layoutParams
            lp.width = (mClock.resources.displayMetrics.density * fixedWidth).toInt()
            mClock.layoutParams = lp
        }
    }

    private fun getShowSeconds(): Boolean {
        val sbShowSeconds = MainModule.mPrefs.getBoolean("system_statusbar_clock_show_seconds")
        val customFormat = MainModule.mPrefs.getString("system_statusbar_clock_customformat", "")
        val enableCustomFormat = MainModule.mPrefs.getBoolean("system_statusbar_clock_customformat_enable")
        return (enableCustomFormat && customFormat.contains("ss")) || (!enableCustomFormat && sbShowSeconds)
    }

    private fun getCCShowSeconds(): Boolean {
        val customFormat = MainModule.mPrefs.getString("system_cc_clock_customformat", "")
        return customFormat.contains("ss")
    }

    internal enum class ClockLifecycleAction {
        START_OR_RESTART,
        STOP,
        IGNORE
    }

    private fun isScreenOn(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm?.isInteractive ?: true
    }

    internal fun decideClockLifecycleAction(action: String?, isScreenOn: Boolean): ClockLifecycleAction {
        return when (action) {
            Intent.ACTION_SCREEN_OFF -> ClockLifecycleAction.STOP
            Intent.ACTION_SCREEN_ON,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                if (isScreenOn) ClockLifecycleAction.START_OR_RESTART else ClockLifecycleAction.STOP
            }
            else -> ClockLifecycleAction.IGNORE
        }
    }

    internal fun applyClockLifecycleAction(controller: Any, context: Context, action: ClockLifecycleAction) {
        when (action) {
            ClockLifecycleAction.START_OR_RESTART -> startOrRestartSecondTicker(controller)
            ClockLifecycleAction.STOP -> stopSecondTimer(controller)
            ClockLifecycleAction.IGNORE -> {}
        }
    }

    /**
     * Scheduler abstraction so the second-ticker lifecycle can be unit tested without a
     * real [Handler]. Production uses [HandlerScheduler]; tests use [FakeTickerScheduler].
     *
     * Returns true if the runnable was actually enqueued, matching Android
     * [Handler.postDelayed] semantics.
     */
    internal interface TickerScheduler {
        fun postDelayed(runnable: Runnable, delayMillis: Long): Boolean
        fun removeCallbacks(runnable: Runnable)
    }

    internal class HandlerScheduler(private val handler: Handler) : TickerScheduler {
        override fun postDelayed(runnable: Runnable, delayMillis: Long): Boolean {
            return handler.postDelayed(runnable, delayMillis)
        }
        override fun removeCallbacks(runnable: Runnable) {
            handler.removeCallbacks(runnable)
        }
    }

    /**
     * Pure per-controller state for the status-bar second ticker. Visible to unit tests
     * so the screen-on/off, generation and stop/start semantics can be exercised without
     * a real MiuiStatusBarClockController.
     */
    internal class SecondTickerState {
        var screenOn: Boolean = true
            private set
        var running: Boolean = false
            private set
        var generation: Long = 0L
            private set
        var scheduledGeneration: Long = 0L
            private set
        var callbackPending: Boolean = false
            private set

        fun setScreen(on: Boolean) {
            screenOn = on
            if (!on) {
                running = false
                callbackPending = false
            }
        }

        fun start(newGen: Long) {
            generation = newGen
            scheduledGeneration = newGen
            running = true
            callbackPending = false
        }

        fun stop() {
            generation = 0L
            scheduledGeneration = 0L
            running = false
            callbackPending = false
        }

        fun markCallbackPending(pending: Boolean) {
            callbackPending = pending
        }

        fun canRePost(myGen: Long): Boolean =
            screenOn && running && !callbackPending && generation == myGen
    }

    /**
     * Single per-controller second-ticker runnable. The [scheduledGen] is fixed when the
     * callback is posted, so re-initialising the timer with a new generation cannot make
     * this callback continue into a new loop.
     */
    internal open class ClockRunnable(
        private val scheduledGen: Long,
        private val controllerRef: WeakReference<Any>,
        private val stateRef: WeakReference<SecondTickerState>,
        private val scheduler: TickerScheduler
    ) : Runnable {

        override fun run() {
            val state = stateRef.get() ?: return
            synchronized(state) {
                if (state.scheduledGeneration != scheduledGen || !state.running || !state.screenOn || !state.callbackPending) return
                state.markCallbackPending(false)
            }

            ModuleHelper.guarded("SystemStatusBarClockAndMoreHooks.secondTicker") {
                doTick()
            }

            val after = stateRef.get() ?: return
            scheduleTicker(after, scheduler, this, scheduledGen, 1000L)
        }

        protected open fun doTick() {
            val controller = controllerRef.get() ?: return
            val context = XposedHelpers.getObjectField(controller, "mContext") as? Context ?: return
            val mCalendar = XposedHelpers.getObjectField(controller, "mCalendar")
            XposedHelpers.callMethod(mCalendar, "setTimeInMillis", java.lang.System.currentTimeMillis())
            XposedHelpers.setObjectField(controller, "mIs24", DateFormat.is24HourFormat(context))
            val mClockListeners = XposedHelpers.getObjectField(controller, "mClockListeners") as? List<*> ?: return
            for (clock in mClockListeners) {
                if (clock == null) continue
                val showSeconds = XposedHelpers.getAdditionalInstanceField(clock, "showSeconds")
                if (showSeconds != null) {
                    XposedHelpers.callMethod(clock, "onTimeChange")
                }
            }
        }
    }

    /**
     * Posts [runnable] if the [state] generation still matches, the screen is on and no
     * callback is already pending. The post is performed inside [state]'s monitor so the
     * [SecondTickerState.callbackPending] flag always reflects the real scheduler state.
     */
    internal fun scheduleTicker(
        state: SecondTickerState,
        scheduler: TickerScheduler,
        runnable: Runnable,
        generation: Long,
        delayMillis: Long
    ): Boolean {
        synchronized(state) {
            if (!state.canRePost(generation)) return false
            state.markCallbackPending(true)
            try {
                if (!scheduler.postDelayed(runnable, delayMillis)) {
                    state.markCallbackPending(false)
                    return false
                }
            } catch (t: Throwable) {
                state.markCallbackPending(false)
                if (t is OutOfMemoryError) throw t
                return false
            }
            return true
        }
    }

    private fun secondTickerState(clockController: Any): SecondTickerState {
        var state = XposedHelpers.getAdditionalInstanceField(clockController, "secondTickerState") as? SecondTickerState
        if (state == null) {
            state = SecondTickerState()
            XposedHelpers.setAdditionalInstanceField(clockController, "secondTickerState", state)
        }
        return state
    }

    private val tickerGeneration = AtomicLong(0L)

    private fun nextGeneration(): Long = tickerGeneration.incrementAndGet()

    private fun stopSecondTimer(clockController: Any) {
        val state = secondTickerState(clockController)

        synchronized(state) {
            state.stop()
        }

        val clockHandler = XposedHelpers.getAdditionalInstanceField(clockController, "clockHandler") as? Handler
        val clockRunnable = XposedHelpers.getAdditionalInstanceField(clockController, "clockRunnable") as? Runnable
        if (clockHandler != null && clockRunnable != null) {
            clockHandler.removeCallbacks(clockRunnable)
        }
    }

    private fun startOrRestartSecondTicker(clockController: Any) {
        val ccShowSeconds = getCCShowSeconds()
        val finalSbShowSeconds = getShowSeconds()
        val state = secondTickerState(clockController)
        var clockHandler = XposedHelpers.getAdditionalInstanceField(clockController, "clockHandler") as? Handler
        var clockRunnable = XposedHelpers.getAdditionalInstanceField(clockController, "clockRunnable") as? ClockRunnable
        if (clockHandler != null && clockRunnable != null) {
            clockHandler.removeCallbacks(clockRunnable)
        }
        if (!ccShowSeconds && !finalSbShowSeconds) {
            state.stop()
            return
        }
        val mContext = XposedHelpers.getObjectField(clockController, "mContext") as? Context ?: run {
            state.stop()
            return
        }
        if (clockHandler == null) {
            clockHandler = Handler(mContext.mainLooper)
            XposedHelpers.setAdditionalInstanceField(clockController, "clockHandler", clockHandler)
        }

        val newGen = nextGeneration()
        state.start(newGen)

        val scheduler = HandlerScheduler(clockHandler)
        clockRunnable = ClockRunnable(newGen, WeakReference(clockController), WeakReference(state), scheduler)
        XposedHelpers.setAdditionalInstanceField(clockController, "clockRunnable", clockRunnable)
        scheduleTicker(state, scheduler, clockRunnable, newGen, 1000 - java.lang.System.currentTimeMillis() % 1000)
    }

    @JvmStatic
    fun ExpandNotificationsHook(lpparam: PackageReadyParam) {
        if (MainModule.mPrefs.getStringAsInt("system_expandnotifs", 1) !in 2..3) return
        val rowClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow", lpparam.classLoader
        ) ?: return
        val setter = XposedHelpers.findMethodExactIfExists(
            rowClass, "setSystemExpanded", Boolean::class.javaPrimitiveType
        ) ?: return
        if (setter.returnType != Void.TYPE) return
        val onKeyguard = XposedHelpers.findMethodExactIfExists(rowClass, "isOnKeyguard") ?: return
        val getEntry = XposedHelpers.findMethodExactIfExists(rowClass, "getEntry") ?: return
        val getSbn = XposedHelpers.findMethodExactIfExists(getEntry.returnType, "getSbn") ?: return

        ModuleHelper.hookMethod(setter, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (param.getArg(0) != false) return
                val values = MainModule.mPrefs.asMap()
                val rawMode = values["system_expandnotifs"]
                val mode = (rawMode as? Number)?.toInt() ?: (rawMode as? String)?.toIntOrNull()
                if (mode != 2 && mode != 3) return
                val row = param.thisObject
                if (onKeyguard.invoke(row) != false) return
                val entry = getEntry.invoke(row) ?: return
                val packageName = (getSbn.invoke(entry) as? StatusBarNotification)?.packageName ?: return
                val selected = (values["system_expandnotifs_apps"] as? Set<*>)?.contains(packageName) == true
                if (selected == (mode == 3)) param.args[0] = true
            }
        })
    }

    @JvmStatic
    fun ExpandHeadsUpHook(lpparam: PackageReadyParam) {
        if (MainModule.mPrefs.getStringAsInt("system_expandheadups", 1) !in 2..3) return
        val loader = lpparam.classLoader
        val managerClass = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.policy.HeadsUpManager", loader) ?: return
        val alertClass = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.AlertingNotificationManager\$AlertEntry", loader) ?: return
        val added = XposedHelpers.findMethodExactIfExists(managerClass, "onAlertEntryAdded", alertClass) ?: return
        if (added.returnType != Void.TYPE) return
        val getActiveAlert = XposedHelpers.findMethodExactIfExists(managerClass, "getHeadsUpEntry", String::class.java) ?: return
        val handler = XposedHelpers.findFieldIfExists(managerClass, "mHandler") ?: return
        val alertEntry = XposedHelpers.findFieldIfExists(alertClass, "mEntry") ?: return
        val removeTask = XposedHelpers.findFieldIfExists(alertClass, "mRemoveAlertRunnable") ?: return
        val getKey = XposedHelpers.findMethodExactIfExists(alertEntry.type, "getKey") ?: return
        val getSbn = XposedHelpers.findMethodExactIfExists(alertEntry.type, "getSbn") ?: return
        val getRow = XposedHelpers.findMethodExactIfExists(alertEntry.type, "getRow") ?: return
        val rowClass = getRow.returnType
        if (!View::class.java.isAssignableFrom(rowClass)) return
        fun rowMethod(name: String) = XposedHelpers.findMethodExactIfExists(rowClass, name)
        val rowEntry = XposedHelpers.findFieldIfExists(rowClass, "mEntry") ?: return
        val isHeadsUp = rowMethod("isHeadsUp") ?: return
        val isRemoved = rowMethod("isRemoved") ?: return
        val onKeyguard = rowMethod("isOnKeyguard") ?: return
        val isPinned = rowMethod("isPinned") ?: return
        val isExpanded = rowMethod("isExpanded") ?: return
        val isGroupExpanded = rowMethod("isGroupExpanded") ?: return
        val showPublic = rowMethod("shouldShowPublic") ?: return
        val expand = rowMethod("expandNotification") ?: return
        val expandedWhenPinned = XposedHelpers.findFieldIfExists(rowClass, "mExpandedWhenPinned") ?: return
        val lowPriority = XposedHelpers.findFieldIfExists(rowClass, "mIsLowPriority") ?: return
        val membership = XposedHelpers.findFieldIfExists(rowClass, "mGroupMembershipManager") ?: return
        val isGroupSummary = XposedHelpers.findMethodExactIfExists(membership.type, "isGroupSummary", alertEntry.type) ?: return

        ModuleHelper.hookMethod(added, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val alert = param.getArg(0) ?: return
                val entry = alertEntry.get(alert) ?: return
                val row = getRow.invoke(entry) as? View ?: return
                if (onKeyguard.invoke(row) == true || !shouldExpandHeadsUp(getSbn.invoke(entry))) return
                val key = getKey.invoke(entry) as? String ?: return
                val systemHandler = handler.get(param.thisObject) as? Handler ?: return
                val managerRef = WeakReference(param.thisObject)
                // SystemUI replaces this runnable on each admission, including reuse from the pool.
                val taskRef = WeakReference(removeTask.get(alert) ?: return)
                systemHandler.postDelayed({
                    ModuleHelper.guarded {
                        val manager = managerRef.get() ?: return@guarded
                        val task = taskRef.get() ?: return@guarded
                        val active = getActiveAlert.invoke(manager, key) ?: return@guarded
                        if (removeTask.get(active) !== task) return@guarded
                        val current = alertEntry.get(active) ?: return@guarded
                        val currentRow = getRow.invoke(current) as? View ?: return@guarded
                        if (!currentRow.isAttachedToWindow || rowEntry.get(currentRow) !== current ||
                            isRemoved.invoke(currentRow) == true || isHeadsUp.invoke(currentRow) != true ||
                            onKeyguard.invoke(currentRow) == true || !shouldExpandHeadsUp(getSbn.invoke(current))
                        ) return@guarded

                        // Check the state the native click will toggle.
                        val expanded = isExpanded.invoke(currentRow) == true
                        val groupClick = showPublic.invoke(currentRow) == false &&
                            (!lowPriority.getBoolean(currentRow) || expanded) &&
                            isGroupSummary.invoke(membership.get(currentRow), current) == true
                        val alreadyExpanded = when {
                            groupClick -> isGroupExpanded.invoke(currentRow) == true
                            isPinned.invoke(currentRow) == true -> expandedWhenPinned.getBoolean(currentRow)
                            else -> expanded
                        }
                        if (!alreadyExpanded) expand.invoke(currentRow)
                    }
                }, 60)
            }
        })
    }

    private fun shouldExpandHeadsUp(notification: Any?): Boolean {
        val packageName = (notification as? StatusBarNotification)?.packageName ?: return false
        val prefs = MainModule.mPrefs
        return when (prefs.getStringAsInt("system_expandheadups", 1)) {
            2 -> packageName !in prefs.getStringSet("system_expandheadups_apps")
            3 -> packageName in prefs.getStringSet("system_expandheadups_apps")
            else -> false
        }
    }
}
