package tv.withaibuild.customiuizer.installers

import android.os.Build
import android.util.SparseIntArray
import com.android.systemui.SystemUIApplication
import com.android.systemui.statusbar.phone.StatusBarIconControllerImpl
import com.android.systemui.statusbar.phone.StatusBarIconList
import io.github.libxposed.api.XposedModuleInterface
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.FakeChain
import tv.withaibuild.customiuizer.mods.utils.ResourceHooks
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeSharedPreferences
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy

class SystemUiInstallerOnCreateContractTest {

    private val classLoader = this.javaClass.classLoader!!
    private lateinit var fakeSharedPreferences: FakeSharedPreferences

    @Before
    fun setUp() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
        Build.VERSION.SDK_INT = Build.VERSION_CODES.TIRAMISU
        FakeXposedInterface.resetResourceHooks()
        fakeSharedPreferences = FakeSharedPreferences()
        FakeXposedInterface.remotePreferences = fakeSharedPreferences
    }

    @After
    fun tearDown() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
        Build.VERSION.SDK_INT = 0
        fakeSharedPreferences.reset()
        FakeXposedInterface.resetResourceHooks()
    }

    private fun packageReadyParam(pkg: String, process: String): XposedModuleInterface.PackageReadyParam =
        Proxy.newProxyInstance(
            classLoader,
            arrayOf(XposedModuleInterface.PackageReadyParam::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getPackageName" -> pkg
                "getProcessName" -> process
                "getClassLoader" -> classLoader
                "isFirstPackage" -> true
                else -> null
            }
        } as XposedModuleInterface.PackageReadyParam

    private fun fakesCount(): Int {
        val resHooks = MainModule.getResHooks()
        val f = ResourceHooks::class.java.getDeclaredField("fakes")
        f.isAccessible = true
        return (f.get(resHooks) as? SparseIntArray)?.size() ?: 0
    }

    private fun executeSystemUiOnCreate(): Any {
        val app = SystemUIApplication()
        val recorded = FakeXposedInterface.findHook("com.android.systemui.SystemUIApplication", "onCreate")
        assertNotNull("SystemUIApplication#onCreate hook must be installed", recorded)
        recorded!!.intercept(app)
        return app
    }

    @Test
    fun missingContextDoesNotConsumeSetupAndGridSharesTheApplicationHook() {
        val param = packageReadyParam("com.android.systemui", "com.android.systemui")
        MainModule.mPrefs["system_ccgridcolumns"] = 5
        MainModule.mPrefs["system_statusbarcontrols"] = true
        MainModule.mPrefs["system_volume_ios"] = true
        val base = fakesCount()
        SystemUiInstaller.install(param)

        val hook = FakeXposedInterface.recordedHooks.single {
            it.executable.declaringClass == SystemUIApplication::class.java && it.executable.name == "onCreate"
        }
        assertEquals(1, FakeXposedInterface.recordedHooks.count { it.executable.name == "getClassLoader" })
        hook.intercept(null)
        assertEquals(base, fakesCount())
        executeSystemUiOnCreate()
        assertTrue(fakesCount() > base)
        val initialized = fakesCount()
        executeSystemUiOnCreate()
        assertEquals(initialized, fakesCount())
    }

    @Test
    fun swapAloneStartsBeforeApplicationCreationAndKeepsTheNativeSlotArray() {
        MainModule.mPrefs["system_statusbaricons_swap_wifi_mobile"] = true
        SystemUiInstaller.install(packageReadyParam("com.android.systemui", "com.android.systemui"))
        val constructor = FakeXposedInterface.recordedHooks.single {
            it.executable.declaringClass == StatusBarIconList::class.java
        }
        val slots = arrayOf("vpn", "mobile", "wifi")
        val chain = FakeChain(constructor.executable, StatusBarIconControllerImpl(), listOf(slots), null, null)
        constructor.hook.intercept(chain)
        assertEquals(1, chain.proceedCount)
        assertEquals(listOf("vpn", "wifi", "mobile"), (chain.proceedArgs!![0] as Array<*>).toList())
        assertEquals(listOf("vpn", "mobile", "wifi"), slots.toList())
        assertEquals(1, FakeXposedInterface.recordedHooks.count {
            it.executable.declaringClass == SystemUIApplication::class.java && it.executable.name == "onCreate"
        })
    }
}
