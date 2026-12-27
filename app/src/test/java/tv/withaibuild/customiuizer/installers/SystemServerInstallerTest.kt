package tv.withaibuild.customiuizer.installers

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.utils.PrefMap

/**
 * Tests for [SystemServerInstaller] safety boundaries.
 */
class SystemServerInstallerTest {

    private val originalPrefs = PrefMap<String, Any>()

    @Before
    fun setUp() {
        MainModule.mPrefs = originalPrefs
    }

    @After
    fun tearDown() {
        MainModule.mPrefs = PrefMap()
    }

    private fun setThrowingAction(error: Throwable) {
        originalPrefs["controls_backlong_action"] = object : Number() {
            override fun toInt(): Int = throw error
            override fun toByte() = toInt().toByte()
            override fun toDouble() = toInt().toDouble()
            override fun toFloat() = toInt().toFloat()
            override fun toLong() = toInt().toLong()
            override fun toShort() = toInt().toShort()
        }
    }

    @Test
    fun needGlobalActions_rethrowsOutOfMemoryError() {
        setThrowingAction(OutOfMemoryError("test"))
        try {
            SystemServerInstaller.needGlobalActions()
            fail("expected OutOfMemoryError to be rethrown")
        } catch (e: OutOfMemoryError) {
            assertTrue("OutOfMemoryError rethrown", e.message == "test")
        }
    }

    @Test
    fun needGlobalActions_rethrowsStackOverflowError() {
        setThrowingAction(StackOverflowError("test"))
        try {
            SystemServerInstaller.needGlobalActions()
            fail("expected StackOverflowError to be rethrown")
        } catch (e: StackOverflowError) {
            assertTrue("StackOverflowError rethrown", e.message == "test")
        }
    }

    @Test
    fun needGlobalActions_rethrowsInternalError() {
        setThrowingAction(InternalError("test"))
        try {
            SystemServerInstaller.needGlobalActions()
            fail("expected InternalError to be rethrown")
        } catch (e: InternalError) {
            assertTrue("InternalError rethrown", e.message == "test")
        }
    }

    @Test
    fun needGlobalActions_rethrowsThreadDeath() {
        setThrowingAction(ThreadDeath())
        try {
            SystemServerInstaller.needGlobalActions()
            fail("expected ThreadDeath to be rethrown")
        } catch (e: ThreadDeath) {
            // expected
        }
    }

    @Test
    fun needGlobalActions_rethrowsWrappedOutOfMemoryError() {
        val oom = OutOfMemoryError("wrapped")
        setThrowingAction(RuntimeException(oom))
        try {
            SystemServerInstaller.needGlobalActions()
            fail("expected wrapped OutOfMemoryError to be rethrown")
        } catch (e: OutOfMemoryError) {
            assertSame(oom, e)
        }
    }

    @Test
    fun needGlobalActions_swallowsRuntimeException() {
        setThrowingAction(RuntimeException("test"))
        assertFalse("runtime exception is logged and path returns false", SystemServerInstaller.needGlobalActions())
    }

    @Test
    fun standaloneSleepAndWakeActionsInstallTheirReceiver() {
        for (key in listOf("system_dttosleep", "controls_fingerprintscreen")) {
            originalPrefs[key] = true
            assertTrue(key, SystemServerInstaller.needGlobalActions())
            originalPrefs[key] = false
            assertFalse(key, SystemServerInstaller.needGlobalActions())
        }
    }

    @Test
    fun restoredActionUsesTheSameConversionAsDispatch() {
        for (value in listOf("5", 5L, "1", "invalid")) {
            originalPrefs["controls_backlong_action"] = value
            val enabled = originalPrefs.getInt("controls_backlong_action", 1) > 1
            assertTrue("server $value", enabled == SystemServerInstaller.needGlobalActions())
            assertTrue("systemui $value", enabled == SystemUiInstaller.hasAnySystemUiStartupFeature(originalPrefs))
        }
    }

    @Test
    fun needGlobalActions_returnsTrueForActionPreference() {
        val prefs = PrefMap<String, Any>()
        prefs["controls_backlong_action"] = 2
        MainModule.mPrefs = prefs
        assertTrue("action preference greater than 1 triggers global actions", SystemServerInstaller.needGlobalActions())
    }

    @Test
    fun needGlobalActions_mediaFallbackTrueWithPlayerApps() {
        val prefs = PrefMap<String, Any>()
        prefs["controls_volumemedia_up"] = 87
        prefs["controls_mediaplayer_apps"] = setOf("com.spotify.music")
        MainModule.mPrefs = prefs
        assertTrue("media key enabled with player apps triggers global actions", SystemServerInstaller.needGlobalActions())
    }

    @Test
    fun needGlobalActions_mediaFallbackFalseWithoutPlayerApps() {
        val prefs = PrefMap<String, Any>()
        prefs["controls_volumemedia_up"] = 87
        prefs["controls_mediaplayer_apps"] = setOf<String>()
        MainModule.mPrefs = prefs
        assertFalse("media key enabled without player apps does not trigger global actions", SystemServerInstaller.needGlobalActions())
    }

    @Test
    fun needGlobalActions_mediaFallbackPreservedWhenPreferencesThrow() {
        setThrowingAction(IllegalStateException("invalid action"))
        originalPrefs["controls_volumemedia_up"] = 87
        originalPrefs["controls_mediaplayer_apps"] = setOf("com.spotify.music")
        assertTrue(SystemServerInstaller.needGlobalActions())
    }
}
