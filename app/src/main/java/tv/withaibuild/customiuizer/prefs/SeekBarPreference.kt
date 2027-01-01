package tv.withaibuild.customiuizer.prefs

import android.content.Context
import android.content.res.TypedArray
import android.util.AttributeSet
import android.view.View
import androidx.preference.Preference
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.SettingsDiagnostics
import java.util.IllegalFormatException

class SeekBarPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.preference.R.attr.preferenceStyle
) : Preference(context, attrs, defStyleAttr) {

    private var mDefaultValue: Int
    private var mMinValue: Int
    private var mMaxValue: Int
    private var mStepValue: Int
    private var mNegativeShift: Int

    private var mDisplayDividerValue: Int = 1
    private var mUseDisplayDividerValue = false
    private var mShowPlus = false

    private var mFormat: String? = null
    private var mNote: String? = null
    private var mOffText: String? = null

    private var currentValue: Int? = null
    private var savedValue: Int? = null
    private var trackingStart: Int? = null
    private var values: SeekBarValues
    private var valuePreview: ((Int) -> Unit)? = null
    private var valueCommit: ((Int) -> Unit)? = null

    init {
        if (attrs != null) {
            val xmlAttrs: TypedArray = context.obtainStyledAttributes(attrs, R.styleable.SeekBarPreference)

            mMinValue = xmlAttrs.getInt(R.styleable.SeekBarPreference_minValue, 0)
            mMaxValue = xmlAttrs.getInt(R.styleable.SeekBarPreference_maxValue, 10)
            mStepValue = xmlAttrs.getInt(R.styleable.SeekBarPreference_stepValue, 1)
            mDefaultValue = xmlAttrs.getInt(R.styleable.SeekBarPreference_android_defaultValue, 0)
            mNegativeShift = xmlAttrs.getInt(R.styleable.SeekBarPreference_negativeShift, 0)
            mShowPlus = xmlAttrs.getBoolean(R.styleable.SeekBarPreference_showplus, false)

            if (xmlAttrs.hasValue(R.styleable.SeekBarPreference_displayDividerValue)) {
                mUseDisplayDividerValue = true
                mDisplayDividerValue = xmlAttrs.getInt(R.styleable.SeekBarPreference_displayDividerValue, 1).coerceAtLeast(1)
            } else {
                mUseDisplayDividerValue = false
                mDisplayDividerValue = 1
            }

            if (mMinValue < 0) mMinValue = 0
            if (mMaxValue <= mMinValue) mMaxValue = mMinValue + 1

            if (mDefaultValue < mMinValue)
                mDefaultValue = mMinValue
            else if (mDefaultValue > mMaxValue)
                mDefaultValue = mMaxValue

            if (mStepValue <= 0) mStepValue = 1

            mFormat = xmlAttrs.getString(R.styleable.SeekBarPreference_format)
            mNote = xmlAttrs.getString(R.styleable.SeekBarPreference_note)
            mOffText = xmlAttrs.getString(R.styleable.SeekBarPreference_offtext)

            xmlAttrs.recycle()
        } else {
            mMinValue = 0
            mMaxValue = 10
            mStepValue = 1
            mDefaultValue = 0
            mNegativeShift = 0
        }

        readRowAttributes(attrs)
        values = makeValues()
    }

    fun setOnValueChangeListener(preview: ((Int) -> Unit)? = null, commit: ((Int) -> Unit)? = null) {
        valuePreview = preview
        valueCommit = commit
    }

    internal val composeMaximum: Int get() = values.progressMax
    internal val composeSignedInput: Boolean get() = values.minimum.toLong() < mNegativeShift
    internal val composeProgress: Int get() = values.progress(getValue())
    internal val composeInput: String get() = values.number(getValue())
    internal val composeNote: String? get() = mNote
    internal val composeDefaultInput: String? get() = mDefaultValue.takeIf(values::contains)?.let(values::number)
    internal val composeDefaultLabel: String get() = mOffText ?: context.getString(R.string.array_default)
    internal val composeGuidance: String get() = context.getString(R.string.seekbar_value_range,
        values.number(values.minimum), values.number(values.maximum), values.stepNumber(),
        FORMAT_VALUE.replace(mFormat.orEmpty(), "").replace("%%", "%").trim())

    internal fun composeDisplay(): String {
        val stored = getValue()
        if (stored == mDefaultValue && mOffText != null) return mOffText!!
        val display = stored - mNegativeShift
        val text = try {
            val format = mFormat ?: return values.number(stored)
            val locale = context.resources.configuration.locales[0]
            if (mUseDisplayDividerValue) String.format(locale, format, display.toFloat() / mDisplayDividerValue)
            else String.format(locale, format, display)
        } catch (e: IllegalFormatException) {
            SettingsDiagnostics.failure("SeekBarPreference.formatDisplayValue", e)
            display.toString()
        }
        return if (mShowPlus && display > 0) "+$text" else text
    }

    private fun canEdit() = isEnabled && isSelectable && isVisible && !extras.getBoolean("ui.unsupported")

    internal fun previewComposeValue(progress: Int) {
        if (!canEdit()) return
        val previous = getValue()
        val next = values.storage(progress)
        if (previous == next) return
        if (trackingStart == null) trackingStart = previous
        currentValue = next
        valuePreview?.invoke(getValue())
        notifyChanged()
    }

    internal fun finishComposeChange(): Boolean {
        val value = getValue()
        val start = trackingStart ?: return true
        trackingStart = null
        if (value == start) return true
        if (!canEdit() || !callChangeListener(value)) {
            setValue(start)
            valuePreview?.invoke(start)
            return false
        }
        valueCommit?.invoke(value)
        saveValue()
        return true
    }

    internal fun cancelComposeChange() {
        if (trackingStart == null) return
        getValue()
        val start = trackingStart ?: return
        trackingStart = null
        setValue(start)
        valuePreview?.invoke(start)
    }

    internal fun submitComposeInput(input: String): Boolean {
        if (!canEdit()) return false
        val parsed = values.parse(input) ?: return false
        previewComposeValue(values.progress(parsed))
        return finishComposeChange()
    }

    fun setMinValue(value: Int) {
        if (mMinValue == value) return
        val current = getValue()
        mMinValue = value
        values = makeValues()
        if (currentValue != null) currentValue = values.bounded(current)
        notifyChanged()
    }

    fun getValue(): Int {
        val saved = key?.let { AppHelper.getIntOfAppPrefs(it, mDefaultValue) } ?: mDefaultValue
        // External writes and backup restore invalidate an in-progress local value.
        // SharedPreferences reads its memory snapshot; no listener or View is owned here.
        if (savedValue != saved) {
            savedValue = saved
            currentValue = null
            trackingStart = null
        }
        return currentValue ?: values.bounded(saved)
    }

    fun setValue(value: Int, save: Boolean = false) {
        val previous = getValue()
        currentValue = values.bounded(value)
        if (save) saveValue()
        if (previous != getValue()) notifyChanged()
    }

    private fun makeValues() = SeekBarValues(mMinValue, mMaxValue, mStepValue,
        mNegativeShift, mDisplayDividerValue)

    private fun saveValue() {
        val key = getKey() ?: return
        try {
            AppHelper.appPrefs?.edit()?.putInt(key, getValue())?.apply()
        } finally {
            // apply() updates memory synchronously. A missing/failed writer must not
            // leave the attempted value masquerading as the stored configuration.
            currentValue = null
        }
    }

    override fun onDetached() { cancelComposeChange(); super.onDetached() }
    companion object {
        private val FORMAT_VALUE = Regex("%(?:[0-9]+\\$)?[-#+ 0,(]*[0-9]*(?:\\.[0-9]+)?[a-zA-Z]")
    }
}
