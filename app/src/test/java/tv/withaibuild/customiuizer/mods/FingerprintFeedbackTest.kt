package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.content.Context
import android.os.PowerManager
import miui.util.HapticFeedbackUtil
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
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class FingerprintFeedbackTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs = PrefMap<String, Any>()
    private val wakes get() = shadowOf(app).broadcastIntents.count { it.action == GlobalActions.ACTION_PREFIX + "WakeUp" }

    @Before fun setUp() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = prefs
        HapticFeedbackUtil.events.clear()
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(false)
    }

    @After fun tearDown() {
        HapticFeedbackUtil.events.clear()
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    // Use API 33's actual clients. No sensor session is started.
    private fun client(name: String, accepted: Boolean = false): Any {
        val type = Class.forName("com.android.server.biometrics.sensors." + name)
        val constructor = type.declaredConstructors.minBy { it.parameterCount }.apply { isAccessible = true }
        val args = constructor.parameterTypes.map {
            when (it) {
                Context::class.java -> app
                Int::class.javaPrimitiveType -> 0
                Boolean::class.javaPrimitiveType -> false
                Long::class.javaPrimitiveType -> 1L
                String::class.java -> app.packageName
                else -> if (it.simpleName == "BiometricLogger") XposedHelpers.callStaticMethod(it, "ofUnknown", app) else null
            }
        }
        val client = constructor.newInstance(*args.toTypedArray())
        XposedHelpers.setBooleanField(client, "mAuthSuccess", accepted)
        return client
    }

    private fun invoke(client: Any, result: Boolean? = null, error: Throwable? = null): Int {
        val name = if (result == null) "vibrateError" else "onAuthenticated"
        val target = FakeXposedInterface.recordedHooks.single { it.executable.name == name }
        val args = if (result == null) emptyList() else listOf(null, result, null)
        val chain = FakeChain(target.executable, client, args, null, error)
        target.hook.intercept(chain)
        return chain.proceedCount
    }

    @Test fun feedbackOnlyFollowsCompletedFingerprintCallbacks() {
        Controls.installFingerprintFeedback(javaClass.classLoader!!)
        assertTrue(FakeXposedInterface.recordedHooks.isEmpty())
        prefs["controls_fingerprintscreen"] = true
        prefs["controls_fingerprintsuccess"] = 3
        Controls.installFingerprintFeedback(javaClass.classLoader!!)
        val other = client("face.aidl.FaceAuthenticationClient")
        assertEquals(1, invoke(other, false))
        XposedHelpers.setBooleanField(other, "mAuthSuccess", true)
        assertEquals(1, invoke(other, true))
        val aidl = client("fingerprint.aidl.FingerprintAuthenticationClient")
        val error = IllegalStateException("host")
        assertSame(error, assertThrows(IllegalStateException::class.java) { invoke(aidl, false, error) })
        assertEquals(1, invoke(aidl, true)) // Host did not accept this result.
        assertEquals(0, wakes)
        assertTrue(HapticFeedbackUtil.events.isEmpty())
        assertEquals(1, invoke(aidl, false))
        val hidl = client("fingerprint.hidl.FingerprintAuthenticationClient", accepted = true)
        assertEquals(1, invoke(hidl, true))
        assertEquals(1, wakes)
        assertEquals(1, HapticFeedbackUtil.events.size)
        prefs["controls_fingerprintscreen"] = false
        invoke(aidl, false)
        assertEquals(1, wakes)
    }

    @Test fun failureMuteLeavesOtherClientsAndNativeProcessingAlone() {
        prefs["controls_fingerprintfailure"] = true
        Controls.installFingerprintFeedback(javaClass.classLoader!!)
        assertEquals("vibrateError", FakeXposedInterface.recordedHooks.single().executable.name)
        assertEquals(1, invoke(client("face.aidl.FaceAuthenticationClient")))
        assertEquals(0, invoke(client("fingerprint.aidl.FingerprintAuthenticationClient")))
        assertEquals(0, invoke(client("fingerprint.hidl.FingerprintAuthenticationClient")))
        prefs["controls_fingerprintfailure"] = false
        assertEquals(1, invoke(client("fingerprint.hidl.FingerprintAuthenticationClient")))
    }
}
