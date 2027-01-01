package tv.withaibuild.customiuizer.mods

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherSystemHooksTest {

    @Test
    fun floatingWindowBlocklistMatchesOnlyExactPackages() {
        assertTrue(StickyWindowSettings.isBlocked("com.miui.securitycenter"))
        assertTrue(StickyWindowSettings.isBlocked("com.miui.home"))
        assertTrue(StickyWindowSettings.isBlocked("com.android.camera"))
        assertFalse(StickyWindowSettings.isBlocked("com.android.camera.extra"))
        assertFalse(StickyWindowSettings.isBlocked("com.example.app"))
    }
}
