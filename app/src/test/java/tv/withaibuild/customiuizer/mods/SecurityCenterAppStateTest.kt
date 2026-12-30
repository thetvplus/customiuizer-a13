@file:Suppress("DEPRECATION")

package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.view.Menu
import android.view.View
import android.widget.PopupMenu
import com.miui.appmanager.ApplicationsDetailsActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowToast
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.installers.SecurityCenterInstaller
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.modulePackageContext
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SecurityCenterAppStateTest {
    class Host : ApplicationsDetailsActivity() {
        var labels: Resources? = null
        override fun getResources(): Resources = labels ?: super.getResources()
    }

    private lateinit var controller: ActivityController<Host>
    private lateinit var host: Host
    private lateinit var create: FakeXposedInterface.RecordedHook
    private val pkg = "example.target"
    private val pm get() = host.packageManager
    private fun state() = pm.getApplicationEnabledSetting(pkg)

    @Before fun setUp() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
        MainModule.mPrefs["various_disableapp"] = true
        modulePackageContext = RuntimeEnvironment.getApplication()
        SecurityCenterInstaller.install(securityCenterParam(javaClass.classLoader!!))
        create = requireNotNull(FakeXposedInterface.findHook(ApplicationsDetailsActivity::class.java.name, "onCreateOptionsMenu"))
        controller = Robolectric.buildActivity(Host::class.java).setup()
        host = controller.get()
        val res = host.resources
        host.labels = object : Resources(res.assets, res.displayMetrics, res.configuration) {
            override fun getIdentifier(name: String, defType: String?, defPackage: String?): Int = when (name) {
                "app_manager_disable_text", "app_manager_disabled" -> android.R.string.cancel
                "app_manager_enable_text", "app_manager_enabled" -> android.R.string.ok
                else -> super.getIdentifier(name, defType, defPackage)
            }
        }
        bind()
    }

    @After fun tearDown() {
        if (::controller.isInitialized) controller.close()
        modulePackageContext = null
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    private fun bind(name: String = pkg, uid: Int = 10042, system: Boolean = false) {
        host.intent = Intent().putExtra("package_name", name)
        host.app = ApplicationInfo().apply {
            packageName = name
            this.uid = uid
            enabled = true
            flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0
        }
        host.info = PackageInfo().apply {
            packageName = name
            applicationInfo = host.app
        }
        shadowOf(pm).installPackage(host.info)
    }

    private fun newMenu(): Menu = PopupMenu(host, View(host)).menu

    private fun show(menu: Menu = newMenu(), accepted: Boolean = true): Menu {
        val chain = FakeChain(create.executable, host, listOf(menu), accepted, null)
        assertEquals(accepted, create.hook.intercept(chain))
        assertEquals(1, chain.proceedCount)
        return menu
    }

    @Test fun onlyTheAddedActionCanChangeTheDisplayedAppsState() {
        val menu = show()
        val action = requireNotNull(menu.findItem(666))
        assertEquals(host.getString(android.R.string.cancel), action.title)
        show(menu)
        assertEquals(1, menu.size())
        assertTrue(menu.performIdentifierAction(666, 0))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state())
        assertEquals(host.getString(android.R.string.cancel), ShadowToast.getTextOfLatestToast())
        val next = show()
        assertEquals(host.getString(android.R.string.ok), next.findItem(666).title)
        assertTrue(next.performIdentifierAction(666, 0))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, state())
        assertEquals(host.getString(android.R.string.ok), ShadowToast.getTextOfLatestToast())
    }

    @Test fun changingTheOwnerOrRemovingTheItemInvalidatesTheAction() {
        val menu = show()
        val old = requireNotNull(menu.findItem(666))
        host.app = ApplicationInfo().apply { packageName = pkg; uid = 10043 }
        menu.performIdentifierAction(666, 0)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state())
        show(menu)
        assertNull(menu.findItem(666))
        bind()
        show(menu)
        assertTrue(old !== menu.findItem(666))
        menu.removeItem(666)
        assertFalse(menu.performIdentifierAction(666, 0))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state())
    }

    @Test fun livePackageIdentityMustAgreeWithThePageEvenWhenTheIntentMatches() {
        val menu = show()
        val replacement = PackageInfo().apply {
            packageName = pkg
            applicationInfo = ApplicationInfo().apply { packageName = pkg; uid = 10043; enabled = true }
        }
        shadowOf(pm).installPackage(replacement)
        assertEquals(10043, pm.getApplicationInfo(pkg, 0).uid)
        menu.performIdentifierAction(666, 0)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state())
        assertNull(show().findItem(666))
    }

    @Test fun aWorkingNativeToggleIsNotDuplicatedAndOtherNativeActionsStayVisible() {
        bind(system = true)
        val menu = newMenu()
        var taps = 0
        val native = menu.add(0, 2, 0, android.R.string.cancel).setOnMenuItemClickListener {
            taps++
            true
        }
        show(menu)
        assertTrue(native.isVisible)
        assertNull(menu.findItem(666))
        assertTrue(menu.performIdentifierAction(2, 0))
        assertEquals(1, taps)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state())

        native.title = "uninstall updates"
        show(menu)
        assertTrue(native.isVisible)
        assertEquals(2, menu.size())
        native.setTitle(android.R.string.cancel)
        show(menu)
        assertTrue(native.isVisible)
        assertNull(menu.findItem(666))

        native.isEnabled = false
        show(menu)
        assertFalse(native.isEnabled)
        assertTrue(requireNotNull(menu.findItem(666)).isEnabled)
    }

    @Test fun aHostItemWithTheSameIdRemainsNative() {
        val menu = newMenu()
        var selected = false
        val native = menu.add(0, 666, 0, "native").setOnMenuItemClickListener { selected = true; true }
        show(menu)
        assertEquals(1, menu.size())
        assertSame(native, menu.findItem(666))
        assertTrue(menu.performIdentifierAction(666, 0))
        assertTrue(selected)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state())
    }

    @Test fun unsuccessfulCreationCannotChangeTheHostMenuOrSwallowItsFailure() {
        assertEquals(0, show(accepted = false).size())
        val menu = newMenu()
        val failure = IllegalStateException("original")
        val chain = FakeChain(create.executable, host, listOf(menu), null, failure)
        assertSame(failure, assertThrows(IllegalStateException::class.java) { create.hook.intercept(chain) })
        assertEquals(1, chain.proceedCount)
        assertEquals(0, menu.size())
    }

    @Test fun mismatchedOrIncompletePagesCannotPublishAToggle() {
        host.intent.putExtra("miui.intent.extra.USER_ID", 10)
        assertNull(show().findItem(666))
        host.intent = Intent().putExtra("package_name", "other")
        assertNull(show().findItem(666))
        host.intent.putExtra("package_name", pkg)
        host.app.uid = 1010042
        assertNull(show().findItem(666))
        host.app.uid = 10042
        host.info.applicationInfo = null
        assertNull(show().findItem(666))
        host.info = null
        assertNull(show().findItem(666))
    }

    @Test fun protectedAppsKeepTheNativeMenu() {
        for (name in listOf("com.miui.home", "com.mi.android.globallauncher", "com.miui.securitycenter")) {
            bind(name, system = true)
            val menu = newMenu()
            val native = menu.add(0, 2, 0, "native")
            show(menu)
            assertNull(menu.findItem(666))
            assertTrue(native.isVisible)
        }
    }

    @Test fun staleMenusNeverActOnAReplacementOrRevokeAnExternalChange() {
        val old = show()
        val latest = show()
        old.performIdentifierAction(666, 0)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state())
        pm.setApplicationEnabledSetting(pkg, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0)
        latest.performIdentifierAction(666, 0)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, state())
        val replacement = show()
        bind(uid = 10043)
        val before = state()
        replacement.performIdentifierAction(666, 0)
        assertEquals(before, state())
        val finishing = show()
        host.finish()
        finishing.performIdentifierAction(666, 0)
        assertEquals(before, state())
    }

    @Test fun confirmationChecksThePageAndMenuAgain() {
        bind(system = true)
        val first = show()
        assertTrue(first.performIdentifierAction(666, 0))
        val dialog = requireNotNull(ShadowAlertDialog.getLatestAlertDialog())
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state())
        show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(host.mainLooper).idle()
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state())
        val second = show()
        assertTrue(second.performIdentifierAction(666, 0))
        val pending = requireNotNull(ShadowAlertDialog.getLatestAlertDialog())
        host.intent.putExtra("miui.intent.extra.USER_ID", 10)
        pending.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(host.mainLooper).idle()
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state())
    }

    @Test fun aCancelledDialogAndAnExternalStateChangeLeaveTheSystemAppAlone() {
        bind(system = true)
        val menu = show()
        assertTrue(menu.performIdentifierAction(666, 0))
        val cancelled = requireNotNull(ShadowAlertDialog.getLatestAlertDialog())
        cancelled.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        shadowOf(host.mainLooper).idle()
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state())

        assertTrue(menu.performIdentifierAction(666, 0))
        val pending = requireNotNull(ShadowAlertDialog.getLatestAlertDialog())
        pm.setApplicationEnabledSetting(pkg, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0)
        pending.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(host.mainLooper).idle()
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, state())
    }

    @Test fun systemAppChangesOnlyAfterConfirmation() {
        bind(system = true)
        val menu = newMenu()
        val uninstall = menu.add(0, 2, 0, "uninstall")
        show(menu)
        assertTrue(uninstall.isVisible)
        assertTrue(menu.performIdentifierAction(666, 0))
        val dialog = requireNotNull(ShadowAlertDialog.getLatestAlertDialog())
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state())
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(host.mainLooper).idle()
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state())
    }
}
