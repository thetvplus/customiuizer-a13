package tv.withaibuild.customiuizer.mods.vpn

import android.app.Application
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TransportInfo
import android.net.wifi.WifiInfo
import android.os.Handler
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.NetworkDecision.*
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings.NetworkRules
import tv.withaibuild.customiuizer.utils.WifiIdentity
import tv.withaibuild.customiuizer.utils.PrefMap
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings as Settings
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class VpnNetworkMonitorTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val callbacks get() = shadowOf(app.getSystemService(ConnectivityManager::class.java)).networkCallbacks
    private val rules = NetworkRules(setOf(WifiIdentity("Home", null)))
    private val home = ShadowNetwork.newInstance(101)
    private val mobile = ShadowNetwork.newInstance(102)
    private var changes = 0
    private val monitor = VpnNetworkMonitor(app, Handler(app.mainLooper, null)) { changes++ }

    @After fun close() = monitor.close()

    private fun caps(transport: Int) = ShadowNetworkCapabilities.newInstance().apply {
        shadowOf(this).addTransportType(transport)
        shadowOf(this).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun wifi(name: String, mac: String = "aa:bb:cc:dd:ee:ff") =
        caps(NetworkCapabilities.TRANSPORT_WIFI).apply {
            shadowOf(this).setTransportInfo(WifiInfo.Builder().setSsid(name.toByteArray()).setBssid(mac).build())
        }

    @Test fun includeAndExcludeAreComplementsOnlyForKnownNetworks() {
        val cellular = caps(NetworkCapabilities.TRANSPORT_CELLULAR)
        val ethernet = caps(NetworkCapabilities.TRANSPORT_ETHERNET)
        val unknownWifi = caps(NetworkCapabilities.TRANSPORT_WIFI)
        val mixed = caps(NetworkCapabilities.TRANSPORT_WIFI).apply {
            shadowOf(this).addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
        }
        for (only in listOf(false, true)) {
            val hit = if (only) ALLOW else EXCLUDE
            val miss = if (only) EXCLUDE else ALLOW
            fun verify(filter: NetworkRules, vararg expected: Pair<NetworkCapabilities, VpnAutoSwitchPolicy.NetworkDecision>) {
                val config = filter.copy(onlySelected = only)
                assertEquals(WAIT, monitor.decision(config))
                val callback = callbacks.single()
                callback.onAvailable(home)
                for ((caps, result) in expected) {
                    callback.onCapabilitiesChanged(home, caps)
                    assertEquals("$config / $caps", result, monitor.decision(config))
                }
                callback.onLost(home)
            }
            verify(rules, wifi("Home") to hit, wifi("Cafe") to miss, cellular to miss, ethernet to miss,
                unknownWifi to WAIT, mixed to WAIT)
            verify(rules.copy(mobile = true), cellular to hit, wifi("Home") to hit, wifi("Cafe") to miss)
            verify(NetworkRules(mobile = true), cellular to hit, unknownWifi to miss, ethernet to miss, mixed to WAIT)
            verify(NetworkRules(allWifi = true), cellular to miss, unknownWifi to hit, ethernet to miss, mixed to WAIT)
            verify(NetworkRules(allWifi = true, mobile = true), mixed to hit, ethernet to miss)
            assertEquals(miss, monitor.decision(NetworkRules(onlySelected = only)))
            assertTrue(callbacks.isEmpty())
        }
    }

    @Test fun unfilteredClientWatchesOnlyUntilConfirmationAndNeverClaimsAReplacementAfterHandoff() {
        val target = Settings.Target("app", "vpn.client")
        val options = Settings.Options(true, target, setOf("video.app"), true, closeDelaySeconds = 0)
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(false)
        for (route in listOf("stable", "replaced", "lost")) {
            val backend = VpnAutoSwitchCoordinatorTest.Backend()
            lateinit var c: VpnAutoSwitchCoordinator
            val watcher = VpnNetworkMonitor(app, Handler(app.mainLooper, null)) { c.policy.observeRoute(it) }
            c = VpnAutoSwitchCoordinator(options, backend, watcher::watchHandoffs)
            backend.afterStart = { callbacks.single().onAvailable(home) }
            assertTrue(callbacks.isEmpty())
            c.policy.resumed("video.app", 0, 1, Any())
            assertEquals(Settings.START_TIMEOUT, c.reconcile(100))
            val callback = callbacks.single()
            callback.onAvailable(home)
            callback.onCapabilitiesChanged(home, caps(NetworkCapabilities.TRANSPORT_WIFI))
            callback.onLost(mobile)
            c.reconcile(150)
            assertSame(callback, callbacks.single())
            if (route == "lost") callback.onLost(home)
            if (route != "stable") callback.onAvailable(mobile)
            // A same-package session can arrive before the handler processes the route change.
            val session = VpnAutoSwitchPolicy.Session(target, Any())
            backend.state = VpnAutoSwitchPolicy.Snapshot(true, session = session)
            c.reconcile(200)
            assertTrue(callbacks.isEmpty())
            assertEquals(route, route == "stable", session === c.policy.owned)
            callback.onLost(home)
            c.policy.removed(1, 0, 300)
            c.reconcile(300)
            assertEquals(route, if (route == "stable") listOf(session) else emptyList(), backend.stops)
            assertFalse(c.active)
        }
    }

    @Test fun coalescedRouteCallbacksCannotHideAnInterruptionDuringClientStart() {
        val target = Settings.Target("app", "vpn.client")
        val policy = VpnAutoSwitchPolicy(Settings.Options(true, target, setOf("app.a"), true, networkRules = rules))
        val watcher = VpnNetworkMonitor(app, Handler(app.mainLooper, null), policy::observeRoute)
        try {
            assertEquals(WAIT, watcher.decision(rules))
            val callback = callbacks.single()
            callback.onAvailable(mobile)
            callback.onCapabilitiesChanged(mobile, caps(NetworkCapabilities.TRANSPORT_CELLULAR))
            policy.resumed("app.a", 0, 1, Any())
            assertEquals(VpnAutoSwitchPolicy.Action.START,
                policy.evaluate(VpnAutoSwitchPolicy.Snapshot(true), 100, watcher.decision(rules)))

            // Both callbacks run before the handler can reconcile the new session.
            callback.onAvailable(home)
            callback.onCapabilitiesChanged(home, wifi("Cafe"))
            assertEquals(ALLOW, watcher.decision(rules))
            val manual = VpnAutoSwitchPolicy.Session(target, Any())
            policy.evaluate(VpnAutoSwitchPolicy.Snapshot(true, session = manual), 200, watcher.decision(rules))
            assertNull(policy.owned)
            assertEquals(VpnAutoSwitchPolicy.Status.EXISTING, policy.status)
        } finally {
            watcher.close()
        }
    }

    @Test fun editingRulesUsesTheLatestIdentityWithoutRestartingTheRequest() {
        monitor.decision(rules)
        val callback = callbacks.single()
        callback.onAvailable(home)
        callback.onCapabilitiesChanged(home, wifi("Home"))
        assertEquals(EXCLUDE, monitor.decision(rules))
        assertEquals(ALLOW, monitor.decision(rules.copy(onlySelected = true)))
        val exact = NetworkRules(setOf(WifiIdentity("Home", "aa:bb:cc:dd:ee:44")))
        // Roaming within the same SSID does not change the current decision, but matters for the next edit.
        callback.onCapabilitiesChanged(home, wifi("Home", "aa:bb:cc:dd:ee:44"))
        assertEquals(EXCLUDE, monitor.decision(exact))
        assertEquals(ALLOW, monitor.decision(NetworkRules(setOf(WifiIdentity("Cafe", null)))))
        assertEquals(1, changes)
        assertSame(callback, callbacks.single())

        callback.onCapabilitiesChanged(home, caps(NetworkCapabilities.TRANSPORT_WIFI))
        assertEquals(WAIT, monitor.decision(exact))
        callback.onCapabilitiesChanged(home, wifi("Home"))
        callback.onAvailable(mobile)
        assertEquals(WAIT, monitor.decision(rules))
        callback.onCapabilitiesChanged(mobile, caps(NetworkCapabilities.TRANSPORT_CELLULAR))
        callback.onLost(home)
        assertEquals(EXCLUDE, monitor.decision(rules.copy(mobile = true)))
        callback.onLost(mobile)
        assertEquals(WAIT, monitor.decision(rules))
        assertSame(callback, callbacks.single())
    }

    @Test fun nonUtf8SsidsAreDistinctFromTextAndRoundTripUpTo32Bytes() {
        val short = WifiIdentity.from("fffe", null)!!
        val literal = WifiIdentity.from("\"fffe\"", null)!!
        val long = WifiIdentity.from("ff".repeat(32), "aa:bb:cc:dd:ee:ff")!!
        assertNotEquals(literal, short)
        assertTrue(short.binary && long.binary)
        assertFalse(literal.binary)
        val saved = setOf(short, literal, long)
        assertEquals(saved, NetworkRules.decode(saved.mapTo(mutableSetOf(), NetworkRules::encode)))
        assertTrue(NetworkRules.decode(setOf("#|fg", "#|f", "#|" + "ff".repeat(33))).isEmpty())
        val config = NetworkRules(setOf(short, long))
        monitor.decision(config)
        val callback = callbacks.single()
        callback.onAvailable(home)
        fun check(bytes: ByteArray, expected: VpnAutoSwitchPolicy.NetworkDecision) {
            callback.onCapabilitiesChanged(home, caps(NetworkCapabilities.TRANSPORT_WIFI).apply {
                shadowOf(this).setTransportInfo(WifiInfo.Builder().setSsid(bytes).setBssid("aa:bb:cc:dd:ee:ff").build())
            })
            assertEquals(expected, monitor.decision(config))
        }
        check("fffe".toByteArray(), ALLOW)
        check(byteArrayOf(-1, -2), EXCLUDE)
        check(ByteArray(32) { -1 }, EXCLUDE)
        check(ByteArray(17) { -1 }, ALLOW)
    }

    @Test fun carrierVcnUsesItsUnderlyingWifiAndDoesNotGuessWhenRedacted() {
        val vcn = Class.forName("android.net.vcn.VcnTransportInfo")
        val overWifi = vcn.getConstructor(WifiInfo::class.java)
        val sim = vcn.getConstructor(Int::class.javaPrimitiveType)
        monitor.decision(rules)
        val callback = callbacks.single()
        callback.onAvailable(home)
        fun check(info: Any, expected: VpnAutoSwitchPolicy.NetworkDecision) {
            callback.onCapabilitiesChanged(home, caps(NetworkCapabilities.TRANSPORT_CELLULAR).apply {
                shadowOf(this).setTransportInfo(info as TransportInfo)
            })
            assertEquals(expected, monitor.decision(rules))
        }
        check(overWifi.newInstance(wifi("Home").transportInfo), EXCLUDE)
        check(overWifi.newInstance(wifi("Other").transportInfo), ALLOW)
        check(sim.newInstance(1), ALLOW)
        check(sim.newInstance(-1), WAIT)
        val both = NetworkRules(allWifi = true, mobile = true)
        monitor.decision(both)
        val next = callbacks.single()
        next.onAvailable(home)
        next.onCapabilitiesChanged(home, caps(NetworkCapabilities.TRANSPORT_CELLULAR).apply {
            shadowOf(this).setTransportInfo(sim.newInstance(-1) as TransportInfo)
        })
        assertEquals(EXCLUDE, monitor.decision(both))
        assertEquals(ALLOW, monitor.decision(both.copy(onlySelected = true)))
        assertEquals(WAIT, monitor.decision(both.copy(mobile = false)))
        assertSame(next, callbacks.single())
    }

    @Test fun bestNetworkHandoffsIgnoreStaleEventsAndDuplicateCapabilities() {
        assertEquals(WAIT, monitor.decision(rules))
        val callback = callbacks.single()
        callback.onAvailable(home)
        assertEquals(WAIT, monitor.decision(rules))
        callback.onCapabilitiesChanged(home, wifi("Home"))
        assertEquals(EXCLUDE, monitor.decision(rules))
        callback.onCapabilitiesChanged(home, wifi("Home", "aa:bb:cc:dd:ee:11"))
        assertEquals(1, changes)
        callback.onAvailable(mobile)
        assertEquals(WAIT, monitor.decision(rules))
        callback.onCapabilitiesChanged(mobile, caps(NetworkCapabilities.TRANSPORT_CELLULAR))
        callback.onLost(home)
        callback.onCapabilitiesChanged(home, wifi("Home"))
        assertEquals(ALLOW, monitor.decision(rules))
        callback.onLost(mobile)
        assertEquals(WAIT, monitor.decision(rules))
        callback.onAvailable(home)
        callback.onCapabilitiesChanged(home, wifi("home"))
        assertEquals(ALLOW, monitor.decision(rules))
        callback.onCapabilitiesChanged(home, wifi("Home"))
        assertEquals(EXCLUDE, monitor.decision(rules))
        monitor.close()
        val count = changes
        callback.onLost(home)
        assertEquals(count, changes)
        assertTrue(callbacks.isEmpty())
    }

    @Test fun settingsReplyFollowsReconciliationAndFinishesOnceOnTimeoutReplacementOrClose() {
        val handler = Handler(app.mainLooper, null)
        val queue = shadowOf(app.mainLooper)
        val events = mutableListOf<String>()
        val watcher = VpnNetworkMonitor(app, handler) { handler.post { events.add("reconcile") } }
        try {
            watcher.decision(rules)
            val first = callbacks.single()
            assertTrue(watcher.awaitInitialIdentity { events.add(watcher.decision(rules).name) })
            first.onAvailable(home)
            first.onCapabilitiesChanged(home, wifi("Home"))
            queue.idle()
            assertEquals(listOf("reconcile", "EXCLUDE"), events)
            assertFalse(watcher.awaitInitialIdentity { fail() })
            first.onLost(home)
            assertFalse(watcher.awaitInitialIdentity { fail() })
            queue.idle()
            assertEquals("reconcile", events.last())
            watcher.close()
            watcher.decision(rules)
            assertTrue(watcher.awaitInitialIdentity { events.add("replaced") })
            assertTrue(watcher.awaitInitialIdentity { events.add("timeout") })
            first.onCapabilitiesChanged(home, wifi("Other"))
            queue.idle()
            assertEquals("replaced", events.last())
            queue.idleFor(Duration.ofSeconds(1))
            assertEquals("timeout", events.last())
            assertTrue(watcher.awaitInitialIdentity { events.add("closed") })
            watcher.close()
            queue.idleFor(Duration.ofSeconds(2))
            assertEquals(listOf("reconcile", "EXCLUDE", "reconcile", "replaced", "timeout", "closed"), events)
        } finally {
            watcher.close()
        }
    }

    @Test fun exactAccessPointNeedsBothIdentifiersAndRejectsVpnOverlays() {
        val exact = NetworkRules(setOf(WifiIdentity("Home", "aa:bb:cc:dd:ee:ff")))
        monitor.decision(exact)
        val callback = callbacks.single()
        callback.onAvailable(home)
        fun checkCaps(value: NetworkCapabilities, expected: VpnAutoSwitchPolicy.NetworkDecision) {
            callback.onCapabilitiesChanged(home, value)
            assertEquals(expected, monitor.decision(exact))
        }
        checkCaps(wifi("Home"), EXCLUDE)
        checkCaps(wifi("Home", "02:00:00:00:00:00"), WAIT)
        checkCaps(wifi("Home", "aa:bb:cc:dd:ee:44"), ALLOW)
        checkCaps(wifi("Other"), ALLOW)
        checkCaps(wifi("Home").apply { shadowOf(this).addTransportType(NetworkCapabilities.TRANSPORT_VPN) }, WAIT)
        checkCaps(caps(NetworkCapabilities.TRANSPORT_WIFI), WAIT)
    }

    @Test fun locationOffAndRedactionNeverTurnTheExcludedHomeNetworkIntoAMiss() {
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(false)
        val homeRules = NetworkRules(setOf(WifiIdentity("MeshRouter")))
        assertEquals(WAIT, monitor.decision(homeRules))
        val first = callbacks.single()
        first.onAvailable(home)
        first.onCapabilitiesChanged(home, wifi("<unknown ssid>"))
        assertEquals(WAIT, monitor.decision(homeRules))
        assertSame(first, callbacks.single())
        assertTrue(monitor.retryRedactedWifi())
        assertEquals(WAIT, monitor.decision(homeRules))
        val next = callbacks.single()
        assertNotSame(first, next)
        next.onAvailable(home)
        next.onCapabilitiesChanged(home, wifi("MeshRouter", "02:00:00:00:00:00"))
        first.onCapabilitiesChanged(home, wifi("Other"))
        assertEquals(EXCLUDE, monitor.decision(homeRules))
        assertFalse(monitor.retryRedactedWifi())
        assertEquals(ALLOW, monitor.decision(homeRules.copy(onlySelected = true)))
        next.onAvailable(mobile)
        next.onCapabilitiesChanged(mobile, caps(NetworkCapabilities.TRANSPORT_CELLULAR))
        assertEquals(ALLOW, monitor.decision(homeRules))
        assertFalse(app.getSystemService(LocationManager::class.java).isLocationEnabled)
    }

    @Test fun storedRulesGateRealStartAndStopCommandsAcrossTheHandoff() {
        val prefs = PrefMap<String, Any>().apply {
            put(Settings.STORAGE + "enabled", true)
            put(Settings.STORAGE + "client", "vpn.client")
            put(Settings.STORAGE + "apps", setOf("video.app"))
            put(Settings.STORAGE + "exclude_networks", setOf("|HomeRouter"))
        }
        val commands = mutableListOf<String>()
        val backend = object : VpnAutoSwitchCoordinator.Backend {
            var session: VpnAutoSwitchPolicy.Session? = null
            override fun snapshot() = VpnAutoSwitchPolicy.Snapshot(true, session = session)
            override fun start(target: Settings.Target): VpnAutoSwitchPolicy.Snapshot {
                commands += "start"
                session = VpnAutoSwitchPolicy.Session(target, Any())
                return snapshot()
            }
            override fun stop(expected: VpnAutoSwitchPolicy.Session): VpnAutoSwitchCoordinator.StopResult {
                assertTrue(expected.same(session))
                commands += "stop"
                session = null
                return VpnAutoSwitchCoordinator.StopResult.STOPPED
            }
        }
        val config = Settings.Options.read(prefs)
        val controller = VpnAutoSwitchCoordinator(config, backend)
        val task = Any()
        fun sync(at: Long) = controller.reconcile(at, monitor.decision(controller.policy.options.networkRules))
        assertTrue(controller.policy.resumed("video.app", 0, 10, task))
        sync(10)
        val callback = callbacks.single()
        callback.onAvailable(home)
        sync(20)
        callback.onCapabilitiesChanged(home, wifi("HomeRouter"))
        sync(30)
        assertEquals(VpnAutoSwitchPolicy.Status.EXCLUDED, controller.status)
        assertTrue(commands.isEmpty())
        callback.onAvailable(mobile)
        sync(40)
        assertTrue(commands.isEmpty())
        callback.onCapabilitiesChanged(mobile, caps(NetworkCapabilities.TRANSPORT_CELLULAR))
        sync(50)
        assertEquals(listOf("start"), commands)
        callback.onAvailable(home)
        sync(60)
        callback.onCapabilitiesChanged(home, wifi("HomeRouter", "aa:bb:cc:dd:ee:11"))
        sync(70)
        assertEquals(listOf("start", "stop"), commands)
        prefs.put(Settings.STORAGE + "network_mode", "include")
        controller.configure(Settings.Options.read(prefs), 80)
        sync(80)
        assertEquals(listOf("start", "stop", "start"), commands)
        assertSame(callback, callbacks.single())
        assertTrue(controller.policy.removed(10, 0, 90, task))
        assertEquals(3_000L, sync(90))
        sync(3_090)
        assertEquals(listOf("start", "stop", "start", "stop"), commands)
        assertFalse(controller.active)
    }

    @Test fun transportRulesNeedNoWifiNameAndReleaseTheIdentitySubscription() {
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(false)
        monitor.decision(rules)
        val first = callbacks.single()
        val all = rules.copy(allWifi = true)
        assertEquals(WAIT, monitor.decision(all))
        val second = callbacks.single()
        assertNotSame(first, second)
        second.onAvailable(home)
        second.onCapabilitiesChanged(home, caps(NetworkCapabilities.TRANSPORT_WIFI))
        first.onLost(home)
        assertEquals(EXCLUDE, monitor.decision(all))
        val cellular = NetworkRules(mobile = true, onlySelected = true)
        assertEquals(EXCLUDE, monitor.decision(cellular))
        second.onAvailable(mobile)
        second.onCapabilitiesChanged(mobile, caps(NetworkCapabilities.TRANSPORT_CELLULAR))
        assertEquals(ALLOW, monitor.decision(cellular))
        assertSame(second, callbacks.single())
        assertFalse(monitor.retryRedactedWifi())
        assertEquals(ALLOW, monitor.decision(NetworkRules()))
        assertTrue(callbacks.isEmpty())
    }
}
