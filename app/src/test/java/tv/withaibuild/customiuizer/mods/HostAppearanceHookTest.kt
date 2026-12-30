package tv.withaibuild.customiuizer.mods

import android.animation.ValueAnimator
import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.util.TypedValue
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.widget.TextView
import com.android.systemui.miui.volume.MiuiVolumeDialogImpl
import com.android.systemui.shared.recents.model.GroupedRecentTaskInfoCompat
import com.android.systemui.shared.recents.system.ActivityManagerWrapper
import com.miui.home.launcher.DeviceConfig
import com.miui.home.launcher.Launcher
import com.miui.home.launcher.LauncherState
import com.miui.home.launcher.common.BlurUtils
import com.miui.home.recents.GestureStubView
import com.miui.home.recents.util.RectFSpringAnim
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

    private fun launcherParam(pkg: String = "com.mi.android.globallauncher") =
        Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
            when (method.name) {
                "getClassLoader" -> loader
                "getPackageName" -> pkg
                else -> null
            }
        } as PackageReadyParam

    @Test fun recentsFilterUsesTheBaseIntentOnlyWhenTheTopActivityIsMissing() {
        LauncherSystemHooks.HideFromRecentsHook(launcherParam("com.miui.home"))
        val wrapper = ActivityManagerWrapper()
        val task = ActivityManager.RecentTaskInfo()
        val group = GroupedRecentTaskInfoCompat(task)
        fun hidden() = invokeRecordedRomHook(wrapper, "needRemoveTask", listOf(group))
        MainModule.mPrefs["system_hidefromrecents_apps"] = setOf("org.example")
        assertEquals(false, hidden())
        task.baseIntent = Intent().setComponent(ComponentName("org.example", "Base"))
        assertEquals(true, hidden())
        task.topActivity = ComponentName("org.example.other", "Top")
        assertEquals(false, hidden())
        task.topActivity = ComponentName("org.example", "Top")
        assertEquals(true, hidden())
        MainModule.mPrefs["system_hidefromrecents_apps"] = emptySet<String>()
        assertEquals(false, hidden())
    }

    @Test fun recentsFilterKeepsTheLaunchersDecisionAndException() {
        LauncherSystemHooks.HideFromRecentsHook(launcherParam("com.miui.home"))
        val wrapper = ActivityManagerWrapper()
        val group = GroupedRecentTaskInfoCompat(ActivityManager.RecentTaskInfo().apply {
            topActivity = ComponentName("org.example", "Top")
        })
        MainModule.mPrefs["system_hidefromrecents_apps"] = setOf("org.example")
        val failure = IllegalStateException("launcher")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(wrapper, "needRemoveTask", listOf(group)) { throw failure }
        })
        MainModule.mPrefs["system_hidefromrecents_apps"] = setOf("org.other")
        assertEquals(true, invokeRecordedRomHook(wrapper, "needRemoveTask", listOf(group)) { true })
        assertEquals(false, invokeRecordedRomHook(wrapper, "needRemoveTask", listOf(GroupedRecentTaskInfoCompat(null))))
    }

    @Test fun sideGesturesUseFreshDensityAndTheRotatedDisplayInsteadOfThePreviousWindow() {
        Controls.BackGestureAreaHeightHook(launcherParam())
        Controls.BackGestureAreaWidthHook(launcherParam())
        val stub = GestureStubView()
        MainModule.mPrefs["controls_fsg_width"] = 150
        repeat(2) {
            invokeRecordedRomHook(stub, "initScreenSizeAndDensity", emptyList())
            assertEquals(30, stub.mGestureStubDefaultSize)
            assertEquals(36, stub.mGestureStubSize)
        }
        val window = stub.getGestureStubWindowParam()
        fun height(): Int {
            invokeRecordedRomHook(stub, "getGestureStubWindowParam", emptyList()) { window }
            return window.height
        }
        window.height = 2400
        MainModule.mPrefs["controls_fsg_coverage"] = 75
        assertEquals(1800, height())
        assertEquals(1800, height())
        stub.mRotation = 1
        assertEquals(810, height())
        stub.mGestureStubPos = 2
        window.height = 24
        assertEquals(24, height())
        stub.mGestureStubPos = 1
        MainModule.mPrefs["controls_fsg_coverage"] = 60
        window.height = 1080
        assertEquals(1080, height())
    }

    @Test fun recentsOnlyModifiesItsOwnWindowWhileTheNativeCallIsActive() {
        LauncherAnimationHooks.RecentsBlurRatioHook(launcherParam())
        MainModule.mPrefs["system_recents_blur"] = 50
        Robolectric.buildActivity(Launcher::class.java).setup().use { first ->
            Robolectric.buildActivity(Launcher::class.java).setup().use { second ->
                val host = first.get()
                fun blur(activity: Activity, value: Float = 1f) =
                    invokeRecordedRomHook(BlurUtils, "fastBlur", listOf(value, activity.window, false)) { it[0] }
                fun progress() = invokeRecordedRomHook(BlurUtils, "fastBlurWhenUseCompleteRecentsBlur",
                    listOf(host, 0.8f, false)) { it[1] }
                fun reset(activity: Activity, body: () -> Any?) =
                    invokeRecordedRomHook(BlurUtils, "fastBlurWhenGestureResetTaskView", listOf(activity, false)) { body() }
                reset(host) { null }
                assertEquals(1f, blur(host))
                val failure = IllegalStateException("launcher")
                assertSame(failure, assertThrows(IllegalStateException::class.java) {
                    invokeRecordedRomHook(BlurUtils, "fastBlurWhenEnterRecents", listOf(host, LauncherState(), true)) {
                        assertEquals(0.5f, blur(host))
                        assertEquals(1f, blur(second.get()))
                        assertEquals(0f, blur(host, 0f))
                        reset(second.get()) { assertEquals(1f, blur(host)) }
                        assertEquals(0.5f, blur(host))
                        throw failure
                    }
                })
                assertEquals(1f, blur(host))
                assertEquals(0.4f, progress())
                host.folder = true
                assertEquals(0.8f, progress())
                MainModule.mPrefs["system_recents_blur"] = 100
                assertEquals(1f, reset(host) { blur(host) })
            }
        }
    }

    @Test fun multiWindowKeepsTaskExclusionsAndLeavesUnrelatedCallsAlone() {
        SystemFreeformAndMultiWindowHooks.MultiWindowPlusHook(launcherParam("com.miui.home"))
        val task = com.android.systemui.shared.recents.model.Task()
        val menu = com.miui.home.recents.views.RecentMenuView(task)
        fun split() = invokeRecordedRomHook(menu, "isSupportMultiWindow", emptyList())
        assertEquals(true, split())
        task.grouped = true
        assertEquals(false, split())
        task.grouped = false
        task.key.isWorldCirculate = true
        assertEquals(false, split())

        val utils = com.miui.home.launcher.RecentsAndFSGestureUtils
        fun allowed(pkg: String) = invokeRecordedRomHook(utils, "canTaskEnterSmallWindow", listOf(null, pkg, 1, 0))
        val args = listOf(null, task, "camera", 1, 0)
        assertEquals(false, invokeRecordedRomHook(utils, "canTaskEnterSmallWindow", args) { false })
        task.key.isWorldCirculate = false
        assertEquals(true, invokeRecordedRomHook(utils, "canTaskEnterSmallWindow", args) {
            assertEquals(false, allowed("maps"))
            allowed("camera")
        })
        assertEquals(false, allowed("camera"))
        try {
            DeviceConfig.selecting = true
            assertEquals(false, split())
            assertEquals(true, invokeRecordedRomHook(task, "isSupportSplit", emptyList()))
            DeviceConfig.selecting = false
            DeviceConfig.supportsSplit = false
            assertEquals(false, split())
            assertEquals(false, invokeRecordedRomHook(utils, "canTaskEnterSmallWindow", args) { allowed("camera") })
        } finally {
            DeviceConfig.selecting = false
            DeviceConfig.supportsSplit = true
        }
    }

    @Test fun recentsWallpaperScaleDoesNotChangeLauncherWidePolicy() {
        MainModule.mPrefs["system_recents_disable_wallpaperscale"] = true
        LauncherAnimationHooks.DisableLauncherWallpaperScale(launcherParam())
        Robolectric.buildActivity(Launcher::class.java).setup().use { activity ->
            val host = activity.get()
            val overview = com.miui.home.recents.OverviewState()
            var calls = 0
            fun zoom(inward: Boolean) = invokeRecordedRomHook(host, "animateWallpaperZoom", listOf(inward)) { calls++ }
            invokeRecordedRomHook(overview, "onStateEnabled", listOf(host)) {
                zoom(true)
                assertEquals(0, calls)
                zoom(false)
                assertEquals(1, calls)
            }
            zoom(true)
            assertEquals(2, calls)
        }
    }

    @Test fun springInitializationRestoresTheReusedInstanceOnSuccessAndFailure() {
        LauncherAnimationHooks.FixAnimHook(launcherParam())
        val rect = RectFSpringAnim()
        val setScale = ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
        val original = ValueAnimator.getDurationScale()
        try {
            setScale.invoke(null, 2f)
            val failure = IllegalStateException("animation")
            assertSame(failure, assertThrows(IllegalStateException::class.java) {
                invokeRecordedRomHook(rect, "initAllAnimations", emptyList()) {
                    assertEquals(15f, rect.mRatioStiffness, 0f)
                    throw failure
                }
            })
            assertEquals(60f, rect.mRatioStiffness, 0f)
            repeat(2) {
                invokeRecordedRomHook(rect, "initAllAnimations", emptyList()) {
                    assertEquals(2.5f, rect.mCenterXStiffness, 0f)
                }
                assertEquals(10f, rect.mCenterXStiffness, 0f)
            }
        } finally {
            setScale.invoke(null, original)
        }
    }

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
