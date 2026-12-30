package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.widget.ImageView
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.installers.SecurityCenterInstaller
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy

class SideBarSampler(val view: View) : View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
    var starts = 0
    fun j(bounds: Rect) { if (!bounds.isEmpty) starts++ }
    override fun onViewAttachedToWindow(v: View) = Unit
    override fun onViewDetachedFromWindow(v: View) = Unit
    override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) = Unit
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SideBarSamplerTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
        MainModule.mPrefs["various_enable_expand_sidebar"] = true
        MainModule.mPrefs["various_swipe_expand_sidebar"] = true
    }

    @After fun cleanup() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    private fun install(hidden: String? = null) {
        val loader = object : ClassLoader(javaClass.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (name == hidden) throw ClassNotFoundException(name)
                return super.loadClass(name, resolve)
            }
        }
        val param = Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
            when (method.name) {
                "getClassLoader" -> loader
                "getPackageName", "getProcessName" -> "com.miui.securitycenter"
                else -> null
            }
        } as PackageReadyParam
        SecurityCenterInstaller.install(param)
    }

    @Test fun ambiguousHandlesKeepNativeBehavior() {
        install()
        assertTrue(FakeXposedInterface.recordedHooks.isEmpty())
    }

    @Test fun indianHandleFindsBothLifecycleCallbacksAndSampling() {
        install("x5.f")
        assertEquals(
            listOf("j", "onViewAttachedToWindow", "onViewDetachedFromWindow"),
            FakeXposedInterface.recordedHooks.map { it.executable.name }.sorted()
        )
    }

    @Test fun indonesianHandleOnlyStopsItsOwnSamplingWhileAttached() {
        install("v5.f")
        val handle = x5.f(app).apply { setBackgroundColor(Color.WHITE) }
        val other = ImageView(app).apply { setBackgroundColor(Color.WHITE) }
        val unrelated = SideBarSampler(other)
        fun SideBarSampler.attach(target: ImageView) = invokeRecordedRomHook(this, "onViewAttachedToWindow", listOf(target))
        fun SideBarSampler.start() = invokeRecordedRomHook(this, "j", listOf(Rect(0, 0, 10, 10)))
        fun receivers() = shadowOf(app).registeredReceivers.count {
            it.intentFilter.hasAction(GlobalActions.ACTION_PREFIX + "ShowSideBar")
        }
        val initial = receivers()
        unrelated.attach(other)
        unrelated.attach(handle)
        assertNotNull(other.background)
        assertNotNull(handle.background)
        handle.c.start()
        handle.c.attach(handle)
        try {
            handle.c.attach(handle)
            assertNull(handle.background)
            assertEquals(initial + 1, receivers())
            handle.c.start()
            unrelated.start()
            assertEquals(1, handle.c.starts)
            assertEquals(1, unrelated.starts)
        } finally {
            invokeRecordedRomHook(handle.c, "onViewDetachedFromWindow", listOf(handle))
        }
        assertEquals(initial, receivers())
        handle.c.start()
        assertEquals(2, handle.c.starts)
    }
}
