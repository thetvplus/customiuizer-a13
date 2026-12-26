package tv.withaibuild.customiuizer.mods

import android.app.Activity
import android.app.Application
import android.util.TypedValue
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.widget.TextView
import com.android.systemui.miui.volume.MiuiVolumeDialogImpl
import com.miui.home.launcher.Launcher
import com.miui.home.launcher.ShortcutInfo
import com.miui.home.launcher.ShortcutIcon
import com.miui.home.launcher.WallpaperUtils
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HostAppearanceHookTest {
    private val loader = javaClass.classLoader!!

    @Before fun install() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
    }

    @After fun release() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    private fun launcherParam() =
        Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
            when (method.name) {
                "getClassLoader" -> loader
                "getPackageName" -> "com.mi.android.globallauncher"
                else -> null
            }
        } as PackageReadyParam

    @Test fun renameKeepsTheDatabaseLabelAndTheLaunchersNullContextKey() {
        LauncherIconHooks.RenameShortcutsHook(launcherParam())
        Robolectric.buildActivity(Launcher::class.java).setup().use { activity ->
            val host = activity.get()
            val icon = ShortcutInfo()
            val clone = ShortcutInfo().apply { user = android.os.UserHandle(999) }
            val widget = ShortcutInfo().apply { app = false }
            host.mAllLoadedShortcut.addAll(listOf(widget, clone, icon))
            val key = "pref_key_launcher_renameapps_list:camera|camera.Main|${icon.user.hashCode()}"
            fun title(item: ShortcutInfo) = invokeRecordedRomHook(item, "getTitle", listOf(host))
            invokeRecordedRomHook(host, "onCreate", listOf(null)) { null }
            try {
                MainModule.mPrefs[key] = "Photos"
                ModuleHelper.handlePreferenceChanged(key)
                assertEquals(1, icon.refreshes)
                assertEquals("Photos", title(icon))
                assertEquals("Camera", icon.mLabel)
                assertEquals("key", invokeRecordedRomHook(icon, "getTitle", listOf(null)))
                assertEquals("Camera", title(widget))
                assertEquals("Camera", title(clone))
                assertEquals(0, clone.refreshes)
                icon.mLabel = "Updated"
                MainModule.mPrefs.remove(key)
                ModuleHelper.handlePreferenceChanged(key)
                assertEquals("Updated", title(icon))
                assertEquals(2, icon.refreshes)
            } finally {
                ModuleHelper.removePreferenceObserver("launcher.renameShortcuts", host)
            }
        }
    }

    @Test fun shortcutTitleUsesTheReturnedIconAndSkipsTheDelegatingOverload() {
        val pkg = launcherParam()
        MainModule.mPrefs["launcher_titlefontsize"] = 17
        LauncherIconHooks.TitleFontSizeHook(pkg)
        LauncherIconHooks.TitleShadowHook(pkg)
        val hooks = FakeXposedInterface.recordedHooks
        val factory = hooks.single { it.executable.name == "fromXml" }
        assertEquals(4, factory.executable.parameterCount)
        val title = TextView(RuntimeEnvironment.getApplication())
        val icon = ShortcutIcon().apply { mTitle = title }
        fun inflate() = factory.hook.intercept(FakeChain(factory.executable, null, listOf(0, null, null, null), icon, null))
        assertSame(icon, inflate())
        assertEquals(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17f, title.resources.displayMetrics), title.textSize, .01f)
        MainModule.mPrefs["launcher_titlefontsize"] = 5
        title.textSize = 12f
        val original = title.textSize
        inflate()
        assertEquals(original, title.textSize, 0f)
        val shadow = hooks.single { it.executable.declaringClass == WallpaperUtils::class.java }
        val color = shadow.hook.intercept(FakeChain(shadow.executable, null, emptyList(), 0x40223344, null)) as Int
        assertEquals(0x223344, color and 0xffffff)
        assertTrue(color ushr 24 > 0x40)
    }

    @Test fun volumeBlurFollowsRealShowsAndReleasesOnlyTheAffectedWindow() {
        val collapsed = "system_volumeblur_collapsed"
        val expanded = "system_volumeblur_expanded"
        MainModule.mPrefs[expanded] = 70
        SystemUIControlCenterHooks.BlurVolumeDialogBackgroundHook(loader)
        assertNull(FakeXposedInterface.findHook(MiuiVolumeDialogImpl::class.java.name, "showH"))
        Robolectric.buildActivity(Activity::class.java).setup().use { activity ->
            val window = activity.get().window
            val dialog = MiuiVolumeDialogImpl(null).apply { mWindow = window }
            fun update(collapsing: Boolean = false) = invokeRecordedRomHook(dialog, "updateDialogWindowH", listOf(collapsing))
            fun show() = invokeRecordedRomHook(dialog, "showVolumeDialogH", listOf(1))

            update()
            show()
            assertEquals(.2f, window.attributes.dimAmount, .001f)
            assertEquals(0, dialog.animations)
            dialog.mExpanded = true
            update()
            assertEquals(.7f, dialog.lastBlur, .001f)
            assertEquals(0f, window.attributes.dimAmount, 0f)
            update(collapsing = true)
            assertEquals(.2f, window.attributes.dimAmount, .001f)
            assertEquals(1f, dialog.lastBlur, 0f)

            dialog.mExpanded = false
            MainModule.mPrefs[collapsed] = 45
            update()
            assertEquals(.45f, dialog.lastBlur, .001f)
            assertEquals(0, window.attributes.flags and FLAG_NOT_FOCUSABLE)
            MainModule.mPrefs[collapsed] = 0
            val updates = dialog.updates
            show()
            assertEquals(updates + 1, dialog.updates)
            assertEquals(.2f, window.attributes.dimAmount, .001f)
            assertEquals(FLAG_NOT_FOCUSABLE, window.attributes.flags and FLAG_NOT_FOCUSABLE)
            assertEquals(0f, dialog.lastBlur, 0f)
            val released = dialog.animations
            show()
            assertEquals(released, dialog.animations)
            assertEquals(updates + 1, dialog.updates)

            MainModule.mPrefs[collapsed] = 35
            val failure = IllegalStateException("show failed")
            assertSame(failure, assertThrows(IllegalStateException::class.java) {
                invokeRecordedRomHook(dialog, "showVolumeDialogH", listOf(1)) { throw failure }
            })
            assertEquals(released, dialog.animations)
            show()
            assertEquals(.35f, dialog.lastBlur, .001f)
        }
    }
}
