package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.content.res.Configuration
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.android.systemui.statusbar.policy.NetworkSpeedController
import com.android.systemui.statusbar.views.NetworkSpeedView
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.modulePackageContext
import tv.withaibuild.customiuizer.utils.FakeXposedInterface as Hooks
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS")
class NetSpeedControllerTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val loader = javaClass.classLoader!!
    private val prefs = PrefMap<String, Any>()
    private val param = Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
        if (method.name == "getClassLoader") loader else null
    } as PackageReadyParam

    @Before fun setup() {
        Hooks.reset()
        XposedHelpers.moduleInst = Hooks.create()
        MainModule.mPrefs = prefs
        modulePackageContext = app
    }

    @After fun tearDown() {
        Hooks.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
        modulePackageContext = null
    }

    @Suppress("UNUSED_PARAMETER")
    private class SplitMeter(context: android.content.Context) : LinearLayout(context) {
        @JvmField val mNetworkSpeedNumberText = TextView(context)
        @JvmField val mNetworkSpeedUnitText = TextView(context)
        fun setNetworkSpeed(number: String, unit: String) {}
        fun onDensityOrFontScaleChanged() {}
    }

    @Test fun splitMeterHidesTheUnitViewOnlyAfterBothLinesReachTheNumberView() {
        NetworkSpeedStyle.install(SplitMeter::class.java)
        val meter = SplitMeter(app)
        val number = meter.mNetworkSpeedNumberText
        val unit = meter.mNetworkSpeedUnitText
        val lp = LinearLayout.LayoutParams(-2, -1)
        meter.layoutParams = lp
        number.setSingleLine(true)
        number.setPaddingRelative(2, 3, 4, 5)
        prefs["system_detailednetspeed_fakedualrow"] = true
        prefs["system_netspeed_leftmargin"] = 8
        prefs["system_netspeed_fixedcontent_width"] = 42
        val density = number.resources.displayMetrics.density
        fun bind(value: String, suffix: String) {
            invokeRecordedRomHook(meter, "setNetworkSpeed", listOf(value, suffix))
        }
        bind("1", "KB/s")
        assertEquals(View.VISIBLE, unit.visibility)
        assertSame(lp, meter.layoutParams)
        assertEquals((42 * density).toInt(), lp.width)
        assertEquals((4 * density).toInt(), number.paddingStart)
        assertEquals(3, number.paddingTop)
        assertEquals(5, number.paddingBottom)
        bind("1\nKB/s", "")
        assertEquals(View.GONE, unit.visibility)
        assertEquals(2, number.maxLines)
        assertEquals(8 * density, number.textSize, 0.01f)
        number.maxLines = 5
        bind("2\nMB/s", "")
        assertEquals(5, number.maxLines)
        invokeRecordedRomHook(meter, "onDensityOrFontScaleChanged", emptyList()) {
            number.textSize = 22f
            null
        }
        assertEquals(2, number.maxLines)
        assertEquals(8 * density, number.textSize, 0.01f)
        bind("", "")
        assertEquals(View.GONE, unit.visibility)
        bind("2", "KB/s")
        assertEquals(View.VISIBLE, unit.visibility)
        assertEquals(1, number.maxLines)
    }

    @Test fun singleTextMeterNeverStylesAnUnrelatedReadingOrAFailedSetter() {
        NetworkSpeedStyle.install(NetworkSpeedView::class.java)
        val meter = NetworkSpeedView(app)
        meter.maxLines = 1
        val args = listOf("2\nK")
        meter.tag = "slot_text_icon"
        invokeRecordedRomHook(meter, "setNetworkSpeed", args)
        assertEquals(1, meter.maxLines)
        meter.tag = null
        val failure = IllegalStateException("setter")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(meter, "setNetworkSpeed", args) { throw failure }
        })
        assertEquals(1, meter.maxLines)
        invokeRecordedRomHook(meter, "setNetworkSpeed", args)
        assertEquals(2, meter.maxLines)
    }

    @Test fun formatterUsesRealArrayResultHonorsThresholdAndKeepsFailures() {
        SystemUIStatusBarHooks.FormatNetworkSpeedHook(param)
        val hook = Hooks.recordedHooks.single()
        val input = arrayOf("1.00", "KB/s")
        fun format(bytes: Long, failure: Throwable? = null): Any? {
            val chain = FakeChain(hook.executable, null, listOf(app, bytes), input, failure)
            return hook.hook.intercept(chain).also { assertEquals(1, chain.proceedCount) }
        }
        prefs["system_detailednetspeed_low"] = true
        prefs["system_detailednetspeed_fakedualrow"] = true
        assertArrayEquals(arrayOf("", ""), format(1023) as Array<*>)
        assertArrayEquals(arrayOf("1.00\nKB/s", ""), format(1024) as Array<*>)
        prefs["system_detailednetspeed_secunit"] = true
        assertArrayEquals(arrayOf("1.00\nK", ""), format(1024) as Array<*>)
        prefs["system_detailednetspeed_lowlevel"] = Int.MAX_VALUE
        assertArrayEquals(arrayOf("", ""), format(1024) as Array<*>)
        assertArrayEquals(arrayOf("1.00", "KB/s"), input)
        val failure = IllegalStateException("host")
        assertSame(failure, assertThrows(IllegalStateException::class.java) { format(0L, failure) })
    }

    @Test fun onlyTheNormalFourSecondDelayChangesAndInvalidPreferencesKeepIt() {
        SystemUIStatusBarHooks.NetSpeedIntervalHook(param)
        val owner = NetworkSpeedController(app, app.mainLooper, null)
        fun delay(value: Long) = invokeRecordedRomHook(owner, "postUpdateNetworkSpeedDelay", listOf(value)) { it.single() }
        for (invalid in listOf(-1, 0, 4, 11, Int.MAX_VALUE)) {
            prefs["system_netspeedinterval"] = invalid
            assertEquals(4000L, delay(4000L))
        }
        prefs["system_netspeedinterval"] = 2
        assertEquals(0L, delay(0L))
        assertEquals(2000L, delay(4000L))
        assertEquals(500L, delay(500L))
    }

    @Test fun detailedUpdatesIgnoreOtherOverloadsAndReleaseTheOwnerOnClear() {
        SystemUIStatusBarHooks.DetailedNetSpeedHook(param)
        assertEquals(listOf("updateText", "updateNetworkSpeed"), Hooks.recordedHooks.map { it.executable.name })
        val owner = NetworkSpeedController(app, app.mainLooper, null)
        val other = NetworkSpeedController(app, app.mainLooper, null)
        val input = arrayOf("1.00", "KB/s")
        fun text(controller: NetworkSpeedController, value: Array<String>) =
            invokeRecordedRomHook(controller, "updateText", listOf(value)) { it.single() }
        assertSame(input, text(owner, input))
        invokeRecordedRomHook(owner, "updateNetworkSpeed", emptyList())
        assertSame(input, text(other, input))
        assertArrayEquals(arrayOf("0.0KB/s△\n0.0KB/s▽", ""), text(owner, input) as Array<*>)
        val clear = arrayOf("", "")
        assertSame(clear, text(owner, clear))
        assertSame(input, text(owner, input))
    }

    @Test fun failedSamplingHookRollsBackDisplayHook() {
        Hooks.failHook("updateNetworkSpeed")
        SystemUIStatusBarHooks.DetailedNetSpeedHook(param)
        assertTrue(Hooks.recordedHooks.isEmpty())
    }

    @Test fun decimalAndIntegerRatesFollowLocaleChangesAndKeepSlowArrows() {
        val en = NetworkSpeedText.Formatter.forContext(app, null)
        assertSame(en, NetworkSpeedText.Formatter.forContext(app, en))
        assertEquals("1.5KB/s▲", en.line(1536, true, 1024, false, false, 2))
        assertEquals("1.0M▽", en.line(1048576, false, 1048577, false, true, 2))
        assertEquals("", en.line(1023, false, 1024, true, true, 3))
        assertEquals("1.0K ⛊", en.line(1024, false, 1024, true, true, 3))
        val ar = app.createConfigurationContext(Configuration().apply { setLocale(Locale.forLanguageTag("ar-EG")) })
        val formatter = NetworkSpeedText.Formatter.forContext(ar, en)
        assertNotSame(en, formatter)
        assertEquals("١٫٥KB/s", formatter.line(1536, true, 1024, false, false, 1))
        assertEquals("١٢٣K", formatter.line(123L * 1024, false, 1024, false, true, 1))
    }
}
