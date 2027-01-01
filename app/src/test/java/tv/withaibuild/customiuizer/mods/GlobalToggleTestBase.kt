package tv.withaibuild.customiuizer.mods

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.modulePackageContext
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.FakeXposedInterface as Hooks
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Constructor
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit

abstract class GlobalToggleTestBase {
    protected val app = RuntimeEnvironment.getApplication()
    private val previous = AppHelper.appPrefs
    protected val prefs = PrefMap<String, Any>()

    @Before fun registerActions() {
        Hooks.reset()
        XposedHelpers.moduleInst = Hooks.create()
        MainModule.mPrefs = prefs
        AppHelper.appPrefs = AppHelper.getSharedPrefs(app)
        modulePackageContext = app
        shadowOf(app).grantPermissions(GlobalActions.STATUS_BAR_PERMISSION)
        val loader = javaClass.classLoader!!
        val type = SystemServerStartingParam::class.java
        val param = Proxy.newProxyInstance(loader, arrayOf(type)) { _, method, _ ->
            if (method.name == "getClassLoader") loader else null
        } as SystemServerStartingParam
        GlobalActions.setupGlobalActions(param)
        construct()
    }

    @After fun unregisterActions() {
        ModuleHelper.unregisterModuleReceiver("system.globalActions")
        ModuleHelper.unregisterModuleReceiver("system.defaultDataSubscription")
        ModuleHelper.unregisterModuleReceiver("system.previewActivity")
        Hooks.reset()
        XposedHelpers.moduleInst = null
        modulePackageContext = null
        MainModule.mPrefs = PrefMap()
        AppHelper.appPrefs = previous
    }

    protected fun construct(failure: Throwable? = null) {
        val hook = Hooks.recordedHooks.single {
            it.executable is Constructor<*> && it.executable.declaringClass.simpleName == "AccessibilityManagerService" &&
                it.executable.parameterTypes.contentEquals(arrayOf(Context::class.java))
        }
        val chain = FakeChain(hook.executable, null, listOf(app), null, failure)
        try { hook.hook.intercept(chain) } finally { assertEquals(1, chain.proceedCount) }
    }

    protected fun intent(name: String) = Intent(GlobalActions.ACTION_PREFIX + "Toggle" + name)
    protected fun registration(action: String) = shadowOf(app).registeredReceivers.single {
        it.intentFilter.hasAction(action)
    }

    protected fun await(condition: () -> Boolean) {
        val stop = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition() && System.nanoTime() < stop) {
            shadowOf(app.mainLooper).idle()
            TimeUnit.MILLISECONDS.sleep(1)
        }
        assertTrue("last toast=${ShadowToast.getTextOfLatestToast()}", condition())
    }

    protected fun send(name: String): String? {
        ShadowToast.reset()
        val results = mutableListOf<Int>()
        app.sendOrderedBroadcast(intent(name), null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { results.add(resultCode) }
        }, null, 42, null, null)
        await { results.isNotEmpty() }
        assertEquals(listOf(42), results)
        return ShadowToast.getTextOfLatestToast()
    }
}
