package tv.withaibuild.customiuizer.mods

import android.app.ActivityOptions
import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.os.UserHandle
import android.util.MiuiMultiWindowUtils
import com.android.systemui.statusbar.notification.ExpandedNotification
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.phone.MiuiStatusBarNotificationActivityStarter
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import miui.app.MiuiFreeFormManager
import miui.app.MiuiFreeFormManager.MiuiFreeFormStackInfo
import miui.process.ForegroundInfo
import miui.process.ProcessManager
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy

class OpenNotifyInFloatingWindowHookTest {
    private val context = Application()
    private val starter = MiuiStatusBarNotificationActivityStarter(context)
    private val windows = MiuiMultiWindowUtils()
    private val creator = "com.example.creator"
    private val pending = PendingIntent(creator)
    private val content = Notification().apply { contentIntent = pending }
    private val notification = ExpandedNotification("com.example.owner").apply { notification = content }
    private val entry = NotificationEntry().apply { mSbn = notification }
    private val row = ExpandableNotificationRow().apply { mEntry = entry }
    private val draft = Intent().putExtra("android.remoteInputDraft", "draft")
    private val prefs = PrefMap<String, Any>()

    @Before fun setUp() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = prefs
        val loader = javaClass.classLoader!!
        val param = Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
            if (method.name == "getClassLoader") loader else null
        } as PackageReadyParam
        SystemUINotificationHooks.OpenNotifyInFloatingWindowHook(param)
        assertTrue(FakeXposedInterface.recordedHooks.isEmpty())
        prefs["system_notify_openinfw"] = true
        SystemUINotificationHooks.OpenNotifyInFloatingWindowHook(param)
        val installed = FakeXposedInterface.recordedHooks.map { it.executable }
        assertEquals(2, installed.size)
        assertEquals(7, installed.single { it.name == "startNotificationIntent" }.parameterCount)
    }

    @After fun tearDown() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
        ProcessManager.reset()
        MiuiFreeFormManager.stacks = emptyList()
    }

    private fun options(pkg: String = creator, original: ActivityOptions? = null, owner: Application = context) =
        invokeRecordedRomHook(windows, "getActivityOptions", listOf(owner, pkg)) { original } as ActivityOptions?

    private fun click(activity: Boolean = true, send: () -> ActivityOptions? = { options() }): ActivityOptions? {
        var calls = 0
        val result = invokeRecordedRomHook(starter, "startNotificationIntent",
            listOf(pending, draft, entry, row, false, activity, true)) { args ->
            calls++
            assertSame(pending, args[0])
            assertSame(draft, args[1])
            send()
        }
        assertEquals(1, calls)
        return result as ActivityOptions?
    }

    @Test fun onlyTheMatchingNativeReadCanSupplyOptionsAndExistingOptionsWin() {
        assertNull(options())
        click {
            assertNull(options("another.app"))
            assertNull(options(owner = Application()))
            assertEquals(creator, options()?.target)
            assertNull(options())
            null
        }
        val native = ActivityOptions("native")
        assertSame(native, click { options(original = native) })
        assertNull(options())
    }

    @Test fun substitutedOwnerAndLiveAppListsAreRespected() {
        val owner = notification.getPackageName()
        prefs["system_notify_openinfw_apps"] = setOf(owner)
        assertEquals(creator, click()?.target)
        notification.opPkg = "sender"
        assertNull(click())
        prefs["system_notify_openinfw_in_whitelist"] = true
        assertEquals(owner, click()?.target)
        prefs["system_notify_openinfw_apps"] = setOf(creator)
        assertNull(click())
        prefs["system_notify_openinfw_in_whitelist"] = false
        assertEquals(owner, click()?.target)
        prefs["system_notify_openinfw"] = false
        assertNull(click())
    }

    @Test fun nestedClicksAndFailuresDoNotLeakOptionsIntoAnotherLaunch() {
        assertEquals(creator, click {
            assertNull(click(activity = false))
            options()
        }?.target)
        val failure = IllegalStateException("host")
        assertSame(failure, assertThrows(IllegalStateException::class.java) { click { throw failure } })
        assertNull(options())
        ProcessManager.throwOnGet = IllegalArgumentException("unavailable")
        assertNull(click())
        val fatal = OutOfMemoryError()
        ProcessManager.throwOnGet = RuntimeException(fatal)
        assertSame(fatal, assertThrows(OutOfMemoryError::class.java) { click() })
        assertNull(options())
    }

    @Test fun keyguardOtherUsersAndStaleRowsKeepTheSystemLaunch() {
        starter.mIsCollapsingToShowActivityOverLockscreen = true
        assertNull(click())
        starter.mIsCollapsingToShowActivityOverLockscreen = false
        starter.mKeyguardStateController.isShowing = true
        assertNull(click())
        starter.mKeyguardStateController.isShowing = false
        notification.user = UserHandle(10)
        assertNull(click())
        starter.mLockscreenUserManager.currentUserId = 10
        assertNull(click())
        pending.creatorUserHandle = UserHandle(10)
        assertEquals(creator, click()?.target)
        row.removed = true
        assertNull(click())
        row.removed = false
        row.mEntry = NotificationEntry()
        assertNull(click())
        row.mEntry = entry
        assertNull(click {
            entry.mSbn = ExpandedNotification()
            options()
        })
    }

    @Test fun onlyOrdinaryActivityContentIntentsCanReceiveOptions() {
        pending.isActivity = false
        assertNull(click())
        pending.isActivity = true
        content.fullScreenIntent = pending
        assertNull(click())
        content.fullScreenIntent = null
        assertNull(click {
            content.contentIntent = PendingIntent(creator)
            options()
        })
        content.contentIntent = pending
        assertEquals(creator, click()?.target)
    }

    @Test fun existingWindowsAndForegroundAppsKeepTheNativePolicy() {
        for (pkg in listOf(creator, "com.miui.home")) {
            ProcessManager.foregroundInfo = ForegroundInfo(pkg)
            assertNull(click())
        }
        ProcessManager.foregroundInfo = ForegroundInfo("other")
        MiuiFreeFormManager.stacks = listOf(MiuiFreeFormStackInfo(creator))
        assertNull(click())
        MiuiFreeFormManager.stacks = List(2) { MiuiFreeFormStackInfo("app$it") }
        assertNull(click())
        MiuiFreeFormManager.stacks = listOf(MiuiFreeFormStackInfo("another"))
        assertEquals(creator, click()?.target)
    }
}
