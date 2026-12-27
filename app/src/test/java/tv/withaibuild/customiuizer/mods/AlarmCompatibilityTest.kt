package tv.withaibuild.customiuizer.mods

import android.app.AlarmManager.AlarmClockInfo
import android.app.Application
import android.provider.Settings
import android.text.format.DateFormat
import com.android.systemui.statusbar.phone.MiuiPhoneStatusBarPolicy
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AlarmCompatibilityTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs = PrefMap<String, Any>()
    private val loader = javaClass.classLoader!!
    private val service by lazy {
        Class.forName("com.android.server.alarm.AlarmManagerService")
            .getConstructor(android.content.Context::class.java).newInstance(app)
    }
    private val original = AlarmClockInfo(123, null)

    @Before fun setUp() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = prefs
        prefs["various_alarmcompat"] = true
        prefs["various_alarmcompat_apps"] = setOf("com.example.alarm")
        prefs["system_statusbaricons_alarmn"] = 2
        write("time_12_24", "24")
    }

    @After fun tearDown() {
        ModuleHelper.clearModuleRegistration("systemui.alarmObserver")
        ModuleHelper.unregisterModuleReceiver("systemui.alarmReceiver")
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    private fun <T> param(type: Class<T>): T = type.cast(Proxy.newProxyInstance(loader, arrayOf(type)) { _, method, _ ->
        if (method.name == "getClassLoader") loader else null
    })!!

    private fun write(key: String, value: String?) {
        XposedHelpers.callStaticMethod(Settings.System::class.java, "putString", app.contentResolver, key, value)
    }

    private fun setting(text: String?) {
        write("next_alarm_clock_formatted", text)
        shadowOf(app.mainLooper).idle()
    }

    private fun setTime(time: Calendar): String {
        val locale = Locale.getDefault()
        val pattern = DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(app)) "EHm" else "Ehma")
        return SimpleDateFormat(pattern, locale).format(time.time).also(::setting)
    }

    private fun time(hours: Int) = Calendar.getInstance().apply {
        add(Calendar.HOUR_OF_DAY, hours)
        clear(Calendar.SECOND)
        clear(Calendar.MILLISECOND)
    }

    private fun installService() {
        shadowOf(app.packageManager).setNameForUid(12345, "com.example.alarm")
        shadowOf(app.packageManager).setNameForUid(112345, "com.example.alarm")
        ShadowBinder.setCallingUid(12345)
        Various.AlarmCompatServiceHook(param(SystemServerStartingParam::class.java))
    }

    private fun next(user: Int = 0) =
        invokeRecordedRomHook(service, "getNextAlarmClockImpl", listOf(user)) { original } as AlarmClockInfo?

    @Test fun selectedAppKeepsNativeSettingsWhenCompatibilityIsDisabledOrMissing() {
        Various.AlarmCompatHook("com.example.alarm")
        val record = FakeXposedInterface.recordedHooks.single { it.executable.name == "getStringForUser" }
        fun read(key: String = "next_alarm_formatted"): Any? {
            val chain = FakeChain(record.executable, null, listOf(app.contentResolver, key, 0), "original", null)
            return record.hook.intercept(chain).also { assertEquals(1, chain.proceedCount) }
        }
        setting("Wed 10:00")
        assertEquals("Wed 10:00", read())
        assertEquals("original", read("other"))
        prefs["various_alarmcompat_apps"] = emptySet<String>()
        assertEquals("original", read())
        prefs["various_alarmcompat_apps"] = setOf("com.example.alarm")
        prefs["various_alarmcompat"] = false
        assertEquals("original", read())
        prefs["various_alarmcompat"] = true
        setting(null)
        assertEquals("original", read())
    }

    @Test fun primaryAlarmNeverOverridesAnotherUserOrHostFailure() {
        val whenDue = time(1)
        setTime(whenDue)
        installService()
        assertEquals(whenDue.timeInMillis, next()?.triggerTime)
        assertSame(original, next(1))
        ShadowBinder.setCallingUid(112345)
        assertSame(original, next())
        ShadowBinder.setCallingUid(12345)
        val unchanged = AlarmClockInfo(whenDue.timeInMillis, null)
        assertSame(unchanged, invokeRecordedRomHook(service, "getNextAlarmClockImpl", listOf(0)) { unchanged })
        val failure = IllegalStateException("host")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(service, "getNextAlarmClockImpl", listOf(0)) { throw failure }
        })
        prefs["various_alarmcompat"] = false
        assertSame(original, next())
    }

    @Test fun malformedOrMissingClockDoesNotEraseTheNativeAlarm() {
        setting("not an alarm")
        installService()
        assertSame(original, next())
        setting(null)
        assertSame(original, next())
        setting("")
        assertNull(next())
    }

    @Test @Config(qualifiers = "ar-rEG")
    fun localizedWeekdayAndDigitsRoundTrip() {
        val due = time(26)
        for (clock in listOf("24", "12")) {
            write("time_12_24", clock)
            setTime(due)
            assertEquals(due.timeInMillis, ModuleHelper.getNextMIUIAlarmTime(app))
        }
    }

    @Test fun weekdayAndMinuteResolveToTheNextOccurrence() {
        val target = time(0).apply { add(Calendar.MINUTE, -1) }
        setTime(target)
        target.add(Calendar.DAY_OF_MONTH, 7)
        assertEquals(target.timeInMillis, ModuleHelper.getNextMIUIAlarmTime(app))
        write("time_12_24", "12")
        val due = time(8)
        val text = setTime(due)
        assertEquals(due.timeInMillis, ModuleHelper.getNextMIUIAlarmTime(app))
        setting("$text garbage")
        assertTrue(ModuleHelper.getNextMIUIAlarmTime(app) <= 0)
    }

    private fun policy(): MiuiPhoneStatusBarPolicy {
        val policy = MiuiPhoneStatusBarPolicy().apply { mContext = app }
        FakeXposedInterface.recordedHooks.single {
            it.executable is java.lang.reflect.Constructor<*> && it.executable.declaringClass == policy.javaClass
        }.intercept(policy)
        return policy
    }

    @Test fun bothIconControllersFollowTheirOwnPolicyWhenAlarmsAreCleared() {
        setTime(time(1))
        SystemStatusBarMoreHooks.HideIconsSelectiveAlarmHook(param(PackageReadyParam::class.java))
        val old = policy()
        old.mHasAlarm = true
        invokeRecordedRomHook(old, "onMiuiAlarmChanged", emptyList())
        val current = policy()
        current.mHasAlarm = true
        invokeRecordedRomHook(current, "onMiuiAlarmChanged", emptyList())
        old.mHasAlarm = false
        invokeRecordedRomHook(old, "onMiuiAlarmChanged", emptyList())
        setTime(time(6))
        assertEquals(false, current.mIconController.events.last())
        assertEquals(false, current.miuiDripLeftStatusBarIconController.events.last())
        val writes = current.mIconController.events.size
        setTime(time(7))
        assertEquals(writes, current.mIconController.events.size)
        current.mNextAlarmController.mCurrentUserId = 1
        setTime(time(8))
        assertEquals(true, current.mIconController.events.last())
        current.mNextAlarmController.mCurrentUserId = 0
        setTime(time(1))
        assertEquals(true, current.mIconController.events.last())
        assertEquals(true, current.miuiDripLeftStatusBarIconController.events.last())
        current.mHasAlarm = false
        invokeRecordedRomHook(current, "onMiuiAlarmChanged", emptyList())
        assertEquals(false, current.mIconController.events.last())
        assertEquals(false, current.miuiDripLeftStatusBarIconController.events.last())
    }
}
