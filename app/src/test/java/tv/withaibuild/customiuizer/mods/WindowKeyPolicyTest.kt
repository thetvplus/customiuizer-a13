package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.hardware.biometrics.BiometricManager
import android.media.AudioManager
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.ViewConfiguration
import com.android.server.policy.BaseMiuiPhoneWindowManager
import com.android.server.policy.MiuiPhoneWindowManager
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
import tv.withaibuild.customiuizer.mods.catalog.FeatureDispatcher
import tv.withaibuild.customiuizer.mods.catalog.FeatureInstallRegistry
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class WindowKeyPolicyTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val looper get() = shadowOf(app.mainLooper)
    private val audio get() = app.getSystemService(AudioManager::class.java)!!
    private val policy = MiuiPhoneWindowManager()
    private val timeout get() = ViewConfiguration.getLongPressTimeout().toLong()
    private val prefs = PrefMap<String, Any>()
    private val flashRequests get() = shadowOf(app).broadcastIntents
        .filter { it.action == "miui.intent.action.TOGGLE_TORCH" }
        .map { assertEquals("com.android.systemui", it.getPackage()); it.getBooleanExtra("miui.intent.extra.IS_ENABLE", false) }

    // The plain JVM Settings fixture exposes only System. Use Robolectric's framework for Global.
    private fun publishTorch(enabled: Boolean) {
        val global = Class.forName("android.provider.Settings\$Global")
        XposedHelpers.callStaticMethod(global, "putInt", app.contentResolver, "torch_state", if (enabled) 1 else 0)
    }

    @Before fun setUp() {
        FakeXposedInterface.reset()
        FeatureInstallRegistry.clearStatesForTesting()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = prefs
        policy.mContext = app
        policy.mHandler = Handler(app.mainLooper, null)
        policy.mPowerManager = app.getSystemService(PowerManager::class.java)
        shadowOf(policy.mPowerManager).turnScreenOn(false)
        prefs["controls_powerflash"] = true
        prefs["controls_volumemedia_up"] = "87"
        prefs["controls_volumemedia_vibrate"] = false
    }

    @After fun tearDown() {
        MiuiPhoneWindowManager.SUPPORT_POWERFP = false
        ModuleHelper.observePreferenceChange("system.screenOffKeys", null)
        FakeXposedInterface.reset()
        FeatureInstallRegistry.clearStatesForTesting()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    private fun install() = ScreenOffKeys.install(javaClass.classLoader!!, flash = true, media = true)

    private fun send(code: Int, action: Int = KeyEvent.ACTION_DOWN, down: Long = 10L, repeats: Int = 0,
                     flags: Int = KeyEvent.FLAG_FROM_SYSTEM, device: Int = 1, policyFlags: Int = 0): Any? {
        val key = KeyEvent(down, down + repeats, action, code, repeats, 0, device, 0, flags)
        return invokeRecordedRomHook(policy, "interceptKeyBeforeQueueing", listOf(key, policyFlags)) { 17 }
    }

    @Test fun repeatsDoNotRearmAndForeignReleasesPassThrough() {
        install()
        shadowOf(audio).setIsMusicActive(true)
        val up = KeyEvent.KEYCODE_VOLUME_UP
        assertEquals(17, send(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertEquals(17, send(up, flags = KeyEvent.FLAG_VIRTUAL_HARD_KEY or KeyEvent.FLAG_FROM_SYSTEM))
        assertEquals(17, send(up, policyFlags = 0x20000000))
        assertEquals(0, send(up))
        assertEquals(17, send(up, KeyEvent.ACTION_UP, device = 2))
        assertEquals(17, send(up, KeyEvent.ACTION_UP, down = 5))
        looper.idleFor(timeout, TimeUnit.MILLISECONDS)
        assertEquals(0, send(up, repeats = 1))
        looper.idleFor(timeout, TimeUnit.MILLISECONDS)
        val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        assertEquals(0, send(up, KeyEvent.ACTION_UP))
        assertEquals(before, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        val events = shadowOf(audio).dispatchedMediaKeyEvents
        assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), events.map { it.action })
        assertTrue(events.all { it.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT })
    }

    @Test fun shortVolumePressReleasesPolicyLockAndAdjustsMusicOnce() {
        install()
        val lock = policy.mPowerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "test:volume")
        policy.mBroadcastWakeLock = lock
        shadowOf(audio).setIsMusicActive(true)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 3, 0)
        val up = KeyEvent.KEYCODE_VOLUME_UP
        assertEquals(0, send(up))
        assertEquals(0, send(up, KeyEvent.ACTION_UP))
        assertFalse(lock.isHeld)
        assertEquals(17, send(up, KeyEvent.ACTION_UP))
        looper.idleFor(timeout, TimeUnit.MILLISECONDS)
        assertEquals(4, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertTrue(shadowOf(audio).dispatchedMediaKeyEvents.isEmpty())
    }

    @Test fun secondPowerHoldTurnsOnlyOurTorchOffOnce() {
        install()
        val power = KeyEvent.KEYCODE_POWER
        assertEquals(0, send(power))
        looper.idleFor(timeout + 500, TimeUnit.MILLISECONDS)
        publishTorch(true)
        looper.idle()
        assertEquals(0, send(power, KeyEvent.ACTION_UP))
        assertEquals(0, send(power, down = 20))
        looper.idleFor(timeout + 500, TimeUnit.MILLISECONDS)
        assertEquals(0, send(power, KeyEvent.ACTION_UP, down = 20))
        invokeRecordedRomHook(BaseMiuiPhoneWindowManager(), "startedWakingUp", listOf(1))
        looper.idle()
        assertEquals(listOf(true, false), flashRequests)
    }

    @Test fun cancellationChordWakeAndPreferenceChangeInvalidatePendingCallbacks() {
        install()
        val power = KeyEvent.KEYCODE_POWER
        assertEquals(0, send(power))
        assertEquals(0, send(power, KeyEvent.ACTION_UP, flags = KeyEvent.FLAG_FROM_SYSTEM or KeyEvent.FLAG_CANCELED))
        assertEquals(0, send(power, down = 20))
        assertEquals(17, send(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(0, send(power, down = 30))
        invokeRecordedRomHook(BaseMiuiPhoneWindowManager(), "startedWakingUp", listOf(1))
        assertEquals(0, send(power, down = 40))
        prefs["controls_powerflash"] = false
        ModuleHelper.handlePreferenceChanged("pref_key_controls_powerflash")
        looper.idleFor(timeout + 600, TimeUnit.MILLISECONDS)
        assertTrue(flashRequests.isEmpty())
        assertEquals(17, send(power, down = 50))
    }

    @Test fun torchKeepsTheUserSettingAndOnlyFiltersConfirmedPickupWake() {
        install()
        val target = FakeXposedInterface.recordedHooks.single { it.executable.name == "wakePowerGroupLocked" }
        var wakes = 0
        fun wake(reason: String = "com.android.systemui:PICK_UP", pkg: String = "com.android.systemui") {
            val args = listOf(null, 1L, 0, reason, 1000, pkg, 1000)
            target.hook.intercept(object : FakeChain(target.executable, null, args, null, null) {
                override fun callHost(receiver: Any?, actual: List<Any?>) { wakes++ }
            })
        }
        val pickup = "pick_up_gesture_wakeup_mode"
        Settings.System.putLong(app.contentResolver, pickup, 1)
        assertEquals(0, send(KeyEvent.KEYCODE_POWER))
        looper.idleFor(timeout + 500, TimeUnit.MILLISECONDS)
        assertEquals(listOf(true), flashRequests)
        assertEquals(1L, Settings.System.getLong(app.contentResolver, pickup, -1))
        wake()
        assertEquals(1, wakes)
        publishTorch(true)
        looper.idle()
        wake()
        assertEquals(1, wakes)
        wake("android.server.power:POWER")
        wake(pkg = "android")
        assertEquals(3, wakes)
        invokeRecordedRomHook(BaseMiuiPhoneWindowManager(), "startedWakingUp", listOf(1))
        looper.idle()
        assertEquals(listOf(true, false), flashRequests)
        wake()
        assertEquals(4, wakes)
    }

    @Test fun existingLightAndFailedCameraRequestDoNotBelongToTheModule() {
        install()
        publishTorch(true)
        send(KeyEvent.KEYCODE_POWER)
        looper.idleFor(timeout + 500, TimeUnit.MILLISECONDS)
        invokeRecordedRomHook(BaseMiuiPhoneWindowManager(), "startedWakingUp", listOf(1))
        looper.idle()
        assertTrue(flashRequests.isEmpty())
        publishTorch(false)
        send(KeyEvent.KEYCODE_POWER, down = 20)
        looper.idleFor(timeout + 5500, TimeUnit.MILLISECONDS)
        invokeRecordedRomHook(BaseMiuiPhoneWindowManager(), "startedWakingUp", listOf(1))
        looper.idle()
        assertEquals(listOf(true), flashRequests)
    }

    @Test fun fingerprintWakePreservesPowerSensorLockoutAndUnknownStates() {
        prefs["controls_fingerprintwake"] = true
        Controls.installFingerprintWake(javaClass.classLoader!!)
        fun press(interactive: Boolean = false) {
            val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
            invokeRecordedRomHook(policy, "processBackFingerprintDpcenterEvent", listOf(event, interactive))
        }
        policy.enrollment = BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
        press()
        assertEquals(0, policy.nativeFingerprintEvents)
        press(interactive = true)
        MiuiPhoneWindowManager.SUPPORT_POWERFP = true
        press()
        assertEquals(1, policy.enrollmentQueries)
        assertEquals(2, policy.nativeFingerprintEvents)
        MiuiPhoneWindowManager.SUPPORT_POWERFP = false
        policy.enrollment = BiometricManager.BIOMETRIC_SUCCESS
        press()
        policy.enrollment = BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE
        press()
        prefs["controls_fingerprintwake"] = false
        policy.enrollment = BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
        press()
        assertEquals(3, policy.enrollmentQueries)
        assertEquals(5, policy.nativeFingerprintEvents)
    }

    @Test fun failedKeyInstallationRollsBackWakeCallbacks() {
        FakeXposedInterface.failHook("interceptKeyBeforeQueueing")
        install()
        assertTrue(FakeXposedInterface.recordedHooks.isEmpty())
    }

    @Test fun failedPostKeepsTheNativeDownAndUp() {
        install()
        val worker = HandlerThread("closed-key-handler")
        worker.start()
        policy.mHandler = Handler(worker.looper, null)
        worker.quit()
        worker.join(2000)
        assertEquals(17, send(KeyEvent.KEYCODE_POWER))
        assertEquals(17, send(KeyEvent.KEYCODE_POWER, KeyEvent.ACTION_UP))
    }

    @Test fun bothMenuCodesShareNativeCancellationAndFollowTheCurrentPolicy() {
        prefs["controls_menulong_action"] = 2
        assertTrue(FeatureDispatcher.installById("navBarActions", refinementRuntime(prefs)))
        fun host() = BaseMiuiPhoneWindowManager().apply { mContext = app; mHandler = Handler(app.mainLooper, null) }
        val old = host()
        val owner = host()
        fun post(target: BaseMiuiPhoneWindowManager, code: Int) {
            invokeRecordedRomHook(target, "postKeyLongPress", listOf(code, false))
        }
        post(old, KeyEvent.KEYCODE_MENU)
        invokeRecordedRomHook(old, "removeKeyLongPress", listOf(KeyEvent.KEYCODE_APP_SWITCH))
        looper.idleFor(timeout, TimeUnit.MILLISECONDS)
        assertEquals(0, old.shortcuts)
        post(old, KeyEvent.KEYCODE_APP_SWITCH)
        post(owner, KeyEvent.KEYCODE_MENU)
        invokeRecordedRomHook(old, "removeKeyLongPress", listOf(KeyEvent.KEYCODE_MENU))
        looper.idleFor(timeout, TimeUnit.MILLISECONDS)
        assertEquals(0, old.shortcuts)
        assertEquals(1, owner.shortcuts)
        assertEquals(0, owner.nativePosts)
        assertEquals(1, shadowOf(app).broadcastIntents.count { it.action == GlobalActions.ACTION_PREFIX + "ExpandNotifications" })
        post(owner, KeyEvent.KEYCODE_POWER)
        assertEquals(1, owner.nativePosts)
    }
}
