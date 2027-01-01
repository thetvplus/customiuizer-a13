package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.FakeResources
import android.os.UserHandle
import com.miui.appmanager.AMAppInfomationActivity
import com.miui.appmanager.fragment.AMAppInformationFragment
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.modulePackageContext
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy

class AppInfoNestedHookOwnershipTest {

    @Before
    fun setUp() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
        modulePackageContext = object : FakeContext() {
            private val labels = object : FakeResources() {
                override fun getString(id: Int) = "label-$id"
            }
            override fun getResources() = labels
        }
    }

    @After
    fun tearDown() {
        modulePackageContext = null
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    @Test
    fun secondActivityClickUsesCurrentPackageInfo_andHookInstallsOnce() {
        val (onCreate, click) = appInfoHooks(javaClass.classLoader!!)
        assertEquals(1, clickHookCount())
        val activityA = AMAppInfomationActivity()
        val fragA = page("pkg.a", activityA)
        onCreate.intercept(fragA)

        assertEquals(1, clickHookCount())
        assertTrue(fragA.addedKeys.containsAll(listOf("apk_filename", "open_in_store", "launch_app")))

        val activityB = AMAppInfomationActivity()
        val fragB = page("pkg.b", activityB)
        onCreate.intercept(fragB)

        assertEquals("repeat onCreate must not add another click interceptor", 1, clickHookCount())
        assertTrue(fragB.addedKeys.contains("apk_filename"))

        assertEquals(true, click.intercept(fragB, requireNotNull(fragB.findPreference("open_in_store"))))
        assertEquals("Activity A must not receive B's click", 0, activityA.started.size)
        assertEquals(1, activityB.started.size)
        val data = activityB.started[0].getData().toString()
        assertTrue("click must use B's package name, not A's", data.contains("pkg.b"))
        assertFalse(data.contains("pkg.a"))
    }

    @Test fun appInfoRequiresBothCreationAndClickRegistration() {
        for (name in listOf("onCreatePreferences", "onPreferenceTreeClick")) {
            FakeXposedInterface.failHook(name)
            Various.AppInfoHook(securityCenterParam(javaClass.classLoader!!))
            assertTrue(FakeXposedInterface.recordedHooks.isEmpty())
        }
    }

    @Test fun appInfoRecreationDoesNotDuplicateRowsOrTakeOverHostPreferences() {
        val (create, click) = appInfoHooks(javaClass.classLoader!!)
        val fragment = page()
        fragment.addPref("open_in_store", "host", "native")
        val native = fragment.findPreference("open_in_store")
        create.intercept(fragment)
        create.intercept(fragment)
        assertEquals(7, fragment.addedKeys.size)
        assertEquals("native", fragment.findPreference("open_in_store").value)
        val hostClick = FakeChain(click.executable, fragment, listOf(native), false, null)
        assertEquals(false, click.hook.intercept(hostClick))
        assertEquals(1, hostClick.proceedCount)
        assertTrue((fragment.host as AMAppInfomationActivity).started.isEmpty())
    }

    @Test fun clicksStayWithTheCurrentScreenPackageAndUser() {
        val (create, click) = appInfoHooks(javaClass.classLoader!!)
        val fragment = page()
        val other = page()
        create.intercept(fragment)
        create.intercept(other)
        val old = requireNotNull(fragment.findPreference("open_in_store"))
        assertEquals(null, click.intercept(other, old))
        assertEquals(null, click.intercept(fragment, FakePreference("open_in_store", "foreign")))
        fragment.replaceScreen()
        create.intercept(fragment)
        val current = requireNotNull(fragment.findPreference("open_in_store"))
        assertEquals(null, click.intercept(fragment, old))
        fragment.arguments.putInt("am_app_uid", 1010000)
        assertEquals(null, click.intercept(fragment, current))
        fragment.mPackageInfo.applicationInfo!!.uid = 1010000
        assertEquals(null, click.intercept(fragment, current))
        fragment.arguments.putInt("am_app_uid", 10000)
        fragment.mPackageInfo = AMAppInformationFragment.packageInfo("pkg.other", "/b.apk", "/data/b")
        fragment.arguments.putString("am_app_pkgname", "pkg.other")
        assertEquals(null, click.intercept(fragment, current))
        assertTrue((fragment.host as AMAppInfomationActivity).started.isEmpty())
        assertTrue((other.host as AMAppInfomationActivity).started.isEmpty())
    }

    @Test fun invalidPageIdentityCannotPublishActionsAndLongVersionCodeIsPreserved() {
        val (create, _) = appInfoHooks(javaClass.classLoader!!)
        for (invalid in listOf(
            page().apply { arguments.putInt("am_app_uid", -1) },
            page().apply { arguments.putString("am_app_pkgname", "pkg.other") },
            page().apply { mPackageInfo.applicationInfo!!.packageName = "pkg.other" },
            page().apply { mPackageInfo.applicationInfo = null }
        )) {
            create.intercept(invalid)
            assertTrue(invalid.addedKeys.isEmpty())
        }
        val valid = page().apply { mPackageInfo.versionCodeMajor = 1 }
        create.intercept(valid)
        assertEquals("4294967297", valid.findPreference("apk_versioncode").value)
    }

    @Test
    fun fragmentWithoutOwnerCannotPublishRowsOrHandleClicks() {
        val (create, click) = appInfoHooks(javaClass.classLoader!!)
        val detached = page().apply { host = null }
        create.intercept(detached)
        assertTrue(detached.addedKeys.isEmpty())
        assertEquals(null, click.intercept(detached, FakePreference("open_in_store", "store")))
    }

    private fun clickHookCount(): Int {
        return FakeXposedInterface.recordedHooks.count { it.executable.name == "onPreferenceTreeClick" }
    }

    class FakePreference(private val key: String, private val title: String) {
        fun getKey(): String = key
        fun getTitle(): CharSequence = title
    }

}

private fun page(pkg: String = "pkg.demo", activity: AMAppInfomationActivity = AMAppInfomationActivity(), uid: Int = 10000) =
    AMAppInformationFragment().apply {
        host = activity
        mPackageInfo = AMAppInformationFragment.packageInfo(pkg, "/data/app/$pkg.apk", "/data/data/$pkg")
        mPackageInfo.applicationInfo!!.uid = uid
        arguments.putString("am_app_pkgname", pkg)
        arguments.putInt("am_app_uid", uid)
    }

private fun appInfoHooks(loader: ClassLoader): Pair<FakeXposedInterface.RecordedHook, FakeXposedInterface.RecordedHook> {
    Various.AppInfoHook(securityCenterParam(loader))
    fun hook(name: String) = requireNotNull(FakeXposedInterface.findHook(AMAppInformationFragment::class.java.name, name))
    return hook("onCreatePreferences") to hook("onPreferenceTreeClick")
}

internal fun securityCenterParam(loader: ClassLoader): PackageReadyParam =
    Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
        when (method.name) {
            "getPackageName", "getProcessName" -> "com.miui.securitycenter"
            "getClassLoader" -> loader
            else -> null
        }
    } as PackageReadyParam

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AppInfoLaunchTest {
    class Host : AMAppInfomationActivity() {
        val users = mutableListOf<UserHandle>()
        var reject = false
        override fun getResources() = RuntimeEnvironment.getApplication().resources
        override fun getPackageManager() = RuntimeEnvironment.getApplication().packageManager
        override fun getSystemService(name: String) = RuntimeEnvironment.getApplication().getSystemService(name)
        fun startActivityAsUser(intent: Intent, user: UserHandle) {
            if (reject) throw SecurityException("user unavailable")
            users.add(user)
            started.add(intent)
        }
    }

    @Before fun setUp() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        modulePackageContext = RuntimeEnvironment.getApplication()
    }

    @After fun tearDown() {
        modulePackageContext = null
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
    }

    @Test fun pathCopyUsesTheCurrentRowEvenWithoutTheHostsToastResource() {
        val (create, click) = appInfoHooks(javaClass.classLoader!!)
        val activity = Host()
        val fragment = page("com.example.info", activity)
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        create.intercept(fragment)
        for (key in listOf("apk_filename", "data_path")) {
            val row = requireNotNull(fragment.findPreference(key))
            assertEquals(true, click.intercept(fragment, row))
            assertEquals(row.value, clipboard.primaryClip?.getItemAt(0)?.text)
        }
    }

    @Test fun launchUsesTheVerifiedFragmentUserAndNeverDefaultsToTheOwner() {
        val app = RuntimeEnvironment.getApplication()
        val pkg = "com.example.profile"
        val component = ComponentName(pkg, "Launcher")
        shadowOf(app.packageManager).apply {
            addActivityIfNotPresent(component)
            addIntentFilterForActivity(component, IntentFilter("android.intent.action.MAIN").apply {
                addCategory("android.intent.category.LAUNCHER")
                addCategory("android.intent.category.DEFAULT")
            })
        }
        val (create, click) = appInfoHooks(javaClass.classLoader!!)
        for (uid in listOf(10000, 1010000)) {
            val activity = Host()
            val fragment = page(pkg, activity, uid)
            create.intercept(fragment)
            val launch = requireNotNull(fragment.findPreference("launch_app"))
            assertEquals(true, click.intercept(fragment, launch))
            assertEquals(component, activity.started.single().getComponent())
            assertEquals(if (uid == 10000) emptyList() else listOf(10), activity.users.map { it.identifier })
            if (uid == 1010000) {
                activity.reject = true
                val rejected = FakeChain(click.executable, fragment, listOf(launch), false, null)
                assertEquals(true, click.hook.intercept(rejected))
                assertEquals(0, rejected.proceedCount)
            }
            fragment.arguments.putInt("am_app_uid", -1)
            assertEquals(null, click.intercept(fragment, launch))
            assertEquals(1, activity.started.size)
        }
    }
}
