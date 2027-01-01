package tv.withaibuild.customiuizer.mods

import android.app.ActivityManager
import android.app.Application
import android.content.ContentResolver
import android.media.AudioManager
import android.os.VibratorManager
import miui.hardware.display.DisplayFeatureManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAudioManager
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowSystemProperties
import org.robolectric.shadows.ShadowWindowManagerGlobal
import tv.withaibuild.customiuizer.R
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, shadows = [
    GlobalModeTest.Users::class, GlobalModeTest.Sound::class,
    GlobalModeTest.Brightness::class, GlobalModeTest.Inversion::class
])
class GlobalModeTest : GlobalToggleTestBase() {
    companion object {
        private const val BRIGHTNESS = "screen_brightness_mode"
        private const val INVERSION = "accessibility_display_inversion_enabled"
        private lateinit var main: Thread
        private val calls = ConcurrentLinkedQueue<String>()
        @Volatile private var user = 10
        private var value = 0
        private var reject = false
        private var ignore = false
        private var deny = false
        private var switchUser = false
        private var onRead: (() -> Unit)? = null

        private fun record(call: String) {
            calls.add(if (Thread.currentThread() === main) "main:$call" else call)
        }

        private fun read(key: String): Int {
            record("get $key")
            onRead?.invoke()
            if (switchUser) user++
            return value
        }

        private fun write(key: String, next: Int): Boolean {
            record("set $key=$next")
            if (deny) throw SecurityException("denied")
            if (!reject && !ignore) value = next
            return !reject
        }
    }

    @Implements(ActivityManager::class)
    class Users {
        companion object {
            @JvmStatic @Implementation fun getCurrentUser() = user
        }
    }

    @Implements(AudioManager::class)
    class Sound : ShadowAudioManager() {
        @Implementation override fun getRingerMode() = read("ringer")
        @Implementation override fun setRingerMode(mode: Int) { write("ringer", mode) }
    }

    @Implements(className = "android.provider.Settings\$System")
    class Brightness : ShadowSettings.ShadowSystem() {
        companion object {
            @JvmStatic @Implementation
            fun getIntForUser(cr: ContentResolver, name: String, def: Int, id: Int) = read("system $id $name")
            @JvmStatic @Implementation
            fun putIntForUser(cr: ContentResolver, name: String, v: Int, id: Int) = write("system $id $name", v)
        }
    }

    @Implements(className = "android.provider.Settings\$Secure")
    class Inversion : ShadowSettings.ShadowSecure() {
        companion object {
            @JvmStatic @Implementation
            fun getIntForUser(cr: ContentResolver, name: String, def: Int, id: Int) = read("secure $id $name")
            @JvmStatic @Implementation
            fun putIntForUser(cr: ContentResolver, name: String, v: Int, id: Int) = write("secure $id $name", v)
        }
    }

    @Before fun resetModes() {
        main = Thread.currentThread()
        user = 10
        value = 0
        reject = false
        ignore = false
        deny = false
        switchUser = false
        calls.clear()
        DisplayFeatureManager.effect = { id, v -> record("effect $id=$v") }
    }

    @After fun clearCallbacks() {
        onRead = null
        DisplayFeatureManager.effect = null
    }

    private val unavailable get() = app.getString(R.string.toggle_unavailable)

    @Test fun brightnessTargetsForegroundUserAndRequiresConfirmedWrite() {
        val key = "system 10 $BRIGHTNESS"
        assertEquals(app.getString(R.string.toggle_autobright_on), send("AutoBrightness"))
        assertEquals(app.getString(R.string.toggle_autobright_off), send("AutoBrightness"))
        assertEquals(listOf(1, 0).flatMap { listOf("get $key", "set $key=$it", "get $key") }, calls.toList())
        reject = true
        assertEquals(unavailable, send("AutoBrightness"))
        reject = false
        ignore = true
        assertEquals(unavailable, send("AutoBrightness"))
        calls.clear()
        value = 2
        assertEquals(unavailable, send("AutoBrightness"))
        assertEquals(listOf("get $key"), calls.toList())
    }

    @Test fun noWriteOrToastAfterForegroundUserChangesDuringRead() {
        switchUser = true
        assertNull(send("AutoBrightness"))
        assertNull(send("SoundProfile"))
        assertNull(send("ColorInversion"))
        assertEquals(listOf("get system 10 $BRIGHTNESS", "get ringer", "get secure 12 $INVERSION"), calls.toList())
        user = -1
        assertEquals(unavailable, send("AutoBrightness"))
        assertEquals(3, calls.size)
    }

    @Test fun switchCancelsPendingWorkAndReleasesBothActionsForTheNewUser() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        onRead = {
            started.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        }
        try {
            app.sendBroadcast(intent("AutoBrightness"))
            await { started.count == 0L }
            app.sendBroadcast(intent("ColorInversion"))
            shadowOf(app.mainLooper).idle()
            user = 11
        } finally {
            release.countDown()
        }
        assertEquals(app.getString(R.string.toggle_sound_vibrate), send("SoundProfile"))
        assertEquals(listOf("get system 10 $BRIGHTNESS", "get ringer", "set ringer=1", "get ringer"), calls.toList())
        calls.clear()
        assertEquals(app.getString(R.string.toggle_autobright_off), send("AutoBrightness"))
        assertNull(send("ColorInversion"))
        assertTrue(calls.contains("set system 11 $BRIGHTNESS=0"))
        assertTrue(calls.contains("set secure 11 $INVERSION=1"))
    }

    @Test fun withoutVibratorSilentCanReturnToNormal() {
        val vibrator = requireNotNull(app.getSystemService(VibratorManager::class.java)).defaultVibrator
        val previous = vibrator.hasVibrator()
        try {
            shadowOf(vibrator).setHasVibrator(false)
            assertEquals(app.getString(R.string.toggle_sound_normal), send("SoundProfile"))
            assertEquals(listOf("get ringer", "set ringer=2", "get ringer"), calls.toList())
        } finally {
            shadowOf(vibrator).setHasVibrator(previous)
        }
    }

    @Test fun soundFeedbackFollowsSystemModeIncludingPolicyDenial() {
        value = 2
        assertEquals(app.getString(R.string.toggle_sound_silent), send("SoundProfile"))
        assertEquals(app.getString(R.string.toggle_sound_vibrate), send("SoundProfile"))
        assertEquals(app.getString(R.string.toggle_sound_normal), send("SoundProfile"))
        assertEquals(listOf(0, 1, 2).flatMap { listOf("get ringer", "set ringer=$it", "get ringer") }, calls.toList())
        ignore = true
        assertEquals(unavailable, send("SoundProfile"))
        deny = true
        assertEquals(unavailable, send("SoundProfile"))
        assertEquals(2, value)
    }

    @Test fun rotationUsesWindowManagerAtCurrentAngleAndChecksLock() {
        val service = Class.forName("android.view.WindowManagerGlobal").getDeclaredField("sWindowManagerService")
            .apply { isAccessible = true }
        val original = ShadowWindowManagerGlobal.getWindowManagerService()
        try {
            service.set(null, Proxy.newProxyInstance(service.type.classLoader, arrayOf(service.type)) { _, method, args ->
                when (method.name) {
                    "isRotationFrozen" -> read("lock") == 1
                    "freezeRotation", "thawRotation" -> {
                        write(method.name + args.orEmpty().contentToString(), if (method.name == "freezeRotation") 1 else 0)
                        null
                    }
                    else -> method.invoke(original, *args.orEmpty())
                }
            })
            assertEquals(app.getString(R.string.toggle_autorotate_off), send("AutoRotation"))
            assertEquals(app.getString(R.string.toggle_autorotate_on), send("AutoRotation"))
            assertEquals(listOf("get lock", "set freezeRotation[-1]=1", "get lock",
                "get lock", "set thawRotation[]=0", "get lock"), calls.toList())
            ignore = true
            assertEquals(unavailable, send("AutoRotation"))
            calls.clear()
            switchUser = true
            assertNull(send("AutoRotation"))
            assertEquals(listOf("get lock"), calls.toList())
        } finally {
            service.set(null, original)
        }
    }

    @Test fun inversionKeepsSilentSuccessAndRestoresEffectOnlyForFailedEnable() {
        val key = "secure 10 $INVERSION"
        ShadowSystemProperties.override("ro.vendor.df.effect.conflict", "1")
        assertNull(send("ColorInversion"))
        assertNull(send("ColorInversion"))
        assertEquals(listOf("get $key", "effect 15=1", "set $key=1", "get $key",
            "get $key", "set $key=0", "get $key", "effect 15=0"), calls.toList())
        for (failure in listOf("reject", "deny", "ignore")) {
            calls.clear()
            reject = failure == "reject"
            deny = failure == "deny"
            ignore = failure == "ignore"
            assertEquals(unavailable, send("ColorInversion"))
            assertEquals(listOf("get $key", "effect 15=1", "set $key=1", "get $key", "effect 15=0"), calls.toList())
        }
        calls.clear()
        value = 1
        assertEquals(unavailable, send("ColorInversion"))
        assertEquals(listOf("get $key", "set $key=0", "get $key"), calls.toList())
    }

    @Test fun inversionNeedsNoDisplayManagerWithoutConflict() {
        assertNull(send("ColorInversion"))
        assertEquals(listOf("get secure 10 $INVERSION", "set secure 10 $INVERSION=1",
            "get secure 10 $INVERSION"), calls.toList())
    }
}
