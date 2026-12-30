package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import com.miui.home.launcher.Launcher
import com.miui.home.launcher.ShortcutInfo
import com.miui.home.recents.views.RecentsContainer
import com.miui.home.recents.views.TaskView
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class StickyWindowLauncherTest {
    private val action = GlobalActions.ACTION_PREFIX + "dismissRecentsWhenFreeWindowOpen"

    @Before fun setup() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        val loader = javaClass.classLoader!!
        val ready = Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
            if (method.name == "getClassLoader") loader else null
        } as PackageReadyParam
        LauncherSystemHooks.StickyFloatingWindowsLauncherHook(ready)
    }

    @After fun release() {
        SystemFreeformAndMultiWindowHooks.fwApps.clear()
        ModuleHelper.unregisterModuleReceiver("launcher.dismissRecentsReceiver")
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
    }

    private fun withLauncher(test: (Launcher) -> Unit) {
        Robolectric.buildActivity(Launcher::class.java).setup().use {
            val launcher = it.get()
            SystemFreeformAndMultiWindowHooks.unserializeFwApps(
                "org.example.extra:0.0:-|org.notes:0.8:1 2 300 400|com.android.camera:0.0:-")
            SystemFreeformAndMultiWindowHooks.storeFwAppsInSetting(launcher)
            test(launcher)
        }
    }

    @Test fun taskOptionsMatchTheWholePackageAndRetainNativeAnimationBranches() = withLauncher { launcher ->
        fun options(task: TaskView, animate: Boolean = true, remote: Boolean = true) =
            invokeRecordedRomHook(task, "getActivityOptions", listOf(launcher, animate, remote))
        for (pkg in listOf("org.example", "example.extra", "com.android.camera", "")) {
            val other = TaskView(launcher, pkg)
            assertSame(pkg, other.remote, options(other))
        }
        val task = TaskView(launcher, "org.notes")
        assertSame(task.local, options(task))
        assertSame(task.local, options(task, remote = false))
        assertSame(task.custom, options(task, animate = false))
        SystemFreeformAndMultiWindowHooks.fwApps.clear()
        SystemFreeformAndMultiWindowHooks.storeFwAppsInSetting(launcher)
        assertSame(task.remote, options(task))
    }

    @Test fun rememberedTaskUsesTheOriginalMethodAndPropagatesItsFailure() = withLauncher { launcher ->
        val task = TaskView(launcher, "org.example.extra")
        val failure = IllegalStateException("options")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(task, "getActivityOptions", listOf(launcher, true, true)) { throw failure }
        })
    }

    @Test fun nestedLaunchRestoresTheOuterTransitionAndReleasesItAfterFailure() = withLauncher { launcher ->
        fun remote() = invokeRecordedRomHook(launcher.mAppTransitionManager,
            "hasControlRemoteAppTransitionPermission", emptyList())
        fun launch(pkg: String, block: () -> Unit) {
            val intent = Intent().setComponent(ComponentName(pkg, "Main"))
            val run = launcher.PerformLaunchAction(intent)
            if (FakeXposedInterface.findHook(launcher.javaClass.name, "launch") != null) {
                invokeRecordedRomHook(launcher, "launch", listOf(ShortcutInfo(), View(launcher)))
            }
            invokeRecordedRomHook(run, "run", emptyList()) { block() }
        }
        assertEquals(true, remote())
        launch("org.example") { assertEquals(true, remote()) }
        val failure = IllegalStateException("launch")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            launch("org.notes") {
                assertEquals(false, remote())
                launch("org.other") { assertEquals(true, remote()) }
                assertEquals(false, remote())
                throw failure
            }
        })
        assertEquals(true, remote())
    }

    @Test fun onlyTheCurrentAttachedContainerCanDismissRecents() = withLauncher { launcher ->
        val root = FrameLayout(launcher)
        launcher.setContentView(root)
        fun receivers() = shadowOf(launcher.application).registeredReceivers.filter { it.intentFilter.hasAction(action) }
        fun attach(view: RecentsContainer) {
            if (view.parent == null) root.addView(view)
            invokeRecordedRomHook(view, "onAttachedToWindow", emptyList()) { null }
        }
        fun detach(view: RecentsContainer) {
            root.removeView(view)
            invokeRecordedRomHook(view, "onDetachedFromWindow", emptyList()) { null }
        }
        val old = RecentsContainer(launcher)
        val current = RecentsContainer(launcher)
        root.addView(old)
        val failure = IllegalStateException("attach")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(old, "onAttachedToWindow", emptyList()) { throw failure }
        })
        assertTrue(receivers().isEmpty())
        attach(old)
        val stale = receivers().single().broadcastReceiver
        attach(old)
        assertSame(stale, receivers().single().broadcastReceiver)
        attach(current)
        val active = receivers().single().broadcastReceiver
        detach(old)
        val message = Intent(action).putExtra("package", "org.notes")
        stale.onReceive(launcher, message)
        assertTrue(old.dismissed.isEmpty())
        active.onReceive(launcher, Intent("other").putExtra("package", "org.notes"))
        assertTrue(current.dismissed.isEmpty())
        active.onReceive(launcher, message)
        assertEquals(listOf("org.notes"), current.dismissed)
        detach(current)
        assertTrue(receivers().isEmpty())
        active.onReceive(launcher, message)
        assertEquals(1, current.dismissed.size)
        attach(old)
        assertEquals(1, receivers().size)
        stale.onReceive(launcher, message)
        assertTrue(old.dismissed.isEmpty())
        detach(old)
        assertTrue(receivers().isEmpty())
    }
}
