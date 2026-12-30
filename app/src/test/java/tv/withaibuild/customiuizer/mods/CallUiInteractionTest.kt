package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.content.ComponentName
import android.os.Handler
import com.android.incallui.InCallPresenter
import com.android.incallui.InCallPresenter.InCallState
import com.android.systemui.statusbar.StatusBarStateControllerImpl
import com.android.systemui.statusbar.policy.NetworkSpeedController
import com.miui.systemui.util.MiuiActivityUtil
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import miui.process.ForegroundInfo
import miui.process.ProcessManager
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
import tv.withaibuild.customiuizer.installers.PhoneInstaller
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.HookUtils
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CallUiInteractionTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val loader = javaClass.classLoader!!
    private val prefs = PrefMap<String, Any>()
    private val param = Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
        if (method.name == "getClassLoader") loader else null
    } as PackageReadyParam

    @Before fun setUp() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = prefs
        prefs["various_showcallui"] = "3"
        prefs["various_answerinheadup"] = true
        PhoneInstaller.install(param)
    }

    @After fun tearDown() {
        ProcessManager.reset()
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    private fun setting(key: String, value: String?) {
        XposedHelpers.callStaticMethod(Class.forName("android.provider.Settings\$Global"), "putString",
            app.contentResolver, HookUtils.modulePkg + ".foreground." + key, value)
    }

    @Test fun headsUpAnswerKeepsNativeBehaviorOnEitherLauncherAndUnknownForeground() {
        fun answer(pkg: String?, show: Boolean = true): Int {
            ProcessManager.foregroundInfo = ForegroundInfo(pkg)
            val presenter = InCallPresenter(app)
            invokeRecordedRomHook(presenter, "answerIncomingCall", listOf(app, "call", 0, show))
            return presenter.shown
        }
        assertEquals(1, answer("com.miui.home"))
        assertEquals(1, answer("com.mi.android.globallauncher"))
        assertEquals(1, answer(null))
        assertEquals(0, answer("app.mail"))
        assertEquals(0, answer("com.miui.home", false))
        prefs["various_answerinheadup"] = false
        assertEquals(1, answer("app.mail"))
    }

    @Test fun incomingUiUsesTheConfiguredModeAndNeverCancelsARejectedCall() {
        fun shown(pkg: String?, state: InCallState = InCallState.INCOMING, accepted: Boolean = true): Int {
            setting("package", pkg)
            val presenter = InCallPresenter(app)
            assertEquals(accepted, invokeRecordedRomHook(presenter, "startUi", listOf(state)) { accepted })
            assertEquals(presenter.shown, presenter.mStatusBarNotifier.cancelled)
            return presenter.shown
        }
        assertEquals(1, shown("com.miui.home"))
        assertEquals(1, shown("com.mi.android.globallauncher"))
        assertEquals(0, shown("app.mail"))
        assertEquals(0, shown(null))
        assertEquals(0, shown("com.miui.home", InCallState.INCALL))
        assertEquals(0, shown("com.miui.home", accepted = false))
        prefs["various_showcallui"] = "1"
        setting("fullscreen", null)
        assertEquals(0, shown("app.mail"))
        prefs["various_showcallui"] = "2"
        assertEquals(1, shown("app.mail"))
        prefs["various_showcallui"] = "0"
        assertEquals(0, shown("com.miui.home"))
    }

    @Test fun firstNonFullscreenSampleClearsPreviousSystemUiStateAndFailedUpdatesDoNothing() {
        prefs["various_showcallui"] = "1"
        setting("fullscreen", "1")
        GlobalActions.setupForegroundMonitor(param)
        val type = NetworkSpeedController::class.java
        val hook = FakeXposedInterface.recordedHooks.single { it.executable.declaringClass == type }
        val controller = NetworkSpeedController(app, app.mainLooper, null).apply { mBgHandler = Handler(app.mainLooper, null) }
        val failure = IllegalStateException("constructor")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            hook.hook.intercept(FakeChain(hook.executable, controller, listOf(app, app.mainLooper, null), null, failure))
        })
        assertNull(FakeXposedInterface.findHook(MiuiActivityUtil::class.java.name, "updateTopActivity"))
        repeat(2) {
            hook.hook.intercept(FakeChain(hook.executable, controller, listOf(app, app.mainLooper, null), null, null))
        }
        val bar = StatusBarStateControllerImpl()
        val presenter = InCallPresenter(app)
        fun incoming(): Int {
            shadowOf(app.mainLooper).idle()
            invokeRecordedRomHook(presenter, "startUi", listOf(InCallState.INCOMING))
            return presenter.shown
        }
        invokeRecordedRomHook(bar, "setSystemBarAttributes", emptyList())
        assertEquals(1, incoming())
        bar.mIsFullscreen = true
        val error = IllegalStateException("attributes")
        assertSame(error, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(bar, "setSystemBarAttributes", emptyList()) { throw error }
        })
        assertEquals(2, incoming())
        invokeRecordedRomHook(bar, "setSystemBarAttributes", emptyList())
        assertEquals(2, incoming())

        prefs["various_showcallui"] = "3"
        val activity = MiuiActivityUtil()
        activity.mTopActivity = ComponentName("com.mi.android.globallauncher", "Home")
        invokeRecordedRomHook(activity, "updateTopActivity", emptyList())
        assertEquals(3, incoming())
        activity.mTopActivity = ComponentName("app.mail", "Inbox")
        invokeRecordedRomHook(activity, "updateTopActivity", emptyList())
        assertEquals(3, incoming())
    }
}
