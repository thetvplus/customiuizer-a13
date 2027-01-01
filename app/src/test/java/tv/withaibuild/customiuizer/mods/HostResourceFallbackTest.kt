package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.content.ContextWrapper
import android.content.res.Resources
import android.view.ViewGroup
import android.widget.TextView
import com.android.systemui.miui.volume.MiuiVolumeTimerDrawableHelper
import com.android.systemui.miui.volume.TimerItem
import com.miui.home.launcher.ItemIcon
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface as Hooks
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HostResourceFallbackTest {
    private val app = RuntimeEnvironment.getApplication()
    private val sample = HostResources(app.resources)
    private val context = object : ContextWrapper(app) {
        override fun getResources() = sample
    }
    private val loader = javaClass.classLoader!!

    @Before fun install() {
        Hooks.reset()
        XposedHelpers.moduleInst = Hooks.create()
        MainModule.mPrefs = PrefMap()
    }

    @After fun reset() {
        Hooks.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    @Suppress("DEPRECATION")
    private class HostResources(base: Resources) : Resources(base.assets, base.displayMetrics, base.configuration) {
        var missing: String? = null
        var invalidReads = 0
        var badgeLookups = 0
        var badgeWidth = 40
        var seekWidth = 200f
        var margin = 6
        var bits = 8
        var min = 10
        var max = 255
        var unreadable = false

        override fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int {
            if (name == "icon_message_max_width") badgeLookups++
            if (name == missing) return 0
            return when (name) {
                "timer_off" -> 1
                "timer_30_minutes" -> 2
                "timer_1_hour" -> 3
                "miui_volume_timer_seelbar_width" -> 4
                "miui_volume_timer_seekbar_margin_left" -> 5
                "icon_message_max_width" -> 6
                "config_backlightBit" -> if (defPackage == "android.miui") 7 else 0
                "config_screenBrightnessSettingMinimum" -> if (defPackage == "android") 8 else 0
                "config_screenBrightnessSettingMaximum" -> if (defPackage == "android") 9 else 0
                else -> super.getIdentifier(name, defType, defPackage)
            }
        }

        private fun missingId(): Nothing {
            invalidReads++
            throw NotFoundException()
        }

        override fun getInteger(id: Int) = when (id) {
            0 -> missingId()
            7 -> bits
            8 -> min
            9 -> if (unreadable) throw NotFoundException() else max
            else -> super.getInteger(id)
        }

        override fun getString(id: Int) = when (id) {
            0 -> missingId()
            1 -> "off"
            else -> super.getString(id)
        }

        override fun getString(id: Int, vararg args: Any?) = when (id) {
            0 -> missingId()
            2 -> "${args.single()}m"
            3 -> "${args.single()}h"
            else -> super.getString(id, *args)
        }

        override fun getDimension(id: Int) = when (id) {
            0 -> missingId()
            4 -> seekWidth
            else -> super.getDimension(id)
        }

        override fun getDimensionPixelSize(id: Int) = when (id) {
            0 -> missingId()
            5 -> margin
            6 -> badgeWidth
            else -> super.getDimensionPixelSize(id)
        }
    }

    @Test fun invalidBacklightRangeNeverReusesAnEarlierClampOrChangesNativeResults() {
        val clamp = SystemDisplayAndWindowHooks.BrightnessClamp()
        MainModule.mPrefs["system_autobrightness_limitmin"] = true
        MainModule.mPrefs["system_autobrightness_min"] = 0
        fun brightness(native: Float): Float {
            val call = FakeChain(null, null, emptyList(), native, null)
            val result = clamp.intercept(call) as Float
            assertEquals(1, call.proceedCount)
            return result
        }
        fun nativeRange() {
            assertFalse(clamp.loadRange(sample))
            assertEquals(0f, brightness(0f), 0f)
            assertEquals(1.2f, brightness(1.2f), 0f)
        }
        for (missing in listOf("config_backlightBit", "config_screenBrightnessSettingMinimum",
            "config_screenBrightnessSettingMaximum")) {
            sample.missing = null
            assertTrue(clamp.loadRange(sample))
            assertEquals(9f / 254, brightness(0f), 0.00001f)
            assertEquals(-1f, brightness(-1f), 0f)
            sample.missing = missing
            nativeRange()
        }
        assertEquals(0, sample.invalidReads)
        sample.missing = null
        sample.unreadable = true
        nativeRange()
        sample.unreadable = false
        for (bits in listOf(-1, 0, 1, 31, 32, 40)) {
            sample.bits = bits
            nativeRange()
        }
        sample.bits = 8
        for ((min, max) in listOf(0 to 255, 10 to 10, 20 to 10, 10 to 256)) {
            sample.min = min
            sample.max = max
            nativeRange()
        }
        sample.min = 1
        sample.max = 1023
        sample.bits = 10
        MainModule.mPrefs["system_autobrightness_limitmax"] = true
        MainModule.mPrefs["system_autobrightness_max"] = 40
        assertTrue(clamp.loadRange(sample))
        assertEquals(1f / 12f, brightness(1f), 0.00001f)
    }

    @Test fun timerKeepsNativeTitlesUntilEveryStringIsAvailable() {
        SystemUIControlCenterHooks.VolumeTimerValuesRes(loader)
        val helper = MiuiVolumeTimerDrawableHelper(context)
        val original = helper.mTimeSegmentTitle
        for (missing in listOf("timer_off", "timer_30_minutes", "timer_1_hour")) {
            sample.missing = missing
            invokeRecordedRomHook(helper, "initTimerString", emptyList())
            assertSame(original, helper.mTimeSegmentTitle)
        }
        assertEquals(0, sample.invalidReads)
        sample.missing = null
        val error = IllegalStateException("host")
        assertSame(error, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(helper, "initTimerString", emptyList()) { throw error }
        })
        assertSame(original, helper.mTimeSegmentTitle)
        invokeRecordedRomHook(helper, "initTimerString", emptyList())
        assertEquals(listOf("off", "30m", "1h", "2h", "3h", "4h", "5h", "6h", "8h", "10h", "12h"),
            helper.mTimeSegmentTitle.toList())
    }

    @Test fun timerSupportsBothWidthSourcesAndDelegatesExactlyOnceForInvalidDimensions() {
        SystemUIControlCenterHooks.VolumeTimerValuesRes(loader)
        val hook = Hooks.recordedHooks.single { it.executable.name == "getTimePos" }
        val fuxi = TimerItem(context)
        val other = object : TimerItem(context) { @JvmField var mTimerSeekbarWidth = 4 }
        fun checkPosition(item: TimerItem, custom: Boolean) {
            val call = FakeChain(hook.executable, item, listOf(4), -1f, null)
            assertEquals(if (custom) 76f else -1f, hook.hook.intercept(call))
            assertEquals(if (custom) 0 else 1, call.proceedCount)
        }
        checkPosition(fuxi, true)
        sample.missing = "miui_volume_timer_seelbar_width"
        checkPosition(fuxi, false)
        checkPosition(other, true)
        other.mTimerSeekbarWidth = 0
        checkPosition(other, false)
        sample.missing = "miui_volume_timer_seekbar_margin_left"
        checkPosition(fuxi, false)
        assertEquals(0, sample.invalidReads)
        sample.missing = null
        for (bad in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            sample.seekWidth = bad
            checkPosition(fuxi, false)
        }
        sample.seekWidth = 200f
        sample.margin = -1
        checkPosition(fuxi, false)
    }

    private fun inflateBadge(): TextView {
        MainModule.mPrefs["launcher_iconscale"] = 225
        val param = Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
            when (method.name) {
                "getClassLoader" -> loader
                "getPackageName" -> "com.miui.home"
                else -> null
            }
        } as PackageReadyParam
        LauncherIconHooks.IconScaleHook(param)
        val badge = object : TextView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), 8)
            }
        }
        val icon = object : ItemIcon() {
            @JvmField val mIconContainer: ViewGroup? = null
            @JvmField val mMessage = badge
            @JvmField var mMessageAnimation = Runnable {}
        }
        val hook = Hooks.recordedHooks.single { it.executable.name == "onFinishInflate" }
        val call = FakeChain(hook.executable, icon, emptyList(), null, null)
        hook.hook.intercept(call)
        assertEquals(1, call.proceedCount)
        return badge
    }

    @Test fun badgeResolvesItsIdOnceButRereadsPixelsAfterConfigurationChanges() {
        val badge = inflateBadge()
        badge.text = "1"
        assertEquals(-10f, badge.translationX, 0f)
        sample.badgeWidth = 80
        badge.text = "12"
        assertEquals(-20f, badge.translationX, 0f)
        assertEquals(2f, badge.translationY, 0f)
        assertEquals(1, sample.badgeLookups)
    }

    @Test fun missingBadgeWidthDoesNotChangeHostLayout() {
        sample.missing = "icon_message_max_width"
        val badge = inflateBadge()
        badge.translationX = 7f
        badge.text = "1"
        badge.text = "2"
        assertEquals(0, sample.invalidReads)
        assertEquals(1, sample.badgeLookups)
        assertEquals(7f, badge.translationX, 0f)
    }

    @Test fun nonpositiveBadgeWidthDoesNotMoveText() {
        val badge = inflateBadge()
        for (width in listOf(0, -1)) {
            sample.badgeWidth = width
            badge.text = width.toString()
            assertEquals(0f, badge.translationY, 0f)
        }
    }
}
