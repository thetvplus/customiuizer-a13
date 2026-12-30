package tv.withaibuild.customiuizer.prefs

import android.content.SharedPreferences
import android.content.res.Configuration
import java.util.Locale
import org.xmlpull.v1.XmlPullParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import android.app.Application
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.FakeSharedPreferences

/** Exercises the production value path with no row bound, as when it is off screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SeekBarPreferenceStateTest {
    private val prefs = FakeSharedPreferences()
    private val previousPrefs = AppHelper.appPrefs

    @Before fun setUp() { AppHelper.appPrefs = prefs }
    @After fun tearDown() { AppHelper.appPrefs = previousPrefs }

    private fun preference(step: Int = 1): SeekBarPreference {
        val attrs = Robolectric.buildAttributeSet()
            .addAttribute(android.R.attr.defaultValue, "10")
            .addAttribute(R.attr.maxValue, "100")
            .addAttribute(R.attr.stepValue, step.toString())
            .build()
        return SeekBarPreference(RuntimeEnvironment.getApplication(), attrs).apply { key = "pref_key_slider" }
    }

    @Test fun speedThresholdUsesTheSettingsLanguageEvenForTheDefault() {
        val app = RuntimeEnvironment.getApplication()
        val context = app.createConfigurationContext(Configuration().apply { setLocale(Locale.forLanguageTag("ar-EG")) })
        val key = "pref_key_system_detailednetspeed_lowlevel"
        val slider = context.resources.getXml(R.xml.prefs_system_detailednetspeed).use { xml ->
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.START_TAG &&
                    xml.getAttributeValue("http://schemas.android.com/apk/res/android", "key") == key) break
            }
            assertEquals(XmlPullParser.START_TAG, xml.eventType)
            SeekBarPreference(context, xml).apply { this.key = key }
        }
        assertEquals("١ كيلوبايت/ث", slider.composeDisplay())
        slider.setValue(42)
        assertEquals("٤٢ كيلوبايت/ث", slider.composeDisplay())
    }

    @Test fun japaneseDurationsDistinguishMillisecondsFromSeconds() {
        val context = RuntimeEnvironment.getApplication()
            .createConfigurationContext(Configuration().apply { setLocale(Locale.JAPAN) })
        assertEquals("10 ミリ秒", context.getString(R.string.format_d_ms, 10))
        assertEquals("10 秒", context.getString(R.string.format_d_s, 10))
    }

    @Test fun unboundValueReadsTheSavedPreference() {
        prefs.put("pref_key_slider", 37)
        assertEquals(37, preference().getValue())
    }

    @Test fun settingAnUnboundSliderSavesItsNewValueInsteadOfTheDefault() {
        val slider = preference()
        slider.setValue(23, true)
        assertEquals(23, slider.getValue())
        assertEquals(23, prefs.getInt("pref_key_slider", -1))
        slider.setValue(46, true)
        assertEquals(46, prefs.getInt("pref_key_slider", -1))
    }

    @Test fun programmaticValueRetainsStepAndRangeWithoutAView() {
        val slider = preference(5)
        slider.setValue(23, true)
        assertEquals(25, slider.getValue())
        assertEquals(25, prefs.getInt("pref_key_slider", -1))
        slider.setValue(500, true)
        assertEquals(100, prefs.getInt("pref_key_slider", -1))
        slider.setValue(-20, true)
        assertEquals(0, prefs.getInt("pref_key_slider", -1))
    }

    @Test fun dependentRangeChangesKeepTheValueAndDoNotCommitUntilRequested() {
        prefs.put("pref_key_slider", 40)
        val slider = preference()
        slider.setMinValue(50)
        assertEquals(50, slider.getValue())
        assertEquals(40, prefs.getInt("pref_key_slider", -1))
        slider.setValue(60)
        assertEquals(60, slider.getValue())
        assertEquals(40, prefs.getInt("pref_key_slider", -1))
        slider.setValue(60, true)
        assertEquals(60, prefs.getInt("pref_key_slider", -1))
    }

    @Test fun externalWritesAndRestoreReplaceCachedAndUnsavedValues() {
        prefs.put("pref_key_slider", 37)
        val slider = preference()
        assertEquals(37, slider.getValue())
        prefs.put("pref_key_slider", 64)
        assertEquals(64, slider.getValue())
        slider.setValue(50)
        assertEquals(50, slider.getValue())
        prefs.replaceAndNotifyAll(mapOf("pref_key_slider" to 72))
        assertEquals(72, slider.getValue())
        prefs.replaceAndNotifyAll(emptyMap())
        assertEquals(10, slider.getValue())
        assertEquals(10, preference().getValue())
    }

    @Test fun successfulSaveDoesNotMaskLaterWritesOrRecreatedPreferences() {
        val slider = preference()
        repeat(20) { slider.setValue(it, true) }
        assertEquals(19, slider.getValue())
        assertEquals(19, preference().getValue())
        prefs.put("pref_key_slider", 81)
        assertEquals(81, slider.getValue())
        assertEquals(81, preference().getValue())
    }

    @Test fun invalidXmlStepFallsBackToSingleUnits() {
        for (step in listOf(0, -5)) {
            val slider = preference(step)
            slider.setValue(27, true)
            assertEquals(27, prefs.getInt("pref_key_slider", -1))
        }
    }

    @Test fun failedOrUnavailableWriterDoesNotRetainTheAttemptedValue() {
        prefs.put("pref_key_slider", 37)
        val slider = preference()
        AppHelper.appPrefs = object : SharedPreferences by prefs {
            override fun edit(): SharedPreferences.Editor = throw IllegalStateException("test write failure")
        }
        try {
            slider.setValue(65, true)
            org.junit.Assert.fail("write failure must propagate")
        } catch (_: IllegalStateException) { }
        assertEquals(37, slider.getValue())
        AppHelper.appPrefs = null
        slider.setValue(90, true)
        assertEquals(10, slider.getValue())
        AppHelper.appPrefs = prefs
        assertEquals(37, slider.getValue())
    }
}
