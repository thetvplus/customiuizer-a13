package tv.withaibuild.customiuizer.mods

import com.android.server.wm.ActivityStarter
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

class OpenAppInFreeFormCallbackTest {
    @Before fun setUp() {
        FeatureInstallRegistry.clearStatesForTesting()
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
    }

    @After fun tearDown() {
        FeatureInstallRegistry.clearStatesForTesting()
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    @Test fun onlyTheNativeRequestOverloadIsHookedAndIncompleteRequestsPassThrough() {
        val prefs = PrefMap<String, Any>()
        prefs["system_fw_forcein_actionsend"] = true
        assertTrue(FeatureDispatcher.installById("openAppInFreeForm", refinementRuntime(prefs)))
        val method = FakeXposedInterface.recordedHooks.single().executable
        assertEquals(ActivityStarter.Request::class.java, method.parameterTypes.single())
        val starter = ActivityStarter()
        for (request in listOf(null, ActivityStarter.Request())) {
            var calls = 0
            val result = invokeRecordedRomHook(starter, "executeRequest", listOf(request)) { args ->
                calls++
                assertSame(request, args.single())
                17
            }
            assertEquals(17, result)
            assertEquals(1, calls)
        }
    }
}
