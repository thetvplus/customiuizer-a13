package tv.withaibuild.customiuizer.installers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemUiRestartGuardTest {

    @Test
    fun differenceUnderWindow_isWithinGuard() {
        assertTrue(SystemUiInstaller.isWithinSystemUiRestartGuard(1000L, 10999L))
    }

    @Test
    fun guardEndsAtTenSeconds() {
        assertTrue(SystemUiInstaller.isWithinSystemUiRestartGuard(1_000L, 1_000L))
        assertFalse(SystemUiInstaller.isWithinSystemUiRestartGuard(1_000L, 11_000L))
    }

    @Test
    fun missingTimeAndClockRollbackDoNotDisableFeatures() {
        assertFalse(SystemUiInstaller.isWithinSystemUiRestartGuard(0L, 1L))
        assertFalse(SystemUiInstaller.isWithinSystemUiRestartGuard(1_000L, 500L))
        assertFalse(SystemUiInstaller.isWithinSystemUiRestartGuard(Long.MAX_VALUE, 1_000L))
        assertFalse(SystemUiInstaller.isWithinSystemUiRestartGuard(Long.MIN_VALUE, 1_000L))
    }
}
