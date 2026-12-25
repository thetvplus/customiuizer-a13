package tv.withaibuild.customiuizer.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsDiagnosticsHelpersTest {
    @Test
    fun getAnimationScale_returnsFallback_whenReflectionFails() {
        // In a JVM unit test the Android ServiceManager / WindowManagerService
        // classes are unavailable, so the method should fall back to 1.0f.
        assertEquals(1.0f, Helpers.getAnimationScale(0), 0.0f)
    }

    @Test
    fun settingsDiagnostics_failure_runsWithoutError() {
        // Smoke test that the logger can be invoked with a plain Throwable.
        // android.util.Log is a no-op in the unit-test environment, so the
        // assertion is simply that no exception escapes.
        SettingsDiagnostics.failure("test.operation", RuntimeException("expected"))
    }
}
