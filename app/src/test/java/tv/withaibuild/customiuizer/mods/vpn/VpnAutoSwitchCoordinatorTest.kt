package tv.withaibuild.customiuizer.mods.vpn

import org.junit.Assert.*
import org.junit.Test
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings as Settings
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchCoordinator.StopResult
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.Connection
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.NetworkDecision.*
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.Status
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.Session
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.Snapshot

class VpnAutoSwitchCoordinatorTest {
    private val target = Settings.Target("app", "vpn.client")
    private val options = Settings.Options(true, target, setOf("app.a", "app.b"), true)
    internal class Backend : VpnAutoSwitchCoordinator.Backend {
        var state = Snapshot(true)
        var fail = false
        var synchronous = false
        var startState: Snapshot? = null
        var afterStart: (() -> Unit)? = null
        var beforeStop: (() -> Unit)? = null
        var rejectStop = false
        var stopAttempts = 0
        val starts = mutableListOf<Settings.Target>()
        val stops = mutableListOf<Session>()
        override fun snapshot() = state
        override fun start(target: Settings.Target): Snapshot? {
            starts.add(target)
            if (synchronous) state = Snapshot(true, session = Session(target, Any()))
            startState?.let { state = it }
            return if (fail) null else state.also { afterStart?.invoke() }
        }
        override fun stop(expected: Session): StopResult {
            stopAttempts++
            beforeStop?.invoke()
            if (!state.known) return StopResult.UNAVAILABLE
            if (state.protected || !expected.same(state.session)) return StopResult.NO_LONGER_OWNED
            if (rejectStop) return StopResult.UNAVAILABLE
            stops.add(expected)
            state = Snapshot(true)
            return StopResult.STOPPED
        }
    }

    private fun start(coordinator: VpnAutoSwitchCoordinator) {
        coordinator.policy.resumed("app.a", 0, 1, Any())
        coordinator.reconcile(100)
    }

    @Test fun openingOnExcludedWifiAndLeavingWithLiveTasksNeedsNoSecondResume() {
        val backend = Backend().apply { synchronous = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        c.policy.resumed("app.a", 0, 1, Any())
        assertNull(c.reconcile(100, WAIT))
        assertEquals(Status.WAITING_NETWORK, c.status)
        assertNull(c.reconcile(200, EXCLUDE))
        c.policy.resumed("app.b", 0, 2, Any())
        c.reconcile(250, EXCLUDE)
        assertEquals(Status.EXCLUDED, c.status)
        assertTrue(backend.starts.isEmpty())
        c.reconcile(300, ALLOW)
        val first = backend.state.session!!
        c.reconcile(400, WAIT)
        assertTrue(backend.stops.isEmpty())
        c.reconcile(500, EXCLUDE)
        c.reconcile(600, EXCLUDE)
        assertSame(first, backend.stops.single())
        assertEquals(Status.EXCLUDED, c.status)
        c.policy.removed(1, 0, 700)
        c.reconcile(800, ALLOW)
        assertEquals(listOf(target, target), backend.starts)
        c.policy.removed(2, 0, 900)
        assertEquals(3000L, c.reconcile(900, ALLOW))
        c.reconcile(3900, ALLOW)
        assertEquals(2, backend.stops.size)
        assertFalse(c.active)
    }

    @Test fun temporaryWatchIsReleasedOnAllClientExitPathsAndSkippedWithRulesOrSystemVpn() {
        for (end in listOf("reject", "timeout", "user", "disable", "rules", "filtered", "system", "unavailable")) {
            val config = when (end) {
                "filtered" -> options.copy(networkRules = Settings.NetworkRules(mobile = true))
                "system" -> options.copy(target = Settings.Target("system", "work"))
                else -> options
            }
            val backend = Backend().apply { fail = end == "reject" }
            var registrations = 0
            var releases = 0
            val c = VpnAutoSwitchCoordinator(config, backend) {
                registrations++
                if (end == "unavailable") null else AutoCloseable { releases++ }
            }
            start(c)
            when (end) {
                "user" -> c.abandon()
                "timeout" -> c.reconcile(100 + Settings.START_TIMEOUT)
                "disable" -> c.configure(options.copy(enabled = false), 200)
                "rules" -> c.configure(options.copy(networkRules = Settings.NetworkRules(allWifi = true)), 200)
                "unavailable" -> {
                    assertTrue(backend.starts.isEmpty())
                    backend.state = Snapshot(true, session = Session(target, Any()))
                    c.reconcile(200)
                    assertNull(c.policy.owned)
                }
            }
            assertEquals(end, if (end == "filtered" || end == "system") 0 else 1, registrations)
            assertEquals(end, if (end == "unavailable") 0 else registrations, releases)
            c.abandon()
            assertTrue(releases <= 1)
        }
    }

    @Test fun handoffAtTheStartDeadlineReplacesTheTemporaryWatchWithoutOverlap() {
        val backend = Backend()
        var watching = false
        val c = VpnAutoSwitchCoordinator(options, backend) {
            assertFalse(watching)
            watching = true
            AutoCloseable { watching = false }
        }
        start(c)
        c.policy.observeRoute(WAIT)
        assertEquals(Settings.START_TIMEOUT, c.reconcile(100 + Settings.START_TIMEOUT))
        assertEquals(2, backend.starts.size)
        assertTrue(watching)
        c.abandon()
        assertFalse(watching)
    }

    @Test fun leavingAnExclusionAfterAllTasksWereRemovedDoesNothing() {
        val backend = Backend()
        val c = VpnAutoSwitchCoordinator(options, backend)
        c.policy.resumed("app.a", 0, 1, Any())
        c.reconcile(100, EXCLUDE)
        c.policy.removed(1, 0, 200)
        assertNull(c.reconcile(200, EXCLUDE))
        assertFalse(c.active)
        c.reconcile(300, ALLOW)
        assertTrue(backend.starts.isEmpty())
    }

    @Test fun exclusionOnlyClosesAnAsyncSessionClaimedBeforeTheHandoffAndWithinTheDeadline() {
        for (arrival in listOf(500L, 20_100L, 20_101L, null)) {
            val backend = Backend()
            val c = VpnAutoSwitchCoordinator(options, backend)
            start(c)
            assertEquals(19_900L, c.reconcile(200, ALLOW))
            if (arrival != null) {
                backend.state = Snapshot(true, session = Session(target, Any()))
                c.reconcile(arrival, ALLOW)
            }
            assertNull(c.reconcile((arrival ?: 20_100) + 1, EXCLUDE))
            assertEquals(if (arrival != null && arrival <= 20_100) 1 else 0, backend.stops.size)
            c.reconcile(21_000, ALLOW)
            assertEquals(if (arrival == 20_101L) 1 else 2, backend.starts.size)
        }
    }

    @Test fun openingClientDuringAsyncStartProtectsManualConnectionWithOrWithoutTriggerTasks() {
        for (keepTask in listOf(true, false)) {
            val backend = Backend()
            var watching = false
            val c = VpnAutoSwitchCoordinator(options, backend) {
                watching = true
                AutoCloseable { watching = false }
            }
            start(c)
            if (!keepTask) {
                c.policy.removed(1, 0, 1_100)
                c.reconcile(1_100)
            }
            assertTrue(watching)
            assertTrue(c.policy.clientResumed(target.id))
            assertFalse(c.policy.clientResumed(target.id))
            val manual = Session(target, Any())
            backend.state = Snapshot(true, session = manual)
            c.reconcile(9_000)
            assertEquals(keepTask, c.policy.hasTasks)
            assertNull(c.policy.owned)
            assertFalse(watching)
            if (keepTask) c.policy.removed(1, 0, 10_000)
            c.reconcile(13_000)
            assertSame(manual, backend.state.session)
            assertEquals(0, backend.stopAttempts)
            assertFalse(c.active)
        }
    }

    @Test fun openingClientDoesNotRetryAtTimeoutOrBlockTheNextTriggerAfterExit() {
        val backend = Backend()
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        assertTrue(c.policy.clientResumed(target.id))
        c.reconcile(200)
        c.reconcile(20_100)
        assertEquals(Status.PAUSED, c.status)
        assertEquals(listOf(target), backend.starts)
        c.policy.removed(1, 0, 21_000)
        c.reconcile(21_000)
        c.policy.resumed("app.a", 0, 3, Any())
        c.reconcile(22_000)
        assertEquals(listOf(target, target), backend.starts)
    }

    @Test fun reopeningAfterManualInterruptionWaitsForTheOriginalDeadlineOnly() {
        val backend = Backend()
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        assertTrue(c.policy.clientResumed(target.id))
        c.reconcile(200)
        c.policy.removed(1, 0, 300)
        c.reconcile(300)
        c.policy.resumed("app.a", 0, 2, Any())
        assertEquals(19_700L, c.reconcile(400))
        assertEquals(listOf(target), backend.starts)
        c.reconcile(20_100)
        assertEquals(listOf(target, target), backend.starts)
    }

    @Test fun openingClientWhileTheStartCallReturnsProtectsTheSessionBeforeTheNextCheck() {
        val backend = Backend().apply { synchronous = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        backend.afterStart = { assertTrue(c.policy.clientResumed(target.id)) }
        start(c)
        assertNull(c.policy.owned)
        c.policy.removed(1, 0, 500)
        c.reconcile(4000)
        assertEquals(0, backend.stopAttempts)
    }

    @Test fun otherAppsPreserveDelayedStartAndOpeningTheClientAfterConfirmationKeepsOwnership() {
        val backend = Backend()
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        assertFalse(c.policy.clientResumed("other.client"))
        assertTrue(c.policy.awaitingClient)
        val automatic = Session(target, Any())
        backend.state = Snapshot(true, session = automatic)
        c.reconcile(800)
        assertSame(automatic, c.policy.owned)
        assertFalse(c.policy.clientResumed(target.id))
        c.policy.removed(1, 0, 1000)
        c.reconcile(4000)
        assertSame(automatic, backend.stops.single())
    }

    @Test fun interruptedStartNeverClaimsSameClientEvenAfterReconfigurationOrLeavingWifi() {
        for (event in listOf("excluded", "simultaneous", "back", "disable", "replace", "reopen", "unknown")) {
            val backend = Backend()
            val c = VpnAutoSwitchCoordinator(options, backend)
            start(c)
            if (event == "unknown") backend.state = Snapshot(false)
            if (event != "simultaneous") assertEquals(19_900L, c.reconcile(200, EXCLUDE))
            when (event) {
                "disable", "reopen" -> c.configure(options.copy(enabled = false), 300)
                "replace" -> c.configure(options.copy(target = Settings.Target("app", "vpn.new")), 300)
            }
            if (event == "reopen") {
                c.configure(options, 400)
                c.policy.resumed("app.a", 0, 2, Any())
            }
            val manual = Session(target, Any())
            backend.state = Snapshot(true, session = manual)
            assertNull(c.reconcile(1500, if (event in listOf("excluded", "simultaneous")) EXCLUDE else ALLOW))
            assertSame(event, manual, backend.state.session)
            assertNull(event, c.policy.owned)
            backend.state = Snapshot(true)
            c.reconcile(21_000, ALLOW)
            assertTrue(event, backend.stops.isEmpty())
            assertEquals(event, listOf(target), backend.starts)
        }
    }

    @Test fun interruptedStartReevaluatesExactlyOnceRegardlessOfNetworkAtOriginalDeadline() {
        for (route in listOf(WAIT, EXCLUDE, ALLOW)) {
            val backend = Backend()
            val c = VpnAutoSwitchCoordinator(options, backend)
            start(c)
            assertEquals(19_900L, c.reconcile(200, EXCLUDE))
            assertEquals(500L, c.reconcile(19_600, route))
            assertEquals(1, backend.starts.size)
            c.reconcile(20_100, route)
            assertEquals(if (route == ALLOW) 2 else 1, backend.starts.size)
            c.reconcile(20_600, ALLOW)
            assertEquals(2, backend.starts.size)
            assertNull(c.reconcile(40_600, ALLOW))
            assertEquals(Status.FAILED, c.status)
            c.reconcile(41_000, EXCLUDE)
            c.reconcile(42_000, ALLOW)
            assertEquals(2, backend.starts.size)
        }
    }

    @Test fun gapWithoutASessionStillProtectsTheSameClientAfterTheRouteRecovers() {
        for (exit in listOf(false, true)) {
            val backend = Backend()
            val c = VpnAutoSwitchCoordinator(options, backend)
            start(c)
            if (exit) c.policy.removed(1, 0, 200)
            assertEquals(19_900L, c.reconcile(200, WAIT))
            val manual = Session(target, Any())
            backend.state = Snapshot(true, session = manual)
            assertNull(c.reconcile(3500, ALLOW))
            assertNull(c.policy.owned)
            c.reconcile(3600, EXCLUDE)
            assertSame(manual, backend.state.session)
            assertTrue(backend.stops.isEmpty())
            assertEquals(!exit, c.active)
        }
    }

    @Test fun manualConnectionFirstSeenDuringNetworkGapIsNotClosedOnArrivalAtHome() {
        val backend = Backend()
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        val manual = Session(target, Any())
        backend.state = Snapshot(true, session = manual)
        c.reconcile(200, WAIT)
        c.reconcile(300, EXCLUDE)
        assertNull(c.policy.owned)
        assertTrue(backend.stops.isEmpty())
        assertSame(manual, backend.state.session)
    }

    @Test fun routeCanRecoverAfterAnUnreadableSnapshotAtTheInterruptedDeadline() {
        val backend = Backend()
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        c.reconcile(200, EXCLUDE)
        backend.state = Snapshot(false)
        assertNull(c.reconcile(20_100, WAIT))
        assertEquals(Status.UNAVAILABLE, c.status)
        backend.state = Snapshot(true)
        assertEquals(Settings.START_TIMEOUT, c.reconcile(20_600, ALLOW))
        assertEquals(2, backend.starts.size)
    }

    @Test fun networkChangesNeverOverrideUserConnectionsDisconnectionsOrProtection() {
        for (event in listOf("manual", "replace", "disconnect", "protected", "race", "keep")) {
            val backend = Backend().apply { synchronous = true }
            val c = VpnAutoSwitchCoordinator(options.copy(autoClose = event != "keep"), backend)
            val manual = Snapshot(true, session = Session(target, Any()))
            if (event == "manual") backend.state = manual
            start(c)
            when (event) {
                "replace" -> backend.state = manual
                "disconnect" -> backend.state = Snapshot(true)
                "protected" -> backend.state = backend.state.copy(protected = true)
                "race" -> backend.beforeStop = { backend.state = Snapshot(true) }
            }
            val starts = backend.starts.size
            c.reconcile(200, EXCLUDE)
            c.reconcile(300, ALLOW)
            assertTrue(event, backend.stops.isEmpty())
            assertEquals(event, starts, backend.starts.size)
            if (event == "keep") assertNotNull(c.policy.owned)
            else assertNull(event, c.policy.owned)
        }
    }

    @Test fun sameTaskCanRetryAfterUnavailableStateRejectedStartOrTimeout() {
        for (failure in listOf("unavailable", "rejected", "timeout")) {
            val backend = Backend().apply {
                if (failure == "unavailable") state = Snapshot(false)
                fail = failure == "rejected"
            }
            val c = VpnAutoSwitchCoordinator(options, backend)
            val task = Any()
            assertTrue(c.policy.resumed("app.a", 0, 1, task))
            c.reconcile(100)
            if (failure == "timeout") assertNull(c.reconcile(100 + Settings.START_TIMEOUT))
            val attempts = backend.starts.size
            backend.state = Snapshot(true)
            backend.fail = false
            // A VPN state broadcast (including a manual disconnect) is not a new trigger.
            assertNull(failure, c.reconcile(21_000))
            assertEquals(failure, attempts, backend.starts.size)
            assertTrue(failure, c.policy.resumed("app.a", 0, 1, task))
            assertEquals(Settings.START_TIMEOUT, c.reconcile(22_000))
            assertEquals(failure, attempts + 1, backend.starts.size)
            assertFalse(c.policy.resumed("app.a", 0, 1, task))
        }
    }

    @Test fun unavailableSignalCannotCancelPendingStartOrCloseDeadline() {
        val backend = Backend()
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        backend.state = Snapshot(false)
        assertEquals(19_900L, c.reconcile(200))
        backend.state = Snapshot(true, session = Session(target, Any()))
        c.reconcile(300)
        c.policy.removed(1, 0, 400)
        assertEquals(3_000L, c.reconcile(400))
        val connected = backend.state
        backend.state = Snapshot(false)
        assertEquals(2_500L, c.reconcile(900))
        assertTrue(c.active)
        backend.state = connected
        assertNull(c.reconcile(3_400))
        assertSame(connected.session, backend.stops.single())
        assertFalse(c.active)
    }

    @Test fun unreadableAtCloseDeadlineRetriesAndOnlyStopsTheOriginalSession() {
        for (recovery in listOf("same", "replacement", "protected", "disconnected")) {
            val backend = Backend().apply { synchronous = true }
            val c = VpnAutoSwitchCoordinator(options, backend)
            start(c)
            val connected = backend.state
            c.policy.removed(1, 0, 200)
            assertEquals(3000L, c.reconcile(200))
            backend.state = Snapshot(false)
            assertEquals(1000L, c.reconcile(3200))
            assertEquals(500L, c.reconcile(3700))
            assertTrue(backend.stops.isEmpty())
            backend.state = when (recovery) {
                "same" -> connected
                "replacement" -> Snapshot(true, session = Session(target, Any()))
                "protected" -> connected.copy(protected = true)
                else -> Snapshot(true)
            }
            val recovered = backend.state
            assertNull(c.reconcile(4200))
            assertFalse(c.active)
            if (recovery == "same") assertSame(connected.session, backend.stops.single())
            else {
                assertTrue(backend.stops.isEmpty())
                assertSame(recovered, backend.state)
            }
        }
    }

    @Test fun rejectedCloseKeepsTheSameSessionAndWaitsBeforeRetrying() {
        val backend = Backend().apply { synchronous = true; rejectStop = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        val session = backend.state.session
        c.policy.removed(1, 0, 200)
        assertEquals(1000L, c.reconcile(3200))
        assertEquals(Status.UNAVAILABLE, c.status)
        assertSame(session, c.policy.owned)
        backend.rejectStop = false
        assertEquals(1L, c.reconcile(4199))
        assertEquals(1, backend.stopAttempts)
        assertNull(c.reconcile(4200))
        assertSame(session, backend.stops.single())
        assertFalse(c.active)
    }

    @Test fun readsAndRejectedStopsShareOneRetryLimitDespiteSuccessfulIntermediateReads() {
        for (missRead in listOf(false, true)) {
            val backend = Backend().apply { synchronous = true; rejectStop = true }
            val c = VpnAutoSwitchCoordinator(options, backend)
            start(c)
            val connected = backend.state
            c.policy.removed(1, 0, 200)
            assertEquals(1000L, c.reconcile(3200))
            if (missRead) backend.state = Snapshot(false)
            assertEquals(2000L, c.reconcile(4200))
            backend.state = connected
            assertEquals(4000L, c.reconcile(6200))
            assertNull(c.reconcile(10200))
            assertEquals(Status.UNAVAILABLE, c.status)
            assertFalse(c.active)
            assertNull(c.reconcile(11000))
            assertEquals(if (missRead) 3 else 4, backend.stopAttempts)
            assertSame(connected, backend.state)
        }
    }

    @Test fun failedStopNeverRetriesOnManualTakeoverProtectionOrDisconnection() {
        for (change in listOf("manual", "protected", "gone")) {
            val backend = Backend().apply { synchronous = true }
            val c = VpnAutoSwitchCoordinator(options, backend)
            start(c)
            val connected = backend.state
            c.policy.removed(1, 0, 200)
            backend.beforeStop = { backend.state = Snapshot(false) }
            assertEquals(1000L, c.reconcile(3200))
            backend.beforeStop = null
            backend.state = when (change) {
                "manual" -> Snapshot(true, session = Session(target, Any()))
                "protected" -> connected.copy(protected = true)
                else -> Snapshot(true)
            }
            val latest = backend.state
            assertNull(c.reconcile(4200))
            assertFalse(c.active)
            assertSame(latest, backend.state)
            assertEquals(1, backend.stopAttempts)
            assertTrue(backend.stops.isEmpty())
        }
    }

    @Test fun leavingExcludedRouteOrResumingCancelsRejectedClose() {
        val backend = Backend().apply { synchronous = true; rejectStop = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        val session = backend.state.session
        assertEquals(1000L, c.reconcile(200, EXCLUDE))
        assertNull(c.reconcile(300, ALLOW))
        c.policy.removed(1, 0, 400)
        assertEquals(1000L, c.reconcile(3400))
        c.policy.resumed("app.a", 0, 2, Any())
        backend.rejectStop = false
        assertNull(c.reconcile(4400))
        assertSame(session, c.policy.owned)
        assertEquals(2, backend.stopAttempts)
        assertTrue(backend.stops.isEmpty())
        assertNull(c.reconcile(4500, EXCLUDE))
        assertSame(session, backend.stops.single())
    }

    @Test fun exclusionRetriesAnUnreadableSessionOnlyWhileTheRouteIsExcluded() {
        val backend = Backend().apply { synchronous = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        val connected = backend.state
        backend.state = Snapshot(false)
        assertEquals(1000L, c.reconcile(200, EXCLUDE))
        assertNull(c.reconcile(300, WAIT))
        assertNull(c.reconcile(400, ALLOW))
        assertEquals(1000L, c.reconcile(500, EXCLUDE))
        backend.state = connected
        assertNull(c.reconcile(1500, EXCLUDE))
        assertSame(connected.session, backend.stops.single())
        assertEquals(Status.EXCLUDED, c.status)
        assertEquals(listOf(target), backend.starts)
    }

    @Test fun exclusionRetainsItsDeadlineAndRetryLimitAcrossTaskAndDelayChanges() {
        val backend = Backend().apply { synchronous = true; rejectStop = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        assertEquals(1000L, c.reconcile(200, EXCLUDE))
        for (i in 1..5) {
            val now = 200L + 100 * i
            c.policy.removed(i, 0, now)
            c.reconcile(now, EXCLUDE)
            c.policy.resumed("app.a", 0, i + 1, Any())
            assertEquals(1200L - now, c.reconcile(now, EXCLUDE))
            c.configure(options.copy(closeDelaySeconds = 3 + i), now)
            assertEquals(1200L - now, c.reconcile(now, EXCLUDE))
        }
        assertEquals(1, backend.stopAttempts)
        assertEquals(2000L, c.reconcile(1200, EXCLUDE))
        assertEquals(4000L, c.reconcile(3200, EXCLUDE))
        assertNull(c.reconcile(7200, EXCLUDE))
        assertNull(c.reconcile(8200, EXCLUDE))
        assertEquals(4, backend.stopAttempts)
        assertNull(c.policy.owned)
    }

    @Test fun persistentReadFailureReleasesIdleTrackingAfterThreeRetriesWithoutStopping() {
        val backend = Backend().apply { synchronous = true }
        val c = VpnAutoSwitchCoordinator(options.copy(closeDelaySeconds = 0), backend)
        start(c)
        c.policy.removed(1, 0, 200)
        backend.state = Snapshot(false)
        assertEquals(1000L, c.reconcile(200))
        assertEquals(2000L, c.reconcile(1200))
        assertEquals(4000L, c.reconcile(3200))
        assertNull(c.reconcile(7200))
        assertEquals(Status.UNAVAILABLE, c.status)
        assertFalse(c.active)
        assertTrue(backend.stops.isEmpty())
    }

    @Test fun resumingOrChangingCloseOptionsCancelsTheOldRetry() {
        val backend = Backend().apply { synchronous = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        val connected = backend.state
        c.policy.removed(1, 0, 200)
        backend.state = Snapshot(false)
        assertEquals(1000L, c.reconcile(3200))
        c.policy.resumed("app.a", 0, 2, Any())
        assertNull(c.reconcile(3500))
        c.policy.removed(2, 0, 4000)
        assertEquals(3000L, c.reconcile(4000))
        assertEquals(1000L, c.reconcile(7000))
        c.configure(options.copy(closeDelaySeconds = 10), 7100)
        assertEquals(6900L, c.reconcile(7100))
        assertEquals(1000L, c.reconcile(14_000))
        c.configure(options.copy(autoClose = false), 14_500)
        assertNull(c.reconcile(14_500))
        backend.state = connected
        assertNull(c.reconcile(15_000))
        assertTrue(backend.stops.isEmpty())
    }

    @Test fun lastTaskReleasesTrackingWithoutWaitingForAPreexistingVpn() {
        val existing = Session(target, Any())
        val backend = Backend().apply { state = Snapshot(true, session = existing) }
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        assertTrue(c.active)
        assertTrue(c.policy.removed(1, 0, 200))
        assertNull(c.reconcile(200))
        assertFalse(c.active)
        assertEquals(VpnAutoSwitchPolicy.Status.READY, c.status)
        assertSame(existing, backend.state.session)
        assertTrue(backend.starts.isEmpty() && backend.stops.isEmpty())
    }

    @Test fun manualDisconnectAfterRetryCannotBeOverriddenByAnotherResume() {
        val backend = Backend().apply { fail = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        val task = Any()
        c.policy.resumed("app.a", 0, 1, task)
        c.reconcile(100)
        backend.fail = false
        backend.synchronous = true
        assertTrue(c.policy.resumed("app.a", 0, 1, task))
        c.reconcile(500)
        backend.state = Snapshot(true)
        c.reconcile(600)
        assertFalse(c.policy.resumed("app.a", 0, 1, task))
        c.policy.resumed("app.b", 0, 2, Any())
        assertNull(c.reconcile(700))
        assertEquals(VpnAutoSwitchPolicy.Status.PAUSED, c.status)
        assertEquals(2, backend.starts.size)
    }

    @Test fun unreadableFirstSnapshotCannotTakeOverAManualSessionThatLaterAppears() {
        val backend = Backend().apply { state = Snapshot(false) }
        val c = VpnAutoSwitchCoordinator(options, backend)
        val task = Any()
        assertTrue(c.policy.resumed("app.a", 0, 1, task))
        assertNull(c.reconcile(100))
        backend.state = Snapshot(true, session = Session(target, Any()))
        assertNull(c.reconcile(200))
        backend.state = Snapshot(true)
        assertNull(c.reconcile(300))
        assertEquals(VpnAutoSwitchPolicy.Status.PAUSED, c.status)
        assertFalse(c.policy.resumed("app.a", 0, 1, task))
        assertTrue(backend.starts.isEmpty() && backend.stops.isEmpty())
    }

    @Test fun disablingDuringStartPreservesAnUnconfirmedSameClientAndReleasesAllWork() {
        val backend = Backend(); val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        c.configure(options.copy(enabled = false), 200)
        assertTrue(c.active)
        assertEquals(19_900L, c.reconcile(200))
        val manual = Session(target, Any())
        backend.state = Snapshot(true, session = manual)
        assertNull(c.reconcile(500))
        assertTrue(backend.stops.isEmpty())
        assertSame(manual, backend.state.session)
        assertFalse(c.active)
        assertEquals(1, backend.starts.size)
    }

    @Test fun disablingOrReplacingAnAlreadyConfirmedClientStopsOnlyThatSession() {
        val replacement = options.copy(target = Settings.Target("app", "vpn.new"))
        for (updated in listOf(options.copy(enabled = false), replacement)) {
            val backend = Backend()
            val c = VpnAutoSwitchCoordinator(options, backend)
            start(c)
            val owned = Session(target, Any())
            backend.state = Snapshot(true, session = owned)
            c.reconcile(200)
            c.configure(updated, 300)
            c.reconcile(300)
            assertSame(owned, backend.stops.single())
            assertEquals(if (updated.enabled) listOf(target, replacement.target) else listOf(target), backend.starts)
            assertEquals(updated.enabled, c.active)
        }
    }

    @Test fun retiringClientRetriesEvenAfterDisableAndStartsOnlyTheLatestReplacement() {
        for (disable in listOf(false, true)) {
            val backend = Backend().apply { synchronous = true; rejectStop = true }
            val c = VpnAutoSwitchCoordinator(options, backend)
            start(c)
            val original = backend.state.session
            val latest = Settings.Target("app", "vpn.latest")
            c.configure(options.copy(enabled = !disable, target = Settings.Target("app", "vpn.next")), 200)
            assertEquals(1000L, c.reconcile(200))
            assertEquals(Status.UNAVAILABLE, c.status)
            assertTrue(c.active)
            c.configure(options.copy(enabled = !disable, target = latest), 300)
            assertEquals(900L, c.reconcile(300))
            assertEquals(1, backend.stopAttempts)
            assertEquals(listOf(target), backend.starts)
            backend.rejectStop = false
            assertNull(c.reconcile(1200))
            assertSame(original, backend.stops.single())
            assertEquals(if (disable) listOf(target) else listOf(target, latest), backend.starts)
            assertEquals(!disable, c.active)
        }
    }

    @Test fun cleanupNeverStopsAManualOrProtectedVpnOrRestartsAfterOwnershipIsLost() {
        for (change in listOf("manual", "protected", "gone", "cancel", "user")) {
            val backend = Backend().apply { synchronous = true; rejectStop = true }
            val c = VpnAutoSwitchCoordinator(options, backend)
            start(c)
            val updated = options.copy(target = Settings.Target("app", "vpn.next"))
            c.configure(updated, 200)
            assertEquals(1000L, c.reconcile(200))
            when (change) {
                "manual" -> backend.state = Snapshot(true, session = Session(target, Any()))
                "protected" -> backend.state = backend.state.copy(protected = true)
                "gone" -> backend.state = Snapshot(true)
                "cancel" -> c.configure(updated.copy(autoClose = false), 400)
                "user" -> c.abandon()
            }
            backend.rejectStop = false
            assertNull(c.reconcile(1200))
            assertEquals(listOf(target), backend.starts)
            assertTrue(backend.stops.isEmpty())
            assertNull(c.policy.owned)
        }
    }

    @Test fun cleanupSharesTheOriginalRetryBudgetAcrossUnreadableStateAndReconfiguration() {
        val backend = Backend().apply { synchronous = true; rejectStop = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        val original = backend.state
        c.policy.removed(1, 0, 200)
        assertEquals(1000L, c.reconcile(3200))
        c.configure(options.copy(enabled = false), 3300)
        assertEquals(900L, c.reconcile(3300))
        backend.state = Snapshot(false)
        assertEquals(2000L, c.reconcile(4200))
        backend.state = original
        assertEquals(4000L, c.reconcile(6200))
        assertNull(c.reconcile(10200))
        assertEquals(3, backend.stopAttempts)
        assertEquals(Status.UNAVAILABLE, c.status)
        assertFalse(c.active)
        assertSame(original, backend.state)
    }

    @Test fun missingLateConnectionHasOneBoundedDeadlineEvenIfBackendIsUnavailable() {
        val backend = Backend(); val c = VpnAutoSwitchCoordinator(options, backend)
        start(c); c.configure(options.copy(enabled = false), 200)
        backend.state = Snapshot(false)
        assertEquals(19_900L, c.reconcile(200))
        assertNull(c.reconcile(20_100))
        assertFalse(c.active)
        backend.state = Snapshot(true, session = Session(target, Any()))
        assertNull(c.reconcile(21_000))
        assertTrue(backend.stops.isEmpty())
    }

    @Test fun replacingTargetWaitsForOldStartBeforeStartingNewVpn() {
        val backend = Backend(); val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        val replacement = options.copy(target = Settings.Target("app", "vpn.new"))
        c.configure(replacement, 200)
        assertTrue(c.policy.hasTasks)
        assertEquals(19_800L, c.reconcile(300))
        assertEquals(listOf(target), backend.starts)
        assertEquals(Settings.START_TIMEOUT, c.reconcile(20_100))
        assertEquals(listOf(target, replacement.target), backend.starts)
        assertTrue(backend.stops.isEmpty())
    }

    @Test fun staleFailureCannotEndTheWaitForAClientWhenSwitchingToASystemProfile() {
        val backend = Backend()
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        val profile = Settings.Target("system", "work")
        c.configure(options.copy(target = profile), 200)
        backend.state = Snapshot(true, connection = Connection.FAILED)
        assertEquals(19_800L, c.reconcile(300))
        val manual = Session(target, Any())
        backend.state = Snapshot(true, session = manual)
        assertNull(c.reconcile(400))
        assertSame(manual, backend.state.session)
        assertEquals(listOf(target), backend.starts)
        assertTrue(backend.stops.isEmpty())
    }

    @Test fun repeatedConfigurationChangesKeepTheOriginalStartDeadline() {
        val backend = Backend(); val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        for (n in 1..5) c.configure(options.copy(target = Settings.Target("app", "vpn.$n")), n * 1_000L)
        c.configure(options.copy(enabled = false), 6_000)
        assertEquals(14_100L, c.reconcile(6_000))
        assertNull(c.reconcile(20_100))
        assertFalse(c.active)
        assertEquals(1, backend.starts.size)
    }

    @Test fun unrelatedManualVpnIsNeverStoppedByRetiringCleanup() {
        val backend = Backend(); val c = VpnAutoSwitchCoordinator(options, backend)
        start(c); c.configure(options.copy(enabled = false), 200)
        backend.state = Snapshot(true, session = Session(Settings.Target("app", "manual.vpn"), Any()))
        c.reconcile(500)
        assertTrue(backend.stops.isEmpty())
        assertFalse(c.active)
        backend.state = Snapshot(true, session = Session(target, Any()))
        c.reconcile(600)
        assertTrue(backend.stops.isEmpty())
        c.reconcile(20_100)
        assertFalse(c.active)
    }

    @Test fun protectedConnectionDuringRetirementCancelsCleanupEvenIfProtectionChanges() {
        val backend = Backend()
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        c.configure(options.copy(enabled = false), 200)
        backend.state = Snapshot(true, protected = true)
        assertNull(c.reconcile(300))
        backend.state = Snapshot(true, session = Session(target, Any()))
        assertNull(c.reconcile(400))
        assertTrue(backend.stops.isEmpty())
        assertFalse(c.active)
    }

    @Test fun manualDisconnectRemainsPausedWhenChangingTargetWithTheSameTriggers() {
        val backend = Backend().apply { synchronous = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        backend.state = Snapshot(true)
        c.reconcile(200)
        val other = Settings.Target("system", "other")
        c.configure(options.copy(target = other), 300)
        assertNull(c.reconcile(300))
        assertEquals(listOf(target), backend.starts)
        assertEquals(VpnAutoSwitchPolicy.Status.PAUSED, c.status)
        c.policy.removed(1, 0, 400)
        c.reconcile(400)
        c.policy.resumed("app.a", 0, 2, Any())
        c.reconcile(500)
        assertEquals(listOf(target, other), backend.starts)
    }

    @Test fun changingTargetBeforeDisconnectNotificationCannotRestartVpn() {
        val other = Settings.Target("app", "vpn.new")
        for (autoClose in listOf(true, false)) {
            val backend = Backend().apply { synchronous = true }
            val c = VpnAutoSwitchCoordinator(options, backend)
            start(c)
            backend.state = Snapshot(true)
            c.configure(options.copy(target = other, autoClose = autoClose), 200)
            assertNull(c.reconcile(200))
            assertEquals(VpnAutoSwitchPolicy.Status.PAUSED, c.status)
            assertEquals(listOf(target), backend.starts)
            assertTrue(backend.stops.isEmpty())
            c.policy.removed(1, 0, 300)
            c.reconcile(300)
            c.policy.resumed("app.a", 0, 2, Any())
            c.reconcile(400)
            assertEquals(listOf(target, other), backend.starts)
        }
    }

    @Test fun manualDisconnectDuringConfirmedStopPreventsReplacementStart() {
        val backend = Backend().apply { synchronous = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        backend.beforeStop = { backend.state = Snapshot(true) }
        c.configure(options.copy(target = Settings.Target("app", "vpn.new")), 200)
        assertNull(c.reconcile(300))
        assertEquals(Status.PAUSED, c.status)
        assertEquals(listOf(target), backend.starts)
        assertTrue(backend.stops.isEmpty())
    }

    @Test fun unconfirmedClientAndItsSubsequentManualDisconnectPreventReplacementStart() {
        val backend = Backend()
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        c.configure(options.copy(target = Settings.Target("app", "vpn.new")), 200)
        backend.state = Snapshot(true, session = Session(target, Any()))
        assertNull(c.reconcile(300))
        assertEquals(Status.EXISTING, c.status)
        assertNull(c.policy.owned)
        backend.state = Snapshot(true)
        assertNull(c.reconcile(400))
        assertEquals(VpnAutoSwitchPolicy.Status.PAUSED, c.status)
        assertEquals(listOf(target), backend.starts)
        assertTrue(backend.stops.isEmpty())
    }

    @Test fun failedIkev2RunnerIsReleasedOnceAndOnlyRetriedOnForeground() {
        val system = Settings.Target("system", "work")
        for (immediateFailure in listOf(false, true)) {
            val runner = Session(system, Any())
            val backend = Backend().apply {
                startState = Snapshot(true, session = runner, connection = if (immediateFailure) Connection.FAILED else Connection.CONNECTING)
            }
            val c = VpnAutoSwitchCoordinator(options.copy(target = system), backend)
            val task = Any()
            c.policy.resumed("app.a", 0, 1, task)
            assertNull(c.reconcile(100))
            if (!immediateFailure) {
                assertEquals(VpnAutoSwitchPolicy.Status.CONNECTING, c.status)
                backend.state = backend.state.copy(connection = Connection.FAILED)
                assertNull(c.reconcile(200))
            }
            assertEquals(listOf(runner), backend.stops)
            assertNull(c.reconcile(300))
            assertEquals(VpnAutoSwitchPolicy.Status.FAILED, c.status)
            assertEquals(1, backend.starts.size)
            backend.startState = null
            backend.synchronous = true
            assertTrue(c.policy.resumed("app.a", 0, 1, task))
            assertNull(c.reconcile(400))
            assertEquals(2, backend.starts.size)
            assertEquals(VpnAutoSwitchPolicy.Status.OWNED, c.status)
        }
    }

    @Test fun failureWithoutARunnerDoesNotWaitForTheAppClientTimeout() {
        val backend = Backend().apply { startState = Snapshot(true, connection = Connection.FAILED) }
        val c = VpnAutoSwitchCoordinator(options.copy(target = Settings.Target("system", "work")), backend)
        start(c)
        assertEquals(VpnAutoSwitchPolicy.Status.FAILED, c.status)
        assertEquals(0L, c.policy.deadline)
        assertTrue(backend.stops.isEmpty())
    }

    @Test fun failedForeignOrProtectedRunnerIsNeverCleanedUp() {
        val system = Settings.Target("system", "work")
        val backend = Backend().apply { state = Snapshot(true, session = Session(system, Any()), connection = Connection.FAILED) }
        val c = VpnAutoSwitchCoordinator(options.copy(target = system), backend)
        start(c)
        assertTrue(backend.starts.isEmpty() && backend.stops.isEmpty())
        assertNull(c.policy.owned)
        backend.state = Snapshot(true)
        backend.synchronous = true
        val owned = VpnAutoSwitchCoordinator(options.copy(target = system), backend)
        start(owned)
        backend.state = backend.state.copy(protected = true, connection = Connection.FAILED)
        owned.reconcile(200)
        assertTrue(backend.stops.isEmpty())
        assertNull(owned.policy.owned)
    }

    @Test fun sameProfileReconnectedByUserDuringFailureCleanupIsPreserved() {
        val system = Settings.Target("system", "work")
        val backend = Backend().apply { synchronous = true }
        val c = VpnAutoSwitchCoordinator(options.copy(target = system), backend)
        start(c)
        val manual = Session(system, Any())
        backend.state = backend.state.copy(connection = Connection.FAILED)
        backend.beforeStop = { backend.state = Snapshot(true, session = manual) }
        assertNull(c.reconcile(200))
        assertTrue(backend.stops.isEmpty())
        assertTrue(manual.same(backend.state.session))
        assertNull(c.policy.owned)
        assertEquals(VpnAutoSwitchPolicy.Status.EXISTING, c.status)
    }

    @Test fun systemProfileReconnectedBeforeTheNextReadIsNotOurs() {
        val system = Settings.Target("system", "work")
        val manual = Session(system, Any())
        val backend = Backend().apply {
            synchronous = true
            afterStart = { state = Snapshot(true, session = manual) }
        }
        val c = VpnAutoSwitchCoordinator(options.copy(target = system), backend)
        start(c)
        c.reconcile(200)
        assertEquals(VpnAutoSwitchPolicy.Status.EXISTING, c.status)
        assertNull(c.policy.owned)
        c.configure(options.copy(enabled = false), 300)
        assertSame(manual, backend.state.session)
        assertTrue(backend.stops.isEmpty())
    }

    @Test fun autoCloseOffKeepsBothEstablishedAndPendingConnectionsOnDisable() {
        for (synchronous in listOf(false, true)) {
            val backend = Backend().apply { this.synchronous = synchronous }
            val cfg = options.copy(autoClose = false)
            val c = VpnAutoSwitchCoordinator(cfg, backend)
            start(c); c.configure(cfg.copy(enabled = false), 200)
            if (!synchronous) {
                assertTrue(c.active)
                backend.state = Snapshot(true, session = Session(target, Any()))
            }
            c.reconcile(500)
            assertFalse(c.active)
            assertTrue(backend.stops.isEmpty())
        }
    }

    @Test fun nativeReplacementImmediatelyBeforeStopIsPreserved() {
        val backend = Backend().apply { synchronous = true }
        val c = VpnAutoSwitchCoordinator(options.copy(closeDelaySeconds = 0), backend)
        start(c)
        val manual = Session(target, Any())
        backend.beforeStop = { backend.state = Snapshot(true, session = manual) }
        c.policy.removed(1, 0, 200)
        c.reconcile(200)
        assertTrue(backend.stops.isEmpty())
        assertTrue(manual.same(backend.state.session))
        assertNull(c.policy.owned)
    }

    @Test fun manualPreexistingConnectionAndManualDisconnectArePreserved() {
        val backend = Backend().apply { state = Snapshot(true, session = Session(target, Any())) }
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        assertTrue(backend.starts.isEmpty())
        c.policy.removed(1, 0, 200)
        c.reconcile(10_000)
        assertTrue(backend.stops.isEmpty())
        val ownBackend = Backend().apply { synchronous = true }
        val own = VpnAutoSwitchCoordinator(options, ownBackend)
        start(own)
        ownBackend.state = Snapshot(true)
        own.reconcile(200)
        own.policy.resumed("app.b", 0, 2, Any())
        own.reconcile(300)
        assertEquals(1, ownBackend.starts.size)
    }

    @Test fun userSwitchAbandonsBothCurrentAndRetiringOwnership() {
        val backend = Backend(); val c = VpnAutoSwitchCoordinator(options, backend)
        start(c); c.configure(options.copy(enabled = false), 200)
        c.abandon()
        backend.state = Snapshot(true, session = Session(target, Any()))
        assertNull(c.reconcile(500))
        assertTrue(backend.stops.isEmpty())
        assertFalse(c.active)
    }

    @Test fun quickOffOnNeitherDuplicatesTheStartNorReclaimsTheUnconfirmedClient() {
        val backend = Backend(); val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        c.configure(options.copy(enabled = false), 200)
        c.configure(options, 300)
        c.policy.resumed("app.a", 0, 2, Any())
        c.reconcile(400)
        assertEquals(1, backend.starts.size)
        backend.state = Snapshot(true, session = Session(target, Any()))
        c.reconcile(500)
        assertNull(c.policy.owned)
        c.policy.removed(2, 0, 600)
        assertNull(c.reconcile(3600))
        assertTrue(backend.stops.isEmpty())
        assertFalse(c.active)
    }

    @Test fun establishedManualReplacementRemainsUntouchedWhenMasterIsDisabled() {
        val backend = Backend().apply { synchronous = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        val manual = Session(target, Any())
        backend.state = Snapshot(true, session = manual)
        c.configure(options.copy(enabled = false), 200)
        c.reconcile(200)
        assertTrue(backend.stops.isEmpty())
        assertTrue(manual.same(backend.state.session))
        assertFalse(c.active)
    }

    @Test fun disablingAutoCloseAndMasterTogetherPreservesTheOwnedConnection() {
        val backend = Backend().apply { synchronous = true }
        val c = VpnAutoSwitchCoordinator(options, backend)
        start(c)
        c.configure(options.copy(enabled = false, autoClose = false), 200)
        c.reconcile(200)
        assertTrue(backend.stops.isEmpty())
        assertNotNull(backend.state.session)
        assertFalse(c.active)
    }

    @Test fun disablingAutoCloseWhileCleanupIsPendingPreservesTheLateConnection() {
        for (reenableClose in listOf(false, true)) {
            val backend = Backend()
            val c = VpnAutoSwitchCoordinator(options, backend)
            start(c)
            c.configure(options.copy(enabled = false), 200)
            c.configure(options.copy(enabled = false, autoClose = false), 300)
            assertNull(c.reconcile(300))
            assertFalse(c.active)
            if (reenableClose) c.configure(options.copy(enabled = false), 400)
            backend.state = Snapshot(true, session = Session(target, Any()))
            c.reconcile(500)
            assertTrue(backend.stops.isEmpty())
            assertNotNull(backend.state.session)
            assertFalse(c.active)
        }
    }
}
