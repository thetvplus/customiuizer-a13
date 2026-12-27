package tv.withaibuild.customiuizer.utils

import android.animation.ArgbEvaluator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RectShape
import android.graphics.drawable.shapes.RoundRectShape
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatImageView
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.mods.SystemUIScreenshotHooks
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import java.lang.ref.WeakReference

class BatteryIndicator @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatImageView(context, attrs) {

    private companion object {
        const val RAINBOW_STEPS = 15
    }

    protected var mDisplayWidth = 0
    protected var mIsBeingCharged = false
    protected var mIsExtremePowerSave = false
    protected var mIsPowerSave = false
    protected val mLowLevelSystem = resources.getInteger(
        resources.getIdentifier("config_lowBatteryWarningLevel", "integer", "android")
    )
    protected var mPowerLevel = 0
    protected var mTestPowerLevel = 0

    private var mFullColor = Color.GREEN
    private var mLowColor = Color.RED
    private var mPowerSaveColor = Color.rgb(245, 166, 35)
    private var mChargingColor = Color.YELLOW
    private var mLowLevel = mLowLevelSystem
    private var mHeight = 5
    private var mGlow = 0
    private var mTransparency = 0
    private var mPadding = 0
    private var mVisibility = View.VISIBLE
    private var mColorMode = ColorMode.DISCRETE
    private var mTesting = false
    private var mRounded = false
    private var mCentered = false
    private var mExpanded = false
    private var mOnKeyguard = false

    private var mScreenshot = false
    private var mBottom = false
    private var mLimited = false
    private var mTintColor = Color.argb(153, 0, 0, 0)
    private var mStatusBar: WeakReference<Any>? = null
    private var callbacksEnabled = false
    private val argbEvaluator = ArgbEvaluator()
    private val rectShape = RectShape()
    private var roundRectHeight = Int.MIN_VALUE
    private var roundRectShape: RoundRectShape? = null
    private lateinit var rainbowPositions: FloatArray
    private lateinit var rainbowColors: IntArray
    private lateinit var centeredRainbowColors: IntArray

    private val rainbowShaderFactory = object : ShapeDrawable.ShaderFactory() {
        override fun resize(width: Int, height: Int): Shader {
            val displayPadding = Math.round(mPadding / 100f * mDisplayWidth)
            val colors = if (mCentered) centeredRainbowColors else rainbowColors
            return if (mCentered) {
                LinearGradient(
                    width / 2f - (mDisplayWidth - displayPadding * 2) / 2f,
                    height / 2f,
                    (mDisplayWidth - displayPadding * 2).toFloat(),
                    height / 2f,
                    colors,
                    rainbowPositions,
                    Shader.TileMode.CLAMP
                )
            } else {
                LinearGradient(
                    0f,
                    height / 2f,
                    (mDisplayWidth - displayPadding * 2).toFloat(),
                    height / 2f,
                    colors,
                    rainbowPositions,
                    Shader.TileMode.CLAMP
                )
            }
        }
    }

    private val preferenceUpdate = Runnable {
        ModuleHelper.guarded("BatteryIndicator.preferenceUpdate") {
            if (!isAttachedToWindow) return@guarded
            updateParameters()
            update()
        }
    }

    private val deferredUpdate = Runnable {
        ModuleHelper.guarded("BatteryIndicator.deferredUpdate") {
            if (isAttachedToWindow) update()
        }
    }

    private val finishTest = Runnable {
        ModuleHelper.guarded("BatteryIndicator.finishTest") {
            if (!isAttachedToWindow) return@guarded
            updateParameters()
            update()
        }
    }

    private val preferenceObserver = ModuleHelper.PreferenceObserver { key ->
        if (!mTesting && key != null && key.contains("pref_key_system_batteryindicator")) {
            removeCallbacks(preferenceUpdate)
            post(preferenceUpdate)
        }
    }

    private val testReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            ModuleHelper.guarded("BatteryIndicator.testReceiver") {
                if (intent.action == "tv.withaibuild.customiuizer.mods.BatteryIndicatorTest") startTest()
            }
        }
    }

    private val screenshotReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            ModuleHelper.guarded("BatteryIndicator.screenshot") {
                if (intent.action != SystemUIScreenshotHooks.ACTION || !isAttachedToWindow) return@guarded
                if (intent.hasExtra("IsFinished")) updateScreenShotState(!intent.getBooleanExtra("IsFinished", true))
            }
        }
    }

    enum class ColorMode {
        DUMMY, DISCRETE, GRADUAL, RAINBOW
    }

    init {
        updateDisplaySize()
    }

    fun init(statusBar: Any?) {
        mStatusBar = statusBar?.let(::WeakReference)

        try {
            val shape = ShapeDrawable()
            val paint = shape.paint
            paint.style = Paint.Style.FILL
            paint.isAntiAlias = true
            shape.setIntrinsicWidth(9999)
            setImageDrawable(shape)
        } catch (oom: OutOfMemoryError) {
            throw oom
        } catch (t: Throwable) {
            if (t is OutOfMemoryError || t is ThreadDeath || t is VirtualMachineError) throw t
            XposedHelpers.log(t)
        }

        updateParameters()
        if (callbacksEnabled) return
        callbacksEnabled = true
        if (isAttachedToWindow) registerCallbacks()
    }

    private fun registerCallbacks() {
        ModuleHelper.observePreferenceChange("systemui.batteryIndicator", this, preferenceObserver)
        ModuleHelper.registerOwnedReceiver(
            context, this, "systemui.batteryIndicatorReceiver", testReceiver,
            IntentFilter("tv.withaibuild.customiuizer.mods.BatteryIndicatorTest"),
            Context.RECEIVER_EXPORTED, GlobalActions.MODULE_PERMISSION
        )
        if (MainModule.mPrefs.getBoolean("system_hidestatusbar_whenscreenshot")) {
            ModuleHelper.registerOwnedReceiver(
                context, this, "systemui.batteryIndicatorScreenshot", screenshotReceiver,
                IntentFilter(SystemUIScreenshotHooks.ACTION), Context.RECEIVER_EXPORTED, SystemUIScreenshotHooks.PERMISSION
            )
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (callbacksEnabled) {
            registerCallbacks()
            postUpdate()
        }
    }

    override fun onDetachedFromWindow() {
        ModuleHelper.removePreferenceObserver("systemui.batteryIndicator", this)
        ModuleHelper.unregisterOwnedReceiver("systemui.batteryIndicatorReceiver", this)
        ModuleHelper.unregisterOwnedReceiver("systemui.batteryIndicatorScreenshot", this)
        mScreenshot = false
        removeCallbacks(preferenceUpdate)
        removeCallbacks(deferredUpdate)
        removeCallbacks(finishTest)
        removeCallbacks(step)
        mTesting = false
        super.onDetachedFromWindow()
    }

    private val step = StepRunnable()

    private inner class StepRunnable : Runnable {
        override fun run() {
            if (!isAttachedToWindow) {
                mTesting = false
                return
            }
            mTestPowerLevel--
            if (mTestPowerLevel >= 0) {
                update()
                postDelayed(this, if (mTestPowerLevel == mLowLevel - 1) 300L else 20L)
            } else {
                removeCallbacks(this)
                mTesting = false
                postDelayed(finishTest, 1000L)
            }
        }
    }

    private fun startTest() {
        if (!isAttachedToWindow) return
        removeCallbacks(finishTest)
        removeCallbacks(step)
        mTesting = true
        mTestPowerLevel = 100
        post(step)
    }

    private fun postUpdate() {
        removeCallbacks(deferredUpdate)
        post(deferredUpdate)
    }

    private fun ensureRainbowPalette() {
        if (::rainbowPositions.isInitialized) return

        rainbowPositions = FloatArray(RAINBOW_STEPS)
        rainbowColors = IntArray(RAINBOW_STEPS)
        centeredRainbowColors = IntArray(RAINBOW_STEPS)
        val hsv = floatArrayOf(0f, 1f, 1f)
        val jump = 300f / RAINBOW_STEPS
        for (i in 0 until RAINBOW_STEPS) {
            rainbowPositions[i] = i / (RAINBOW_STEPS - 1).toFloat()
            hsv[0] = jump * i
            rainbowColors[i] = Color.HSVToColor(255, hsv)
            hsv[0] = 240f + jump * i
            if (hsv[0] > 360f) hsv[0] -= 360f
            centeredRainbowColors[i] = Color.HSVToColor(255, hsv)
        }
    }

    fun updateScreenShotState(screenshot: Boolean) {
        if (mScreenshot == screenshot) return
        mScreenshot = screenshot
        update()
    }

    fun onExpandingChanged(expanded: Boolean) {
        if (mExpanded == expanded) return
        mExpanded = expanded
        update()
    }

    fun onKeyguardStateChanged(showing: Boolean) {
        if (mOnKeyguard == showing) return
        mOnKeyguard = showing
        update()
    }

    fun onDarkModeChanged(intensity: Float, tintColor: Int) {
        // if (intensity != 0.0f && intensity != 1.0f) return;
        if (mTintColor == tintColor) return
        mTintColor = tintColor
        update()
    }

    fun onBatteryLevelChanged(powerLevel: Int, isCharging: Boolean, isCharged: Boolean) {
        if (this.mPowerLevel == powerLevel && this.mIsBeingCharged == isCharging && !isCharged) return
        this.mPowerLevel = powerLevel
        this.mIsBeingCharged = isCharging && !isCharged
        update()
    }

    fun onPowerSaveChanged(isPowerSave: Boolean) {
        if (this.mIsPowerSave == isPowerSave) return
        this.mIsPowerSave = isPowerSave
        update()
    }

    fun onExtremePowerSaveChanged(isExtremePowerSave: Boolean) {
        if (this.mIsExtremePowerSave == isExtremePowerSave) return
        this.mIsExtremePowerSave = isExtremePowerSave
        update()
    }

    override fun onConfigurationChanged(configuration: Configuration) {
        super.onConfigurationChanged(configuration)
        updateDisplaySize()
        postUpdate()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) {
            updateDisplaySize()
            postUpdate()
        }
    }

    fun update() {
        if (!isAttachedToWindow) return
        visibility = if (mScreenshot || mLimited && !mExpanded && !mOnKeyguard) View.GONE else mVisibility
        clearAnimation()
        if (visibility == View.VISIBLE) updateDrawable()
    }

    fun updateDisplaySize() {
        this.mDisplayWidth = measuredWidth
    }

    protected fun updateParameters() {
        mColorMode = ColorMode.values()[MainModule.mPrefs.getStringAsInt("system_batteryindicator_color", 1)]
        mFullColor = MainModule.mPrefs.getInt("system_batteryindicator_colorval1", Color.GREEN)
        mLowColor = MainModule.mPrefs.getInt("system_batteryindicator_colorval2", Color.RED)
        mPowerSaveColor = MainModule.mPrefs.getInt("system_batteryindicator_colorval3", Color.rgb(245, 166, 35))
        mChargingColor = MainModule.mPrefs.getInt("system_batteryindicator_colorval4", Color.YELLOW)
        mLowLevel = MainModule.mPrefs.getInt("system_batteryindicator_lowlevel", mLowLevelSystem)
        mHeight = MainModule.mPrefs.getInt("system_batteryindicator_height", 5)
        mGlow = MainModule.mPrefs.getInt("system_batteryindicator_glow", 0)
        mRounded = MainModule.mPrefs.getBoolean("system_batteryindicator_rounded")
        mBottom = MainModule.mPrefs.getStringAsInt("system_batteryindicator_align", 1) == 2
        mCentered = MainModule.mPrefs.getBoolean("system_batteryindicator_centered")
        mLimited = MainModule.mPrefs.getBoolean("system_batteryindicator_limitvis")
        mTransparency = MainModule.mPrefs.getInt("system_batteryindicator_transp", 0)
        mPadding = MainModule.mPrefs.getInt("system_batteryindicator_padding", 0)
        mVisibility = if (MainModule.mPrefs.getBoolean("system_batteryindicator")) View.VISIBLE else View.GONE

        val lp = layoutParams as? FrameLayout.LayoutParams ?: return
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
        lp.gravity = if (mBottom) Gravity.BOTTOM else Gravity.TOP
        this.layoutParams = lp

        try {
            imageAlpha = 255 - Math.round(255 * mTransparency / 100f)
        } catch (oom: OutOfMemoryError) {
            throw oom
        } catch (ignored: Throwable) {
            if (ignored is OutOfMemoryError || ignored is ThreadDeath || ignored is VirtualMachineError) throw ignored
        }
        visibility = mVisibility
        scaleType = if (mCentered) ScaleType.CENTER else ScaleType.MATRIX
        imageMatrix = Matrix()
    }

    protected fun updateDrawable() {
        try {
            val level = if (this.mTesting) this.mTestPowerLevel else this.mPowerLevel
            var color = this.mFullColor
            when {
                !this.mTesting && this.mIsBeingCharged -> color = this.mChargingColor
                !this.mTesting && (this.mIsPowerSave || this.mIsExtremePowerSave) -> color = this.mPowerSaveColor
                level <= this.mLowLevel -> color = this.mLowColor
            }

            val shape = drawable as? ShapeDrawable ?: return
            shape.shaderFactory = null
            val paint = shape.paint
            paint.shader = null

            val statusBar = mStatusBar?.get()
            if (color == Color.TRANSPARENT && statusBar != null) {
                try {
                    color = if (mExpanded) {
                        Color.WHITE
                    } else {
                        if (mOnKeyguard) {
                            val isLightWallpaperStatusBar = XposedHelpers.getBooleanField(
                                XposedHelpers.getObjectField(statusBar, "mKeyguardIndicationController"),
                                "mDarkStyle"
                            )
                            if (isLightWallpaperStatusBar) Color.argb(153, 0, 0, 0) else Color.WHITE
                        } else {
                            mTintColor
                        }
                    }
                } catch (oom: OutOfMemoryError) {
                    throw oom
                } catch (t: Throwable) {
                    if (t is OutOfMemoryError || t is ThreadDeath || t is VirtualMachineError) throw t
                    XposedHelpers.log(t)
                }
            }

            val mDisplayPadding = Math.round(mPadding / 100f * this.mDisplayWidth)

            if (mColorMode == ColorMode.GRADUAL) {
                color = argbEvaluator.evaluate(
                    1f - (level - this.mLowLevel) / (100f - this.mLowLevel),
                    color,
                    mLowColor
                ) as Int
            } else if (mColorMode == ColorMode.RAINBOW) {
                ensureRainbowPalette()
                shape.shaderFactory = rainbowShaderFactory
            }

            paint.color = color
            shape.shape = if (mRounded) {
                if (roundRectHeight != mHeight) {
                    roundRectHeight = mHeight
                    roundRectShape = RoundRectShape(FloatArray(8) { mHeight.toFloat() }, null, null)
                }
                roundRectShape
            } else {
                rectShape
            }

            val mWidth = Math.round((this.mDisplayWidth - mDisplayPadding * 2) * level / 100f)
            val mDensity = resources.displayMetrics.density
            val sbHeight = resources.getDimensionPixelSize(
                resources.getIdentifier("status_bar_height", "dimen", "android")
            )

            if (mGlow == 0) {
                paint.clearShadowLayer()
                if (mBottom) {
                    setPadding(mDisplayPadding, 0, mDisplayPadding, -mHeight)
                } else {
                    setPadding(mDisplayPadding, -mHeight, mDisplayPadding, 0)
                }
                shape.intrinsicHeight = mHeight * 2
                shape.intrinsicWidth = mWidth
            } else {
                val shadowPadding = sbHeight - mHeight
                paint.setShadowLayer(
                    (mGlow / 100f) * (sbHeight - 9 * mDensity),
                    if (mCentered || mDisplayPadding > 0) 0f else shadowPadding / 2f,
                    if (mBottom) mHeight - 10f else 10f - mHeight,
                    Color.argb(
                        Math.min(
                            Math.round(mGlow / 100f * 255),
                            Math.round(255 - mTransparency / 100f * 255)
                        ),
                        Color.red(color),
                        Color.green(color),
                        Color.blue(color)
                    )
                )
                if (mDisplayPadding == 0) {
                    setPadding(
                        if (mCentered) 0 else -shadowPadding,
                        if (mBottom) shadowPadding else -shadowPadding,
                        if (mCentered) 0 else Math.min(mDisplayWidth - mWidth, shadowPadding),
                        if (mBottom) -shadowPadding else shadowPadding
                    )
                } else {
                    setPadding(
                        mDisplayPadding,
                        if (mBottom) shadowPadding else -shadowPadding,
                        mDisplayPadding,
                        if (mBottom) -shadowPadding else shadowPadding
                    )
                }
                shape.intrinsicHeight = sbHeight
                shape.intrinsicWidth = mWidth + if (mCentered) 0 else if (mDisplayPadding == 0) shadowPadding else 0
            }

            invalidate()
        } catch (oom: OutOfMemoryError) {
            throw oom
        } catch (t: Throwable) {
            if (t is OutOfMemoryError || t is ThreadDeath || t is VirtualMachineError) throw t
            XposedHelpers.log(t)
        }
    }
}
