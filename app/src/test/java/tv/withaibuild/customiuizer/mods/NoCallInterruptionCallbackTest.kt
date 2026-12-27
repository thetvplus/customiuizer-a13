package tv.withaibuild.customiuizer.mods

import android.media.AudioManager.AUDIOFOCUS_REQUEST_FAILED
import android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED
import com.android.server.TelephonyRegistry
import com.android.server.audio.AudioService
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.catalog.FeatureDispatcher
import tv.withaibuild.customiuizer.mods.catalog.FeatureInstallRegistry
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap

class NoCallInterruptionCallbackTest {
    private val audio = AudioService()
    private val selected = "com.player"
    private val prefs = PrefMap<String, Any>().apply {
        put("system_ignorecalls", true)
        put("system_ignorecalls_apps", setOf(selected))
    }
    private val previousPrefs = MainModule.mPrefs
    private val previousModule = XposedHelpers.moduleInst

    @Before fun setUp() {
        FeatureInstallRegistry.clearStatesForTesting()
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        assertTrue(FeatureDispatcher.installById("noCallInterruption", refinementRuntime(prefs)))
    }

    @After fun tearDown() {
        try {
            // Clear the process-wide focus owner through the same callback that sets it.
            focus(null)
        } finally {
            FakeXposedInterface.reset()
            FeatureInstallRegistry.clearStatesForTesting()
            XposedHelpers.moduleInst = previousModule
            MainModule.mPrefs = previousPrefs
        }
    }

    private fun focus(pkg: String?, result: Int = AUDIOFOCUS_REQUEST_GRANTED) {
        val request = listOf(null, 3, 1, 0, "MediaClient", pkg)
        var calls = 0
        assertEquals(result, invokeRecordedRomHook(audio, "requestAudioFocus", request) {
            calls++
            assertEquals(request, it)
            result
        })
        assertEquals(1, calls)
    }

    private fun assertRing(blocked: Boolean) {
        val request = listOf(null, 2, 1, 0, "AudioFocus_For_Phone_Ring_And_Calls", "com.android.phone")
        var calls = 0
        val result = invokeRecordedRomHook(audio, "requestAudioFocus", request) {
            calls++
            assertEquals(request, it)
            AUDIOFOCUS_REQUEST_FAILED
        }
        assertEquals(if (blocked) 0 else 1, calls)
        assertEquals(if (blocked) AUDIOFOCUS_REQUEST_GRANTED else AUDIOFOCUS_REQUEST_FAILED, result)
    }

    @Test fun ringDoesNotDisplaceTheSelectedOwnerButAnotherGrantDoes() {
        focus(selected)
        assertRing(blocked = true)
        assertRing(blocked = true)
        focus("com.other")
        assertRing(blocked = false)
    }

    @Test fun failedAndThrowingRequestsLeaveThePreviousOwnerIntact() {
        focus("com.other")
        focus(selected, AUDIOFOCUS_REQUEST_FAILED)
        assertRing(blocked = false)
        focus(selected)
        val failure = IllegalStateException("host failure")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(audio, "requestAudioFocus", listOf(null, 3, 1, 0, "Other", "com.other")) {
                throw failure
            }
        })
        assertRing(blocked = true)
    }

    @Test fun shortOverloadsKeepTheirOwnResultAndDoNotChangeFocus() {
        focus(selected)
        for (args in listOf(listOf("client", "other"), listOf("client", "other", "extra"))) {
            assertEquals(-1, invokeRecordedRomHook(audio, "requestAudioFocus", args))
            assertRing(blocked = true)
        }
    }

    @Test fun deselectingTheAppOrDisablingRestoresNativePhoneFocus() {
        focus(selected)
        prefs["system_ignorecalls_apps"] = emptySet<String>()
        assertRing(blocked = false)
        prefs["system_ignorecalls_apps"] = setOf(selected)
        assertRing(blocked = true)
        prefs["system_ignorecalls"] = false
        assertRing(blocked = false)
    }

    @Test fun onlySelectedCallEventsAreFilteredAndSubscriptionsRemainIntact() {
        val subscriptions = setOf(6, 36, 21)
        val listener = TelephonyRegistry.Record().apply {
            callingPackage = selected
            eventList = subscriptions
        }
        val forwarded = mutableListOf<Int>()
        fun matches(event: Int) = invokeRecordedRomHook(listener, "matchTelephonyCallbackEvent", listOf(event)) {
            val actual = it.single() as Int
            forwarded.add(actual)
            listener.matchTelephonyCallbackEvent(actual)
        }
        assertEquals(false, matches(6))
        assertEquals(false, matches(36))
        assertEquals(true, matches(21))
        assertEquals(listOf(21), forwarded)
        assertSame(subscriptions, listener.eventList)

        listener.callingPackage = "com.other"
        assertEquals(true, matches(36))
        listener.callingPackage = selected
        prefs["system_ignorecalls_apps"] = emptySet<String>()
        assertEquals(true, matches(6))
        prefs["system_ignorecalls_apps"] = setOf(selected)
        prefs["system_ignorecalls"] = false
        assertEquals(true, matches(36))
        listener.callback = null
        assertEquals(false, matches(6))
        assertEquals(listOf(21, 36, 6, 36, 6), forwarded)
        assertSame(subscriptions, listener.eventList)
    }
}
