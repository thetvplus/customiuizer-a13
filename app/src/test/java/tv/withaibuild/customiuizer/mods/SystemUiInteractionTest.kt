package tv.withaibuild.customiuizer.mods

import android.app.ActivityManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.res.FakeResources
import android.content.res.Resources
import android.net.wifi.ScanResult
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RemoteViews
import androidx.core.net.toUri
import androidx.core.widget.doAfterTextChanged
import com.android.systemui.Dependency
import com.android.systemui.qs.tileimpl.MiuiQSFactory
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.qs.tiles.MiuiNfcTile
import com.android.systemui.statusbar.StatusBarWifiView
import com.android.systemui.statusbar.connectivity.MobileSignalController
import com.android.systemui.statusbar.phone.CentralSurfacesImpl
import com.android.systemui.statusbar.phone.MiuiPhoneStatusBarPolicy
import com.android.systemui.statusbar.policy.HotspotController
import com.android.systemui.statusbar.policy.LocationController
import com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView
import com.android.systemui.statusbar.views.MiuiBatteryMeterView
import com.android.systemui.statusbar.phone.StatusBarSignalPolicy.WifiIconState
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.row.NotificationContentInflaterInjector
import com.android.systemui.statusbar.notification.row.NotificationContentInflaterInjector.BuilderRemoteViews
import com.android.systemui.statusbar.notification.row.wrapper.NotificationViewWrapper
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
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
import org.robolectric.shadows.ShadowToast
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.installers.SystemUiInstaller
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.modulePackageContext
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SystemUiInteractionTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val factory = MiuiQSFactory()
    private val loader = javaClass.classLoader!!
    private val param = Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
        when (method.name) {
            "getPackageName" -> "com.android.systemui"
            "getClassLoader" -> loader
            else -> null
        }
    } as PackageReadyParam

    @Before fun setUp() {
        FakeXposedInterface.reset()
        FakeXposedInterface.resetResourceHooks()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
        modulePackageContext = context
    }

    @After fun tearDown() {
        ModuleHelper.unregisterModuleReceiver("systemui.restart")
        ModuleHelper.unregisterModuleReceiver("systemui.globalActions")
        Dependency.clear()
        HapticFeedbackUtil.events.clear()
        FakeXposedInterface.resetResourceHooks()
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
        modulePackageContext = null
    }

    private fun install(vararg keys: String) {
        for (key in keys) MainModule.mPrefs[key] = true
        SystemUIMonitorAndTileHooks.AddCustomTileHook(param)
    }

    private fun create(name: String, tile: QSTileImpl = MiuiNfcTile()): Any? {
        tile.mContext = context
        factory.nfcTileProvider = MiuiQSFactory.Provider { tile }
        return invokeRecordedRomHook(factory, "createTileInternal", listOf(name)) { null }
    }

    @Test fun windowActionsMatchTheDeclaringRomClassAndNeverRetryARejectedClose() {
        open class MiuiPolicy {
            var argument: Boolean? = null
            var retries = 0
            fun closeApp(value: Boolean): Boolean {
                argument = value
                return false
            }
            fun closeApp(): Boolean {
                retries++
                return true
            }
        }
        class HyperPolicy {
            var calls = 0
            fun closeApp(): Boolean {
                calls++
                return true
            }
        }
        val action = Intent(GlobalActions.ACTION_PREFIX + "ForceClose")
        val miui = object : MiuiPolicy() {}
        GlobalActions.WindowReceiver(miui, MiuiPolicy::class.java).onReceive(context, action)
        assertEquals(false, miui.argument)
        assertEquals(0, miui.retries)
        val hyper = HyperPolicy()
        GlobalActions.WindowReceiver(hyper, HyperPolicy::class.java).onReceive(context, action)
        assertEquals(1, hyper.calls)
    }

    @Test fun restartTargetsTheGlobalLauncherOnlyWhenItIsHome() {
        val launcher = "com.mi.android.globallauncher"
        val pm = shadowOf(context.packageManager)
        val activity = ComponentName(launcher, "Launcher")
        pm.addActivityIfNotPresent(activity)
        pm.addIntentFilterForActivity(activity, IntentFilter("android.intent.action.MAIN").apply {
            addCategory("android.intent.category.HOME")
            addCategory("android.intent.category.DEFAULT")
        })
        SystemUiInstaller.install(param)
        try {
            val host = CentralSurfacesImpl().apply { mContext = context }
            invokeRecordedRomHook(host, "start", emptyList())
            val restart = Intent(GlobalActions.ACTION_PREFIX + "RestartLauncher")
            val receiver = shadowOf(context).registeredReceivers.single { it.intentFilter.hasAction(restart.action) }
            receiver.broadcastReceiver.onReceive(context, restart)
            val manager = shadowOf(context.getSystemService(ActivityManager::class.java))
            assertTrue(manager.isPackageForceStopped(launcher))
            assertFalse(manager.isPackageForceStopped("com.miui.home"))
        } finally {
            ModuleHelper.unregisterModuleReceiver("systemui.restart")
        }
    }

    @Test fun emptyConfigurationKeepsOnlyHomeRestartActions() {
        SystemUiInstaller.install(param)
        try {
            val host = CentralSurfacesImpl().apply { mContext = context }
            invokeRecordedRomHook(host, "start", emptyList())
            val receivers = shadowOf(context).registeredReceivers
            assertTrue(receivers.any { it.intentFilter.hasAction(GlobalActions.ACTION_PREFIX + "RestartSystemUI") })
            assertFalse(receivers.any { it.intentFilter.hasAction(GlobalActions.ACTION_PREFIX + "ToggleGPS") })
        } finally {
            ModuleHelper.unregisterModuleReceiver("systemui.restart")
        }
    }

    @Test fun statusBarSeparatesRestartsAndTogglesLocationOnlyOnTheLiveReceiver() {
        MainModule.mPrefs["launcher_swipedown_action"] = 10
        MainModule.mPrefs["launcher_swipedown_toggle"] = 3
        SystemUiInstaller.install(param)
        val host = CentralSurfacesImpl().apply { mContext = context }
        fun registration(name: String) = shadowOf(context).registeredReceivers.single {
            it.intentFilter.hasAction(GlobalActions.ACTION_PREFIX + name)
        }
        try {
            invokeRecordedRomHook(host, "start", emptyList())
            val restart = registration("FastReboot")
            assertEquals("tv.withaibuild.customiuizer.r13.permission.MODULE_ACTION", restart.broadcastPermission)
            for (name in listOf("RestartSystemUI", "RestartSecurityCenter", "RestartLauncher")) {
                assertSame(restart, registration(name))
            }
            val original = registration("ToggleGPS")
            assertEquals("android.permission.STATUS_BAR", original.broadcastPermission)
            assertThrows(IllegalStateException::class.java) {
                invokeRecordedRomHook(host, "start", emptyList()) { error("failed start") }
            }
            assertSame(original, registration("ToggleGPS"))
            invokeRecordedRomHook(host, "start", emptyList())
            val current = registration("ToggleGPS")
            assertNotSame(original.broadcastReceiver, current.broadcastReceiver)
            assertNotSame(restart.broadcastReceiver, registration("FastReboot").broadcastReceiver)

            val controller = LocationController()
            Dependency.setMock(LocationController::class.java, controller)
            assertTrue(GlobalActions.handleAction(context, "launcher_swipedown"))
            val toggle = shadowOf(context).broadcastIntents.last()
            assertEquals(GlobalActions.ACTION_PREFIX + "ToggleGPS", toggle.action)
            current.broadcastReceiver.onReceive(context, toggle)
            assertTrue(controller.enabled)
            current.broadcastReceiver.onReceive(context, toggle)
            assertFalse(controller.enabled)
        } finally {
            ModuleHelper.unregisterModuleReceiver("systemui.restart")
            ModuleHelper.unregisterModuleReceiver("systemui.globalActions")
            Dependency.clear()
        }
    }

    @Test fun locationRespectsUserRestrictionsAndTheOldReceiverCannotToggleAfterReplacement() {
        val location = LocationController()
        Dependency.setMock(LocationController::class.java, location)
        val host = installToggles()
        val intent = Intent(GlobalActions.ACTION_PREFIX + "ToggleGPS")
        val old = toggleReceiver(intent)
        location.restricted = true
        old.onReceive(context, intent)
        assertFalse(location.enabled)
        assertEquals(context.getString(R.string.toggle_unavailable), ShadowToast.getTextOfLatestToast())
        location.restricted = false
        invokeRecordedRomHook(host, "start", emptyList())
        ShadowToast.reset()
        old.onReceive(context, intent)
        assertFalse(location.enabled)
        assertNull(ShadowToast.getTextOfLatestToast())
        val current = toggleReceiver(intent)
        current.onReceive(context, intent)
        assertTrue(location.enabled)
        assertEquals(context.getString(R.string.toggle_gps_on), ShadowToast.getTextOfLatestToast())
        current.onReceive(context, intent)
        assertFalse(location.enabled)
        assertEquals(context.getString(R.string.toggle_gps_off), ShadowToast.getTextOfLatestToast())
    }

    @Test fun hotspotChecksReadinessAndShowsFeedbackOnlyAfterTheRequest() {
        val hotspot = HotspotController()
        Dependency.setMock(HotspotController::class.java, hotspot)
        installToggles()
        val intent = Intent(GlobalActions.ACTION_PREFIX + "ToggleHotspot")
        val receiver = toggleReceiver(intent)
        fun toggle(label: Int) {
            ShadowToast.reset()
            receiver.onReceive(context, intent)
            assertEquals(context.getString(label), ShadowToast.getTextOfLatestToast())
        }
        hotspot.ready = false
        toggle(R.string.toggle_unavailable)
        hotspot.ready = true
        hotspot.waiting = true
        toggle(R.string.toggle_unavailable)
        hotspot.waiting = false
        hotspot.supported = false
        toggle(R.string.toggle_unavailable)
        assertTrue(hotspot.requests.isEmpty())
        hotspot.supported = true
        hotspot.denied = true
        toggle(R.string.toggle_unavailable)
        assertEquals(1, ShadowToast.shownToastCount())
        hotspot.denied = false
        toggle(R.string.toggle_hotspot_on)
        hotspot.enabled = true
        toggle(R.string.toggle_hotspot_off)
        assertEquals(listOf(true, true, false), hotspot.requests)
    }

    private fun installToggles(): CentralSurfacesImpl {
        GlobalActions.setupStatusBar(param, true)
        return CentralSurfacesImpl().also {
            it.mContext = context
            invokeRecordedRomHook(it, "start", emptyList())
        }
    }

    private fun toggleReceiver(action: Intent) = shadowOf(context).registeredReceivers.single {
        it.intentFilter.hasAction(action.action)
    }.broadcastReceiver

    @Test fun onlyEnabledSpecsCanClaimAnUnusedNfcTile() {
        install("system_cc_fpstile")
        for (spec in listOf("nfc", "custom_5G", "custom_other", "custom(foo)")) assertNull(create(spec))
        assertNull(create("custom_FPS", QSTileImpl()))
        val tile = MiuiNfcTile()
        assertSame(tile, create("custom_FPS", tile))
        assertNull(create("custom_FPS", tile))
    }

    @Test fun tileListsKeepTheirOwnOrderAndOnlyAppendMissingEnabledSpecs() {
        install("system_cc_fpstile", "system_fivegtile")
        val getter = FakeXposedInterface.findHook(Resources::class.java.name, "getString")!!
        fun stock(pkg: String, name: String, original: String): Any? {
            val table = object : FakeResources() {
                override fun getResourcePackageName(id: Int) = pkg
                override fun getResourceTypeName(id: Int) = "string"
                override fun getResourceEntryName(id: Int) = name
            }
            val chain = FakeChain(getter.executable, table, listOf(0x7f11020b), original, null)
            return getter.hook.intercept(chain).also { assertEquals(1, chain.proceedCount) }
        }
        val host = "com.android.systemui"
        val plugin = "miui.systemui.plugin"
        val miui = "miui_quick_settings_tiles_stock"
        val standard = "quick_settings_tiles_stock"
        assertEquals("wifi,pcmode,custom_5G,custom_FPS", stock(host, miui, "wifi,pcmode"))
        assertEquals("bt,wifi,custom_FPS,custom_5G", stock(plugin, standard, "bt,wifi,custom_FPS"))
        assertEquals("custom_5G,custom_FPS", stock(plugin, miui, ""))
        assertEquals("custom_5G,wifi,custom_FPS", stock(plugin, standard, "custom_5G,wifi,custom_FPS"))
        assertEquals("internet,bt", stock(host, standard, "internet,bt"))
    }

    @Test fun missingFrameRateServiceNeverFallsThroughToNfc() {
        install("system_cc_fpstile")
        val tile = create("custom_FPS") as MiuiNfcTile
        for (name in listOf("handleClick", "handleShowStateMessage")) {
            val args = if (name == "handleClick") listOf(null) else emptyList()
            invokeRecordedRomHook(tile, name, args) { fail("unexpected NFC action") }
            val failure = IllegalStateException("native")
            assertSame(failure, assertThrows(IllegalStateException::class.java) {
                invokeRecordedRomHook(MiuiNfcTile(), name, args) { throw failure }
            })
        }
        invokeRecordedRomHook(tile, "handleUpdateState", listOf(tile.mState, null)) { fail("NFC state") }
        assertEquals(1, tile.mState.state)
        assertEquals(context.getString(tv.withaibuild.customiuizer.R.string.qs_toggle_fps), tile.mState.label)
    }

    @Test fun failedRequiredHookRollsBackFactoryAndOverrides() {
        FakeXposedInterface.failHook("handleClick")
        install("system_fivegtile")
        assertFalse(FakeXposedInterface.recordedHooks.any {
            it.executable.declaringClass.name.startsWith("com.android.systemui.")
        })
    }

    @Test fun stoppingTheOldTileLeavesTheCurrentObserverAndDiscardsQueuedChanges() {
        install("system_fivegtile")
        val old = create("custom_5G") as MiuiNfcTile
        val current = create("custom_5G") as MiuiNfcTile
        val resolver = shadowOf(context.contentResolver)
        val setting = "content://settings/global/fiveg_user_enable".toUri()
        val dual = "content://settings/global/dual_nr_enabled".toUri()
        fun listen(tile: MiuiNfcTile, active: Boolean) {
            invokeRecordedRomHook(tile, "handleSetListening", listOf(active)) { fail("NFC registration") }
        }
        try {
            listen(old, true)
            val first = resolver.getContentObservers(setting).single()
            listen(old, true)
            assertSame(first, resolver.getContentObservers(dual).single())
            listen(current, true)
            first.dispatchChange(false, setting)
            listen(old, false)
            listen(old, false)
            resolver.getContentObservers(dual).single().dispatchChange(false, dual)
            shadowOf(context.mainLooper).idle()
            assertEquals(0, old.refreshes)
            assertEquals(1, current.refreshes)
        } finally {
            listen(old, false)
            listen(current, false)
        }
        assertTrue(resolver.getContentObservers(setting).isEmpty())
        assertTrue(resolver.getContentObservers(dual).isEmpty())
    }

    @Test fun hapticsRunOnceOnlyAfterSuccessfulAvailableClicks() {
        MainModule.mPrefs["system_qshaptics"] = "2"
        SystemNotificationAndShareHooks.QSHapticHook(param)
        val tile = QSTileImpl().apply { mContext = context }
        fun click() = invokeRecordedRomHook(tile, "click", listOf(null))
        click()
        tile.mState.state = 0
        click()
        tile.mState.state = 2
        MainModule.mPrefs["system_qshaptics"] = "3"
        MainModule.mPrefs["system_qshaptics_ignore"] = true
        click()
        val failure = IllegalStateException("click")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(tile, "click", listOf(null)) { throw failure }
        })
        MainModule.mPrefs["system_qshaptics"] = "1"
        click()
        assertEquals(listOf(HapticFeedbackConstants.VIRTUAL_KEY to false,
            HapticFeedbackConstants.LONG_PRESS to true), HapticFeedbackUtil.events)
    }

    @Test fun notificationBuilderReceivesAllColorsAfterResetAndRebind() {
        val builder = Notification.Builder(context, "alerts")
        for (reset in listOf(true, false)) {
            val primary = if (reset) 2 else 5
            SystemNotificationAndShareHooks.NotificationPalette(context.applicationInfo, false, 1, primary, 3, 4)
                .applyTo(builder, reset)
            val colors = XposedHelpers.getObjectField(builder, "mColors")
            assertEquals(1, XposedHelpers.getIntField(colors, "mProtectionColor"))
            assertEquals(primary, XposedHelpers.getIntField(colors, "mPrimaryTextColor"))
            assertEquals(3, XposedHelpers.getIntField(colors, "mSecondaryTextColor"))
        }
    }

    @Test fun notificationTextUsesTheSystemUiContextOnBothContentSignatures() {
        MainModule.mPrefs["system_colorizenotifs"] = "2"
        SystemNotificationAndShareHooks.ColorizeNotificationCardHook(param)
        val host = object : ContextWrapper(context) {
            private val table = object : FakeResources() {
                override fun getIdentifier(name: String, defType: String?, defPackage: String?): Int = when (name) {
                    "title" -> 101
                    "text" -> 102
                    else -> 0
                }
            }
            override fun getResources(): Resources = table
        }
        val builder = Notification.Builder(context, "alerts")
        val notification = XposedHelpers.getObjectField(builder, "mN") as Notification
        val app = context.applicationInfo
        XposedHelpers.callMethod(notification.extras, "putParcelable", "android.appInfo", app)
        SystemNotificationAndShareHooks.NotificationPalette(app, host.resources.configuration.isNightModeActive,
            1, 2, 3, 4).attachTo(notification)
        fun apply(name: String, args: List<Any>, views: RemoteViews) {
            val hook = FakeXposedInterface.recordedHooks.single {
                it.executable.declaringClass === NotificationContentInflaterInjector::class.java &&
                    it.executable.name == name && it.executable.parameterCount == args.size
            }
            val chain = FakeChain(hook.executable, null, args, views, null)
            assertSame(views, hook.hook.intercept(chain))
            assertEquals(1, chain.proceedCount)
            assertNull(chain.proceedArgs)
        }
        val short = listOf(builder, false, host)
        val extended = short + context
        // The extra argument belongs to the posting app. Resolve IDs on the first call.
        for ((name, args) in listOf("createMiuiContentView" to extended, "createMiuiContentView" to short,
            "createMiuiExpandedView" to listOf(builder, host), "createMiuiPublicView" to listOf(builder, host))) {
            val views = BuilderRemoteViews(context.packageName)
            apply(name, args, views)
            assertEquals(listOf(101 to 2, 102 to 3), views.colors)
        }
        val custom = object : RemoteViews(context.packageName, android.R.layout.simple_list_item_2) {
            var writes = 0
            override fun setTextColor(viewId: Int, color: Int) { writes++ }
        }
        apply("createMiuiContentView", extended, custom)
        apply("createMiuiExpandedView", listOf(builder, host), custom)
        assertEquals(0, custom.writes)
    }

    @Test fun compactActionsOnlyRelayoutChangedViewsAndKeepHorizontalMargins() {
        SystemNotificationAndShareHooks.CompactNotificationsHook(param)
        val hook = FakeXposedInterface.recordedHooks.single { it.executable.declaringClass == NotificationViewWrapper::class.java }
        assertEquals(3, hook.executable.parameterCount)
        val container = FrameLayout(context).apply {
            id = resources.getIdentifier("actions_container", "id", "android")
            assertNotEquals(0, id)
        }
        val actions = object : LinearLayout(context) {
            var writes = 0
            override fun setLayoutParams(params: ViewGroup.LayoutParams) { writes++; super.setLayoutParams(params) }
        }
        actions.setPadding(1, 2, 3, 4)
        container.addView(actions, FrameLayout.LayoutParams(100, 80))
        val button = object : View(context) {
            var writes = 0
            override fun setLayoutParams(params: ViewGroup.LayoutParams) { writes++; super.setLayoutParams(params) }
        }
        actions.addView(button, LinearLayout.LayoutParams(50, 85).apply { setMargins(6, 7, 8, 9) })
        val wrapper = NotificationViewWrapper(container)
        fun wrap() {
            val chain = FakeChain(hook.executable, null, listOf(context, container, ExpandableNotificationRow(context)), wrapper, null)
            assertSame(wrapper, hook.hook.intercept(chain))
            assertEquals(1, chain.proceedCount)
        }
        wrap()
        val height = Math.round(39 * context.resources.displayMetrics.density)
        assertEquals(height, actions.layoutParams.height)
        assertEquals(0, actions.paddingRight)
        val lp = button.layoutParams as LinearLayout.LayoutParams
        assertEquals(height, lp.height)
        assertEquals(listOf(6, 0, 8, 0), listOf(lp.leftMargin, lp.topMargin, lp.rightMargin, lp.bottomMargin))
        actions.writes = 0
        button.writes = 0
        wrap()
        assertEquals(0, actions.writes)
        assertEquals(0, button.writes)
        lp.topMargin = 4
        wrap()
        assertEquals(0, actions.writes)
        assertEquals(1, button.writes)
        assertEquals(0, lp.topMargin)
    }

    @Test fun notificationTintFollowsTheSelectedUserAndCurrentTheme() {
        val prefs = MainModule.mPrefs
        prefs["system_colorizenotifs"] = "3"
        prefs["system_colorizenotifs_apps"] = setOf(context.packageName)
        SystemNotificationAndShareHooks.ColorizeNotificationCardHook(param)
        val manager = context.getSystemService(NotificationManager::class.java)!!
        manager.notify(1, Notification.Builder(context, "alerts").setSmallIcon(android.R.drawable.ic_dialog_info).build())
        val posted = manager.activeNotifications.single()
        val n = posted.notification!!
        val info = ApplicationInfo().apply { packageName = context.packageName }
        XposedHelpers.callMethod(n.extras, "putParcelable", "android.appInfo", info)
        val row = ExpandableNotificationRow(context).apply {
            mEntry = NotificationEntry().apply { mSbn = posted }
        }
        val dark = context.resources.configuration.isNightModeActive
        fun attach(night: Boolean) {
            SystemNotificationAndShareHooks.NotificationPalette(info, night, 1, 2, 3, 0xff112233.toInt()).attachTo(n)
        }
        fun update() {
            invokeRecordedRomHook(row, "updateNotificationColor", emptyList())
            invokeRecordedRomHook(row, "onNotificationUpdated", emptyList())
        }
        attach(dark)
        update()
        update()
        assertEquals(3, row.mNotificationColor)
        assertEquals(0x9e112233.toInt(), row.mCurrentBackgroundTint)
        assertEquals(1, row.tintChanges)

        row.mCurrentBackgroundTint = 0
        info.uid += 100_000
        update()
        assertEquals(0, row.mNotificationColor)
        attach(!dark)
        update()
        assertEquals(0, row.mNotificationColor)
        attach(dark)
        prefs["system_colorizenotifs"] = "2"
        update()
        assertEquals(0, row.mNotificationColor)
        assertEquals(0, row.mCurrentBackgroundTint)
        assertEquals(1, row.tintChanges)
        manager.cancel(1)
    }

    @Test fun wifiStandardDoesNotChangeTheStateSharedWithOtherViews() {
        MainModule.mPrefs["system_statusbaricons_wifistandard"] = "2"
        SystemStatusBarMoreHooks.DisplayWifiStandardHook(param)
        val wifi = StatusBarWifiView(context)
        val shared = WifiIconState(6, false)
        invokeRecordedRomHook(wifi, "applyWifiState", listOf(shared))
        assertFalse(shared.showWifiStandard)
        assertEquals("6", wifi.mWifiStandardView.text.toString())
        MainModule.mPrefs["system_statusbaricons_wifistandard"] = "1"
        invokeRecordedRomHook(wifi, "applyWifiState", listOf(shared))
        assertEquals(View.GONE, wifi.mWifiStandardView.visibility)
    }

    @Test fun wifiRoamingUpdatesTheNumberWithoutRebindingUnchangedText() {
        MainModule.mPrefs["system_statusbaricons_wifistandard"] = "2"
        SystemStatusBarMoreHooks.DisplayWifiStandardHook(param)
        val wifi = StatusBarWifiView(context)
        var updates = 0
        wifi.mWifiStandardView.doAfterTextChanged { updates++ }
        for (code in listOf(5, 6, 6)) {
            val state = WifiIconState(code, true)
            invokeRecordedRomHook(wifi, "applyWifiState", listOf(state)) { args ->
                assertSame(state, args.single())
                wifi.applyWifiState(state)
            }
            assertEquals("$code", wifi.mWifiStandardView.text.toString())
        }
        assertEquals(2, updates)
        for (code in listOf(ScanResult.WIFI_STANDARD_11BE, ScanResult.WIFI_STANDARD_11BE, ScanResult.WIFI_STANDARD_11AX)) {
            invokeRecordedRomHook(wifi, "applyWifiState", listOf(WifiIconState(code, true)))
            assertEquals(if (code == ScanResult.WIFI_STANDARD_11BE) "7" else "6", wifi.mWifiStandardView.text.toString())
        }
        assertEquals(4, updates)
        val failure = IllegalStateException("host")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(wifi, "applyWifiState", listOf(WifiIconState(7, false))) { throw failure }
        })
        assertEquals("6", wifi.mWifiStandardView.text.toString())
        val custom = "Wi-Fi 6E"
        wifi.mWifiStandardView.text = custom
        invokeRecordedRomHook(wifi, "applyWifiState", listOf(WifiIconState(6, true)))
        assertEquals(custom, wifi.mWifiStandardView.text.toString())
    }

    @Test fun wifiStandardPreservesTheHostWifi7LabelAndSkipsMeteredViews() {
        MainModule.mPrefs["system_statusbaricons_wifistandard"] = "2"
        SystemStatusBarMoreHooks.DisplayWifiStandardHook(param)
        val wifi = StatusBarWifiView(context)
        val label = wifi.mWifiStandardView
        val shared = WifiIconState(ScanResult.WIFI_STANDARD_11BE, false)
        var updates = 0
        label.doAfterTextChanged { updates++ }
        repeat(2) { index ->
            invokeRecordedRomHook(wifi, "applyWifiState", listOf(shared)) { args ->
                val input = args.single() as WifiIconState
                assertTrue(input.showWifiStandard)
                assertEquals(ScanResult.WIFI_STANDARD_11BE, input.wifiStandard)
                if (index == 0) label.text = "7"
            }
            assertEquals("7", label.text.toString())
            assertFalse(shared.showWifiStandard)
            assertEquals(1, updates)
        }
        invokeRecordedRomHook(wifi, "applyWifiState", listOf(shared)) {
            label.visibility = View.GONE
            label.text = "6"
        }
        assertEquals(View.GONE, label.visibility)
        assertEquals("6", label.text.toString())
    }

    @Test fun clearingTheMobileOverrideRestoresTheNativeName() {
        val prefs = MainModule.mPrefs
        prefs["system_4gtolte"] = true
        SystemStatusBarMoreHooks.MobileNetworkTypeHook(param)
        val mobile = MobileSignalController()
        fun name() = invokeRecordedRomHook(mobile, "getMobileTypeName", listOf(4))
        assertEquals("LTE+", name())
        prefs["system_4gtolte"] = false
        assertEquals("4G+", name())
        prefs["system_statusbar_mobiletype_single"] = true
        prefs["system_statusbar_mobile_showname"] = "LTE"
        assertEquals("LTE", name())
        prefs["system_statusbar_mobiletype_single"] = false
        assertEquals("4G+", name())
    }

    @Test fun missingPercentMarkAndInnerBoltDoNotBlockOtherBatteryOptions() {
        val prefs = MainModule.mPrefs
        for (option in 2..4) prefs["system_statusbaricons_battery$option"] = true
        SystemStatusBarMoreHooks.HideIconsBattery2Hook(param)
        val status = MiuiBatteryMeterView(context)
        val panel = MiuiBatteryMeterView(context)
        val bar = MiuiPhoneStatusBarView().apply { mBattery = status }
        invokeRecordedRomHook(bar, "onFinishInflate", emptyList())
        for (meter in listOf(status, panel)) {
            invokeRecordedRomHook(meter, "updateChargeAndText", emptyList())
            assertEquals(View.GONE, meter.mBatteryChargingView.visibility)
        }
        assertEquals(View.GONE, status.mBatteryPercentView.visibility)
        assertEquals(View.VISIBLE, panel.mBatteryPercentView.visibility)
    }

    @Test fun bluetoothUsesTheHostSlotAndKeepsConnectedDevicesVisible() {
        val prefs = MainModule.mPrefs
        prefs["system_statusbaricons_bluetooth"] = "2"
        SystemStatusBarMoreHooks.HideIconsBluetoothHook(param)
        val policy = MiuiPhoneStatusBarPolicy()
        fun update() = invokeRecordedRomHook(policy, "updateBluetooth", emptyList())
        update()
        policy.mBluetooth.connected = true
        update()
        prefs["system_statusbaricons_bluetooth"] = "3"
        update()
        assertEquals(listOf(true, false, true, true, false), policy.mIconController.bluetooth)
    }

    @Test fun wifiActivityPreservesGoneAndFailedUpdates() {
        MainModule.mPrefs["system_networkindicator_wifi"] = true
        SystemStatusBarMoreHooks.NetworkIndicatorWifi(param)
        val wifi = StatusBarWifiView(context)
        val activity = wifi.mWifiActivityView
        fun update() = invokeRecordedRomHook(wifi, "applyWifiState", listOf(WifiIconState(6, true)))
        update()
        assertEquals(View.INVISIBLE, activity.visibility)
        activity.visibility = View.GONE
        update()
        assertEquals(View.GONE, activity.visibility)
        activity.visibility = View.VISIBLE
        assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(wifi, "applyWifiState", listOf(WifiIconState(6, true))) { error("host") }
        }
        assertEquals(View.VISIBLE, activity.visibility)
        invokeRecordedRomHook(wifi, "applyWifiState", listOf(null))
        assertEquals(View.VISIBLE, activity.visibility)
        MainModule.mPrefs["system_networkindicator_wifi"] = false
        update()
        assertEquals(View.VISIBLE, activity.visibility)
    }
}
