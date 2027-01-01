package tv.withaibuild.customiuizer.subs

import android.os.Bundle
import tv.withaibuild.customiuizer.SubFragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [33], application = android.app.Application::class)
class B1MigrationInteropTest {

    private val loader: ClassLoader
        get() = javaClass.classLoader ?: error("ClassLoader unavailable")

    @Test
    fun controlsCanBeInstantiatedAndExtendsSubFragment() {
        val cls = Class.forName("tv.withaibuild.customiuizer.subs.Controls")
        assertTrue(SubFragment::class.java.isAssignableFrom(cls))
        assertNotNull(cls.getDeclaredConstructor().newInstance())
    }

    @Test
    fun controlsHasExpectedLifecycleMethods() {
        val cls = Class.forName("tv.withaibuild.customiuizer.subs.Controls")
        cls.getDeclaredMethod("onCreatePreferences", Bundle::class.java, String::class.java)
        cls.getDeclaredMethod("onViewCreated", android.view.View::class.java, Bundle::class.java)
    }

    @Test
    fun launcherCanBeInstantiatedAndExtendsSubFragment() {
        val cls = Class.forName("tv.withaibuild.customiuizer.subs.Launcher")
        assertTrue(SubFragment::class.java.isAssignableFrom(cls))
        assertNotNull(cls.getDeclaredConstructor().newInstance())
    }

    @Test
    fun launcherHasExpectedLifecycleMethods() {
        val cls = Class.forName("tv.withaibuild.customiuizer.subs.Launcher")
        cls.getDeclaredMethod("onCreatePreferences", Bundle::class.java, String::class.java)
        cls.getDeclaredMethod("onViewCreated", android.view.View::class.java, Bundle::class.java)
    }

    @Test
    fun detailPageFactoriesRetainControllerTypesAndCreateFreshPages() {
        val pages = tv.withaibuild.customiuizer.SettingsPages.details
        assertEquals(24, pages.size)
        assertTrue(pages.single { it.entry == "pref_key_system_vpnauto_cat" }.create() is System_VpnAutoSwitch)
        for (page in pages) {
            val first = page.create()
            val second = page.create()
            assertNotSame("navigation must not reuse old Fragment state", first, second)
            assertTrue(SubFragment::class.java.isAssignableFrom(first.javaClass))
            assertTrue(first.javaClass.name.startsWith("tv.withaibuild.customiuizer."))
        }
    }

    @Test
    fun subFragmentOpenColorSelectorMethodStillReferencesColorSelector() {
        val preferenceCls = Class.forName("androidx.preference.Preference", false, loader)
        val subFragmentCls = Class.forName("tv.withaibuild.customiuizer.SubFragment", false, loader)
        val method = subFragmentCls.getDeclaredMethod("doOpenColorSelector", preferenceCls)
        assertEquals("void", method.returnType.name)
    }
}
