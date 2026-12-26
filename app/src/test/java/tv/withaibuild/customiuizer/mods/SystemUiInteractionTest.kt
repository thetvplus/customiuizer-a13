package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.pm.ApplicationInfo
import android.view.HapticFeedbackConstants
import androidx.core.net.toUri
import com.android.systemui.qs.tileimpl.MiuiQSFactory
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.qs.tiles.MiuiNfcTile
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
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
import tv.withaibuild.customiuizer.MainModule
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

    @Test fun onlyEnabledSpecsCanClaimAnUnusedNfcTile() {
        install("system_cc_fpstile")
        for (spec in listOf("nfc", "custom_5G", "custom_other", "custom(foo)")) assertNull(create(spec))
        assertNull(create("custom_FPS", QSTileImpl()))
        val tile = MiuiNfcTile()
        assertSame(tile, create("custom_FPS", tile))
        assertNull(create("custom_FPS", tile))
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
}
