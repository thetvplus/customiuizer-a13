package tv.withaibuild.customiuizer.mods.catalog

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import tv.withaibuild.customiuizer.mods.diagnostics.DiagnosticRecorder
import tv.withaibuild.customiuizer.mods.diagnostics.EnabledState
import tv.withaibuild.customiuizer.mods.diagnostics.InstallOutcome
import tv.withaibuild.customiuizer.mods.diagnostics.ReasonCode
import tv.withaibuild.customiuizer.mods.utils.FeatureInstallResult
import tv.withaibuild.customiuizer.mods.utils.HookInstallResult
import tv.withaibuild.customiuizer.mods.utils.HookTargetContract
import tv.withaibuild.customiuizer.mods.utils.InstallPhase
import tv.withaibuild.customiuizer.mods.utils.ProcessScope
import tv.withaibuild.customiuizer.utils.PrefMap
import tv.withaibuild.customiuizer.utils.runConcurrently

class FeatureInstallRegistryTest {

    @Before
    fun setUp() {
        DiagnosticRecorder.reset()
        FeatureInstallRegistry.resetRegistryForTesting()
    }

    @After
    fun tearDown() {
        DiagnosticRecorder.reset()
        FeatureInstallRegistry.resetRegistryForTesting()
        // Restore the production catalog so other test suites that rely on
        // FeatureDispatcher's class-init registration still find the specs.
        FeatureInstallRegistry.registerAll(FeatureCatalog.registrySpecs())
    }

    private fun runtime(processName: String = "test-${System.nanoTime()}"): FeatureRuntime {
        val classLoader = this.javaClass.classLoader!!
        return FeatureRuntime(processName, Any(), classLoader, PrefMap<String, Any>())
    }

    private fun spec(
        id: String = "test",
        aliases: Set<String> = emptySet(),
        condition: (PrefMap<String, Any>) -> Boolean = { true },
        compatibilityPolicy: CompatibilityPolicy = CompatibilityPolicy.CUSTOM,
        compatibilityCheck: (FeatureRuntime) -> CompatibilityResult = {
            CompatibilityResult(
                CompatibilityState.COMPATIBLE,
                ReasonCode.PRIMARY_TARGET_FOUND,
                null,
                HookInstallResult.DISPATCHED
            )
        },
        installer: (FeatureRuntime, HookInstallResult) -> FeatureInstallResult = { _, _ -> FeatureInstallResult.Installed() },
        processScope: ProcessScope? = null,
        installPhase: InstallPhase? = null
    ): FeatureSpec = FeatureSpec(
        contract = null,
        id = id,
        aliases = aliases,
        diagnosticId = id,
        processScope = processScope,
        processTarget = ProcessTarget.Any,
        installPhase = installPhase,
        preferenceKeys = emptySet(),
        condition = condition,
        compatibilityPolicy = compatibilityPolicy,
        compatibilityCheck = compatibilityCheck,
        installer = installer,
        activationRestartTarget = RestartTarget.REBOOT,
        configReloadMode = ConfigReloadMode.NONE
    )

    @Test
    fun disabledFeatureDoesNotCallFactory() {
        var called = 0
        val s = spec(
            condition = { false },
            installer = { _, _ -> called++; FeatureInstallResult.Installed() }
        )
        FeatureInstallRegistry.register(s)

        val result = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())

        assertEquals(FeatureInstallResult.Disabled, result)
        assertEquals(0, called)
    }

    @Test
    fun wrongScopeDoesNotCallFactory() {
        var called = 0
        val s = spec(
            processScope = ProcessScope.SYSTEM_UI,
            installer = { _, _ -> called++; FeatureInstallResult.Installed() }
        )
        FeatureInstallRegistry.register(s)

        val result = FeatureInstallRegistry.installById("test", ProcessScope.LAUNCHER, InstallPhase.PACKAGE_READY, runtime())

        assertTrue(result is FeatureInstallResult.UnsupportedProcess)
        assertEquals(0, called)
    }

    @Test
    fun wrongPhaseDoesNotCallFactory() {
        var called = 0
        val s = spec(
            installPhase = InstallPhase.SYSTEMUI_POST_INIT,
            installer = { _, _ -> called++; FeatureInstallResult.Installed() }
        )
        FeatureInstallRegistry.register(s)

        val result = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())

        assertTrue(result is FeatureInstallResult.WrongPhase)
        assertEquals(0, called)
    }

    @Test
    fun incompatibleDoesNotCallFactory() {
        var called = 0
        val s = spec(
            compatibilityCheck = {
                CompatibilityResult(
                    CompatibilityState.INCOMPATIBLE,
                    ReasonCode.TARGET_NOT_FOUND,
                    null,
                    HookInstallResult()
                )
            },
            installer = { _, _ -> called++; FeatureInstallResult.Installed() }
        )
        FeatureInstallRegistry.register(s)

        val result = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())

        assertTrue(result is FeatureInstallResult.Incompatible)
        assertEquals(0, called)
    }

    @Test
    fun firstInstallReturnsInstalledSecondReturnsAlreadyInstalled() {
        var called = 0
        val s = spec(installer = { _, _ -> called++; FeatureInstallResult.Installed() })
        FeatureInstallRegistry.register(s)
        val rt = runtime()

        val first = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        val second = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)

        assertEquals(FeatureInstallResult.Installed(), first)
        assertEquals(FeatureInstallResult.AlreadyInstalled, second)
        assertEquals(1, called)
    }

    @Test
    fun invalidRouteCannotEvaluateConditionsOrReuseAnInstalledState() {
        var checks = 0
        FeatureInstallRegistry.register(spec(
            processScope = ProcessScope.SYSTEM_UI,
            installPhase = InstallPhase.PACKAGE_READY,
            condition = { checks++; true }
        ))
        val rt = runtime()
        fun install(scope: ProcessScope, phase: InstallPhase) =
            FeatureInstallRegistry.installById("test", scope, phase, rt)
        fun checkRejected() {
            assertTrue(install(ProcessScope.LAUNCHER, InstallPhase.PACKAGE_READY) is FeatureInstallResult.UnsupportedProcess)
            assertTrue(install(ProcessScope.SYSTEM_UI, InstallPhase.SYSTEMUI_POST_INIT) is FeatureInstallResult.WrongPhase)
        }
        checkRejected()
        assertEquals(0, checks)
        assertTrue(install(ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY) is FeatureInstallResult.Installed)
        checkRejected()
        assertEquals(1, checks)
    }

    @Test
    fun transientFailureAllowsRetry() {
        var fail = true
        val s = spec(installer = { _, _ ->
            if (fail) {
                fail = false
                FeatureInstallResult.FailedTransient("boom")
            } else {
                FeatureInstallResult.Installed()
            }
        })
        FeatureInstallRegistry.register(s)
        val rt = runtime()

        val first = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        val second = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)

        assertTrue(first is FeatureInstallResult.FailedTransient)
        assertEquals(FeatureInstallResult.Installed(), second)
    }

    @Test
    fun permanentFailureIsIdempotent() {
        val s = spec(installer = { _, _ -> FeatureInstallResult.FailedPermanent("nope") })
        FeatureInstallRegistry.register(s)
        val rt = runtime()

        val first = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        val second = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)

        assertTrue(first is FeatureInstallResult.FailedPermanent)
        assertTrue(second is FeatureInstallResult.FailedPermanent)
    }

    @Test
    fun oneFailureDoesNotBlockAnotherFeature() {
        val failing = spec(id = "failing", installer = { _, _ -> FeatureInstallResult.FailedTransient("boom") })
        val working = spec(id = "working", installer = { _, _ -> FeatureInstallResult.Installed() })
        FeatureInstallRegistry.register(failing)
        FeatureInstallRegistry.register(working)
        val rt = runtime()

        val r1 = FeatureInstallRegistry.installById("failing", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        val r2 = FeatureInstallRegistry.installById("working", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)

        assertTrue(r1 is FeatureInstallResult.FailedTransient)
        assertEquals(FeatureInstallResult.Installed(), r2)
    }

    @Test
    fun fatalErrorPropagatesAndDoesNotLeaveInstalling() {
        var seen = false
        val s = spec(id = "fatal", installer = { _, _ -> throw OutOfMemoryError("oom") })
        FeatureInstallRegistry.register(s)

        assertThrows(OutOfMemoryError::class.java) {
            try {
                FeatureInstallRegistry.installById("fatal", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime("fatal-process"))
            } catch (oom: OutOfMemoryError) {
                seen = true
                throw oom
            }
        }

        assertTrue(seen)
    }

    @Test
    fun eachLifecycleStateRecordedAtMostOnce() {
        val s = spec(
            id = "once",
            installer = { _, _ -> FeatureInstallResult.Installed() }
        )
        FeatureInstallRegistry.register(s)

        FeatureInstallRegistry.installById("once", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())

        val snapshot = DiagnosticRecorder.summarize()["once"]!!
        assertEquals("REQUESTED, COMPATIBLE and INSTALLED are three records", 3, snapshot.count)
        assertEquals(CompatibilityState.COMPATIBLE, snapshot.compatibility)
        assertEquals(InstallOutcome.INSTALLED, snapshot.installation)
        assertEquals(EnabledState.REQUESTED, snapshot.enabled)
    }

    @Test
    fun rejectsDifferentCanonicalIdsWithSameNormalizedForm() {
        FeatureInstallRegistry.register(spec(id = "statusBarClockTweak"))

        val thrown = assertThrows(IllegalArgumentException::class.java) {
            FeatureInstallRegistry.register(spec(id = "statusbarclocktweak"))
        }

        assertTrue("mentions both canonical ids", thrown.message!!.contains("statusBarClockTweak"))
        assertTrue("mentions the normalized collision", thrown.message!!.contains("statusbarclocktweak"))
    }

    @Test
    fun rejectsCanonicalIdCollidingWithExistingAlias() {
        FeatureInstallRegistry.register(spec(id = "statusbarclocktweak", aliases = setOf("status_bar_clock", "status bar clock")))

        val thrown = assertThrows(IllegalArgumentException::class.java) {
            FeatureInstallRegistry.register(spec(id = "status_bar_clock"))
        }

        assertTrue("mentions alias", thrown.message!!.contains("status_bar_clock"))
    }

    @Test
    fun rejectsAliasMappingToDifferentCanonicalId() {
        FeatureInstallRegistry.register(spec(id = "statusbarclocktweak"))

        val thrown = assertThrows(IllegalArgumentException::class.java) {
            FeatureInstallRegistry.register(spec(id = "otherClock", aliases = setOf("statusbarclocktweak")))
        }

        assertTrue("mentions colliding alias", thrown.message!!.contains("statusbarclocktweak"))
    }

    @Test
    fun sameSpecRegisteredTwiceIsIdempotent() {
        val s = spec(id = "idempotent")
        FeatureInstallRegistry.register(s)
        FeatureInstallRegistry.register(s)

        assertEquals(FeatureInstallResult.Installed(), FeatureInstallRegistry.installById(
            "idempotent", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime()
        ))
    }

    @Test
    fun rejectsSameCanonicalIdWithDifferentSpec() {
        FeatureInstallRegistry.register(spec(id = "samespec", condition = { true }))

        val thrown = assertThrows(IllegalArgumentException::class.java) {
            FeatureInstallRegistry.register(spec(id = "samespec", condition = { false }))
        }

        assertTrue(thrown.message!!.contains("samespec"))
    }

    @Test
    fun resolvesCaseInsensitiveAndSpacedInputToCanonicalId() {
        FeatureInstallRegistry.register(spec(id = "statusBarClockTweak"))

        assertEquals(
            FeatureInstallResult.Installed(),
            FeatureInstallRegistry.installById("STATUS_BAR_CLOCK_TWEAK", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())
        )
        assertEquals(
            FeatureInstallResult.Installed(),
            FeatureInstallRegistry.installById("status bar clock tweak", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())
        )
    }

    @Test
    fun resolvesExplicitAliasToCanonicalId() {
        FeatureInstallRegistry.register(spec(id = "statusBarClockTweak", aliases = setOf("status_bar_clock")))

        assertEquals(
            FeatureInstallResult.Installed(),
            FeatureInstallRegistry.installById("status_bar_clock", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())
        )
    }

    @Test
    fun unknownAliasReturnsFailedPermanent() {
        FeatureInstallRegistry.register(spec(id = "statusBarClockTweak"))

        val result = FeatureInstallRegistry.installById(
            "clockTweak", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime()
        )

        assertTrue(result is FeatureInstallResult.FailedPermanent)
    }

    @Test
    fun resolvedContractIsReusedBetweenCompatibilityAndInstaller() {
        val contract = CanaryContracts.packagePermissions
        var capturedContract: HookTargetContract? = null

        val s = FeatureSpec(
            id = "contractReuse",
            diagnosticId = "contractReuse",
            processTarget = ProcessTarget.Any,
            preferenceKeys = emptySet(),
            condition = { true },
            compatibilityPolicy = CompatibilityPolicy.CUSTOM,
            compatibilityCheck = {
                capturedContract = contract
                CompatibilityResult(
                    CompatibilityState.COMPATIBLE,
                    ReasonCode.PRIMARY_TARGET_FOUND,
                    "contract built once",
                    HookInstallResult(
                        resolvedContract = contract,
                        reasonCode = ReasonCode.PRIMARY_TARGET_FOUND,
                        detail = "contract built once"
                    )
                )
            },
            installer = { _, compatResult ->
                assertEquals("compatibility and installer must use the same contract", contract, compatResult.resolvedContract)
                FeatureInstallResult.Installed()
            },
            activationRestartTarget = RestartTarget.NONE,
            configReloadMode = ConfigReloadMode.NONE
        )
        FeatureInstallRegistry.register(s)

        FeatureInstallRegistry.installById("contractReuse", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())
        assertNotNull("compatibilityCheck built the contract", capturedContract)
    }

    @Test
    fun incompatibleRecordedOnlyOnce() {
        val s = spec(
            id = "inconce",
            compatibilityCheck = {
                CompatibilityResult(
                    CompatibilityState.INCOMPATIBLE,
                    ReasonCode.TARGET_NOT_FOUND,
                    null,
                    HookInstallResult()
                )
            }
        )
        FeatureInstallRegistry.register(s)

        FeatureInstallRegistry.installById("inconce", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())

        val snapshot = DiagnosticRecorder.summarize()["inconce"]!!
        assertEquals("REQUESTED, INCOMPATIBLE and INSTALLATION FAILED are three records", 3, snapshot.count)
        assertEquals(CompatibilityState.INCOMPATIBLE, snapshot.compatibility)
        assertEquals(InstallOutcome.FAILED, snapshot.installation)
        assertEquals(EnabledState.REQUESTED, snapshot.enabled)
    }

    @Test
    fun conditionFalse_createsNoRuntimeState() {
        val s = spec(condition = { false })
        FeatureInstallRegistry.register(s)

        val result = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())

        assertEquals(FeatureInstallResult.Disabled, result)
        assertEquals(0, DiagnosticRecorder.summarize().size)
    }

    @Test
    fun conditionException_isIsolatedToFeature() {
        val s = spec(condition = { throw RuntimeException("condition boom") })
        FeatureInstallRegistry.register(s)

        val result = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())

        assertTrue(result is FeatureInstallResult.FailedTransient)
        val snapshot = DiagnosticRecorder.summarize()["test"]!!
        assertEquals(ReasonCode.CONDITION_EVALUATION_FAILED, snapshot.reasonCode)
        assertEquals(InstallOutcome.FAILED, snapshot.installation)
    }

    @Test
    fun conditionException_doesNotRunCompatibilityOrInstaller() {
        var compatibilityCalled = 0
        var installerCalled = 0
        val s = spec(
            condition = { throw RuntimeException("condition boom") },
            compatibilityCheck = { compatibilityCalled++; CompatibilityResult(CompatibilityState.COMPATIBLE, ReasonCode.PRIMARY_TARGET_FOUND, null, HookInstallResult.DISPATCHED) },
            installer = { _, _ -> installerCalled++; FeatureInstallResult.Installed() }
        )
        FeatureInstallRegistry.register(s)

        FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())

        assertEquals(0, compatibilityCalled)
        assertEquals(0, installerCalled)
    }

    @Test
    fun conditionException_allowsLaterRetry() {
        var shouldThrow = true
        val s = spec(
            id = "retryableCondition",
            condition = {
                if (shouldThrow) throw RuntimeException("condition boom")
                true
            },
            installer = { _, _ -> FeatureInstallResult.Installed() }
        )
        FeatureInstallRegistry.register(s)

        val rt = runtime("retryable-condition")
        val first = FeatureInstallRegistry.installById("retryableCondition", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        assertTrue(first is FeatureInstallResult.FailedTransient)

        shouldThrow = false
        val second = FeatureInstallRegistry.installById("retryableCondition", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        assertEquals(FeatureInstallResult.Installed(), second)
    }

    @Test
    fun conditionException_doesNotBlockOtherFeature() {
        val failing = spec(id = "badCondition", condition = { throw RuntimeException("boom") })
        val working = spec(id = "goodCondition", installer = { _, _ -> FeatureInstallResult.Installed() })
        FeatureInstallRegistry.register(failing)
        FeatureInstallRegistry.register(working)
        val rt = runtime()

        val r1 = FeatureInstallRegistry.installById("badCondition", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        val r2 = FeatureInstallRegistry.installById("goodCondition", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)

        assertTrue(r1 is FeatureInstallResult.FailedTransient)
        assertEquals(FeatureInstallResult.Installed(), r2)
    }

    @Test
    fun conditionFatalErrorPropagates() {
        val s = spec(condition = { throw OutOfMemoryError("condition oom") })
        FeatureInstallRegistry.register(s)

        assertThrows(OutOfMemoryError::class.java) {
            FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())
        }
    }

    @Test
    fun concurrentInstall_aliasAndCanonicalRunCompatibilityAndInstallerOnce() {
        val compatibilityCount = AtomicInteger()
        val installCount = AtomicInteger()
        FeatureInstallRegistry.register(spec(
            id = "canonical",
            aliases = setOf("alias"),
            compatibilityCheck = {
                compatibilityCount.incrementAndGet()
                CompatibilityResult(CompatibilityState.COMPATIBLE, ReasonCode.PRIMARY_TARGET_FOUND, null, HookInstallResult.DISPATCHED)
            },
            installer = { _, _ ->
                installCount.incrementAndGet()
                FeatureInstallResult.Installed()
            }
        ))
        val rt = runtime()
        val results = runConcurrently(4) { index ->
            val id = if (index % 2 == 0) "alias" else "canonical"
            FeatureInstallRegistry.installById(id, ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        }

        assertEquals(1, results.count { it is FeatureInstallResult.Installed })
        assertEquals(3, results.count { it is FeatureInstallResult.AlreadyInstalled || it is FeatureInstallResult.FailedTransient })
        assertEquals(1, compatibilityCount.get())
        assertEquals(1, installCount.get())
        assertEquals(FeatureInstallResult.AlreadyInstalled,
            FeatureInstallRegistry.installById("alias", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt))
    }

    @Test
    fun concurrentInstall_sameFeature_onlyOneThreadOwnsInstalling() {
        val stateClaimed = CountDownLatch(1)
        val canFinish = CountDownLatch(1)
        FeatureInstallRegistry.register(spec(id = "owning", installer = { _, _ ->
            stateClaimed.countDown()
            check(canFinish.await(10, TimeUnit.SECONDS)) { "Second caller blocked on the installer" }
            FeatureInstallResult.Installed()
        }))
        val rt = runtime()
        fun install() = FeatureInstallRegistry.installById("owning", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)

        runConcurrently(
            { assertEquals(FeatureInstallResult.Installed(), install()) },
            {
                try {
                    assertTrue("Installer never started", stateClaimed.await(5, TimeUnit.SECONDS))
                    assertTrue("Second caller should see the in-progress install", install() is FeatureInstallResult.FailedTransient)
                } finally {
                    canFinish.countDown()
                }
            }
        )
        assertEquals(FeatureInstallResult.AlreadyInstalled, install())
    }

    @Test
    fun concurrentInstall_differentFeaturesAndProcessesAreIndependent() {
        val calls = ConcurrentLinkedQueue<Pair<String, String>>()
        val ids = listOf("featureA", "featureB")
        for (id in ids) {
            FeatureInstallRegistry.register(spec(id = id, installer = { rt, _ ->
                calls.add(id to rt.processName)
                FeatureInstallResult.Installed()
            }))
        }
        val targets = ids.flatMap { id -> listOf(id to "process-a", id to "process-b") }
        runConcurrently(targets.size) { index ->
            val (id, process) = targets[index]
            assertEquals(FeatureInstallResult.Installed(),
                FeatureInstallRegistry.installById(id, ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime(process)))
        }
        assertEquals(targets.size, calls.size)
        assertEquals(targets.toSet(), calls.toSet())
    }

    @Test
    fun transientFailure_releasesClaimAndAllowsRetry() {
        var fail = true
        val s = spec(
            id = "transientRetry",
            installer = { _, _ ->
                if (fail) {
                    fail = false
                    FeatureInstallResult.FailedTransient("boom")
                } else {
                    FeatureInstallResult.Installed()
                }
            }
        )
        FeatureInstallRegistry.register(s)
        val rt = runtime("transient-retry")

        val first = FeatureInstallRegistry.installById("transientRetry", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        val second = FeatureInstallRegistry.installById("transientRetry", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)

        assertTrue(first is FeatureInstallResult.FailedTransient)
        assertEquals(FeatureInstallResult.Installed(), second)
    }

    @Test
    fun ordinaryException_isTerminalBecauseHooksMayAlreadyExist() {
        var fail = true
        val s = spec(
            id = "ordinaryRetry",
            installer = { _, _ ->
                if (fail) {
                    fail = false
                    throw RuntimeException("installer boom")
                } else {
                    FeatureInstallResult.Installed()
                }
            }
        )
        FeatureInstallRegistry.register(s)
        val rt = runtime("ordinary-retry")

        val first = FeatureInstallRegistry.installById("ordinaryRetry", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        val second = FeatureInstallRegistry.installById("ordinaryRetry", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)

        assertTrue(first is FeatureInstallResult.FailedPermanent)
        assertTrue(second is FeatureInstallResult.FailedPermanent)
    }

    @Test
    fun fatalError_releasesClaimAndPropagates() {
        var seen = false
        val s = spec(id = "fatalInstaller", installer = { _, _ -> throw OutOfMemoryError("oom") })
        FeatureInstallRegistry.register(s)

        assertThrows(OutOfMemoryError::class.java) {
            try {
                FeatureInstallRegistry.installById("fatalInstaller", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime("fatal-process"))
            } catch (oom: OutOfMemoryError) {
                seen = true
                throw oom
            }
        }

        assertTrue(seen)
    }

    @Test
    fun permanentFailure_blocksFutureInstall() {
        val s = spec(id = "permFail", installer = { _, _ -> FeatureInstallResult.FailedPermanent("nope") })
        FeatureInstallRegistry.register(s)
        val rt = runtime("perm-fail")

        val first = FeatureInstallRegistry.installById("permFail", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        val second = FeatureInstallRegistry.installById("permFail", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)

        assertTrue(first is FeatureInstallResult.FailedPermanent)
        assertTrue(second is FeatureInstallResult.FailedPermanent)
    }

    @Test
    fun installedReturnsAlreadyInstalledWithoutRunningCondition() {
        var conditionCalled = 0
        val s = spec(
            id = "cached",
            condition = { conditionCalled++; true },
            installer = { _, _ -> FeatureInstallResult.Installed() }
        )
        FeatureInstallRegistry.register(s)
        val rt = runtime("cached-process")

        val first = FeatureInstallRegistry.installById("cached", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        conditionCalled = 0
        val second = FeatureInstallRegistry.installById("cached", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)

        assertEquals(FeatureInstallResult.Installed(), first)
        assertEquals(FeatureInstallResult.AlreadyInstalled, second)
        assertEquals(0, conditionCalled)
    }

    @Test
    fun concurrentConflictingRegistration_onlyOneSucceeds() {
        val a = spec(id = "conflict", condition = { true })
        val b = spec(id = "conflict", condition = { false })

        val specs = listOf(a, b)
        val registered = runConcurrently(2) { index ->
            try {
                FeatureInstallRegistry.register(specs[index])
                true
            } catch (_: IllegalArgumentException) {
                false
            }
        }

        assertEquals(1, registered.count { it })
        val result = FeatureInstallRegistry.installById("conflict", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime())
        assertEquals(if (registered.first()) FeatureInstallResult.Installed() else FeatureInstallResult.Disabled, result)
    }

    @Test
    fun failedAliasRegistration_leavesNoPartialMappings() {
        FeatureInstallRegistry.register(spec(id = "aliasA", aliases = setOf("shared_alias")))
        val rejected = spec(id = "aliasB", aliases = linkedSetOf("fresh_alias", "shared_alias"))
        assertThrows(IllegalArgumentException::class.java) {
            FeatureInstallRegistry.register(rejected)
        }

        val rt = runtime()
        fun install(id: String) = FeatureInstallRegistry.installById(id, ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        assertEquals(FeatureInstallResult.Installed(), install("shared_alias"))
        assertEquals(FeatureInstallResult.AlreadyInstalled, install("aliasA"))
        assertTrue(install("aliasB") is FeatureInstallResult.FailedPermanent)
        assertTrue(install("fresh_alias") is FeatureInstallResult.FailedPermanent)
        FeatureInstallRegistry.register(spec(id = "aliasB", aliases = setOf("fresh_alias")))
        assertEquals(FeatureInstallResult.Installed(), install("fresh_alias"))
        assertEquals(FeatureInstallResult.AlreadyInstalled, install("aliasB"))
    }

    @Test
    fun failedCanonicalRegistration_preservesOriginalAndDoesNotReserveNewAlias() {
        FeatureInstallRegistry.register(spec(id = "canonicalDup"))
        assertThrows(IllegalArgumentException::class.java) {
            FeatureInstallRegistry.register(spec(id = "canonicalDup", aliases = setOf("fresh_alias"), condition = { false }))
        }

        FeatureInstallRegistry.register(spec(id = "fresh_alias"))
        val rt = runtime()
        for (id in listOf("canonicalDup", "fresh_alias")) {
            assertEquals(FeatureInstallResult.Installed(),
                FeatureInstallRegistry.installById(id, ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt))
        }
    }

    @Test
    fun idempotentSameSpecConcurrentRegistration_succeeds() {
        val s = spec(id = "idempotentReg")
        runConcurrently(4) { FeatureInstallRegistry.register(s) }

        assertEquals(FeatureInstallResult.Installed(), FeatureInstallRegistry.installById("idempotentReg", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, runtime()))
    }

    @Test
    fun conditionWrappedOomPropagatesOriginalAndReleasesState() {
        val failure = OutOfMemoryError("condition wrapped oom")
        var shouldThrow = true
        val s = spec(
            id = "wrappedConditionOom",
            condition = {
                if (shouldThrow) throw RuntimeException(failure)
                true
            },
            installer = { _, _ -> FeatureInstallResult.Installed() }
        )
        FeatureInstallRegistry.register(s)
        val rt = runtime("wrapped-condition-oom")

        assertSame(failure, thrownFatal {
            FeatureInstallRegistry.installById("wrappedConditionOom", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        })

        shouldThrow = false
        assertEquals(
            FeatureInstallResult.Installed(),
            FeatureInstallRegistry.installById("wrappedConditionOom", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        )
    }

    @Test
    fun compatibilityWrappedVmErrorPropagatesOriginalAndReleasesState() {
        val failure = InternalError("compat wrapped vm")
        var shouldThrow = true
        val s = spec(
            id = "wrappedCompatVm",
            compatibilityCheck = {
                if (shouldThrow) throw RuntimeException(failure)
                CompatibilityResult(
                    CompatibilityState.COMPATIBLE,
                    ReasonCode.PRIMARY_TARGET_FOUND,
                    null,
                    HookInstallResult.DISPATCHED
                )
            },
            installer = { _, _ -> FeatureInstallResult.Installed() }
        )
        FeatureInstallRegistry.register(s)
        val rt = runtime("wrapped-compat-vm")

        assertSame(failure, thrownFatal {
            FeatureInstallRegistry.installById("wrappedCompatVm", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        })

        shouldThrow = false
        assertEquals(
            FeatureInstallResult.Installed(),
            FeatureInstallRegistry.installById("wrappedCompatVm", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        )
    }

    @Test
    fun installerWrappedOomPropagatesOriginalAndReleasesState() {
        val failure = OutOfMemoryError("installer wrapped oom")
        var shouldThrow = true
        val s = spec(
            id = "wrappedInstallerOom",
            installer = { _, _ ->
                if (shouldThrow) throw RuntimeException(failure)
                FeatureInstallResult.Installed()
            }
        )
        FeatureInstallRegistry.register(s)
        val rt = runtime("wrapped-installer-oom")

        assertSame(failure, thrownFatal {
            FeatureInstallRegistry.installById("wrappedInstallerOom", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        })

        shouldThrow = false
        assertEquals(
            FeatureInstallResult.Installed(),
            FeatureInstallRegistry.installById("wrappedInstallerOom", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        )
    }

    private inline fun thrownFatal(block: () -> Unit): Throwable {
        try {
            block()
            fail("expected fatal throwable")
            throw AssertionError("unreachable")
        } catch (oom: OutOfMemoryError) {
            return oom
        } catch (td: ThreadDeath) {
            return td
        } catch (vm: VirtualMachineError) {
            return vm
        }
    }

    @Test
    fun sameProcessDifferentClassLoadersHaveIndependentState() {
        var calls = 0
        FeatureInstallRegistry.register(spec(installer = { _, _ -> calls++; FeatureInstallResult.Installed() }))
        val parent = javaClass.classLoader!!
        val first = FeatureRuntime("same-process", Any(), object : ClassLoader(parent) {}, PrefMap())
        val second = FeatureRuntime("same-process", Any(), object : ClassLoader(parent) {}, PrefMap())
        assertTrue(FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, first).isActive)
        assertTrue(FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, second).isActive)
        assertEquals(2, calls)
    }

    @Test
    fun failureFormattingCannotReenterAnUnclaimedInstaller() {
        var calls = 0
        var nested: FeatureInstallResult? = null
        val rt = runtime("reentrant-failure")
        val failure = object : RuntimeException() {
            override val message: String
                get() {
                    nested = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
                    return "failed after side effects"
                }
        }
        FeatureInstallRegistry.register(spec(installer = { _, _ ->
            calls++
            if (calls == 1) throw failure
            FeatureInstallResult.Installed()
        }))
        val result = FeatureInstallRegistry.installById("test", ProcessScope.SYSTEM_UI, InstallPhase.PACKAGE_READY, rt)
        assertTrue(result is FeatureInstallResult.FailedPermanent)
        assertTrue(nested is FeatureInstallResult.FailedTransient)
        assertEquals(1, calls)
    }

    @Test
    fun failedSessionWithOneLiveHookIsTerminal() {
        val target = tv.withaibuild.customiuizer.mods.utils.HookTargetSpec(
            "partial", tv.withaibuild.customiuizer.mods.utils.HookOperation.EXACT_METHOD, "Test", "run")
        val live = tv.withaibuild.customiuizer.mods.utils.HookTargetRecord(target, "partial", installedCount = 1)
        val partial = HookInstallResult(records = listOf(live), installation = InstallOutcome.FAILED)
        val empty = HookInstallResult(installation = InstallOutcome.FAILED)
        with(FeatureCatalog) {
            assertTrue(partial.toFeatureInstallResult("partial") is FeatureInstallResult.FailedPermanent)
            assertTrue(empty.toFeatureInstallResult("empty") is FeatureInstallResult.FailedTransient)
        }
    }
}
