package tv.withaibuild.customiuizer.mods.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.withaibuild.customiuizer.utils.PrefMap

class DeviceInfoMonitorLifecycleTest {

    @Test
    fun disabledFeatureDoesNotStartTicker() {
        val state = DeviceInfoMonitor.LifecycleState()

        assertFalse(state.start(enabled = false, interactive = true))
        assertFalse(state.canSchedule())
    }

    @Test
    fun screenOffSuspendsAndScreenOnRequestsImmediateTick() {
        val state = DeviceInfoMonitor.LifecycleState()
        assertTrue(state.start(enabled = true, interactive = true))

        state.onScreenOff()
        assertFalse(state.canSchedule())

        assertTrue(state.onScreenOn())
        assertTrue(state.canSchedule())
    }

    @Test
    fun startWhileScreenIsOffWaitsForScreenOn() {
        val state = DeviceInfoMonitor.LifecycleState()

        assertFalse(state.start(enabled = true, interactive = false))
        assertTrue(state.onScreenOn())
        assertTrue(state.canSchedule())
    }

    @Test
    fun failuresBackOffToBoundAndSuccessRestoresBaseDelay() {
        val source = DeviceInfoMonitor.ReadBackoff()
        var now = 0L
        for (delay in listOf(4000L, 8000L, 16000L, 32000L, 60000L, 60000L)) {
            assertTrue(source.canRead(now))
            assertEquals(delay, source.nextDelay(now, needed = true, success = false))
            assertFalse(source.canRead(now + 1999))
            now += delay
        }
        assertEquals(DeviceInfoMonitor.BASE_DELAY_MS, source.nextDelay(now, needed = true, success = true))
        assertTrue(source.canRead(now))
        assertEquals(4000L, source.nextDelay(now, needed = true, success = false))
    }

    @Test
    fun healthyBatteryAndFailedCpuHaveIndependentRetryWindows() {
        val battery = DeviceInfoMonitor.ReadBackoff()
        val cpu = DeviceInfoMonitor.ReadBackoff()
        val attempts = mutableListOf<Long>()
        for (now in 0L..16_000L step 2_000) {
            assertTrue(battery.canRead(now))
            if (cpu.canRead(now)) attempts += now
            val healthyDelay = battery.nextDelay(now, needed = true, success = true)
            val retry = cpu.nextDelay(now, needed = true, success = false)
            assertEquals(2_000L, minOf(healthyDelay, retry))
        }
        assertEquals(listOf(0L, 4_000L, 12_000L), attempts)
        assertEquals(DeviceInfoMonitor.MAX_DELAY_MS, cpu.nextDelay(18_000L, needed = false, success = false))
        assertTrue(cpu.canRead(18_000L))
        assertEquals(4_000L, cpu.nextDelay(18_000L, needed = true, success = false))
        cpu.reset()
        assertTrue(cpu.canRead(18_000L))
    }

    @Test
    fun repeatedScreenOnDoesNotRestartTheTimer() {
        val state = DeviceInfoMonitor.LifecycleState()
        state.start(enabled = true, interactive = true)
        assertFalse(state.onScreenOn())
        state.onScreenOff()
        assertTrue(state.onScreenOn())
        assertFalse(state.onScreenOn())
    }

    @Test
    fun repeatedStopIsIdempotent() {
        val state = DeviceInfoMonitor.LifecycleState()
        state.start(enabled = true, interactive = true)

        state.stop()
        state.stop()

        assertFalse(state.running)
        assertFalse(state.screenOn)
    }

    @Test
    fun currentTickRequiresMatchingGenerationSnapshotAndScheduleState() {
        val snapshot = DeviceInfoMonitor.readSnapshot(PrefMap())

        assertTrue(DeviceInfoMonitor.isCurrentTick(3, 3, snapshot, snapshot, true))
        assertFalse(DeviceInfoMonitor.isCurrentTick(2, 3, snapshot, snapshot, true))
        assertFalse(
            DeviceInfoMonitor.isCurrentTick(
                3,
                3,
                snapshot,
                snapshot.copy(batteryPositive = !snapshot.batteryPositive),
                true
            )
        )
        assertFalse(DeviceInfoMonitor.isCurrentTick(3, 3, snapshot, snapshot, false))
    }

    @Test
    fun screenOffRejectsCurrentTickUntilScreenOn() {
        val state = DeviceInfoMonitor.LifecycleState()
        val snapshot = DeviceInfoMonitor.readSnapshot(PrefMap())

        state.start(enabled = true, interactive = true)
        assertTrue(state.canSchedule())
        assertTrue(DeviceInfoMonitor.isCurrentTick(1, 1, snapshot, snapshot, state.canSchedule()))

        state.onScreenOff()
        assertFalse(state.canSchedule())
        assertFalse(DeviceInfoMonitor.isCurrentTick(1, 1, snapshot, snapshot, state.canSchedule()))

        assertTrue(state.onScreenOn())
        assertTrue(state.canSchedule())
        assertTrue(DeviceInfoMonitor.isCurrentTick(1, 1, snapshot, snapshot, state.canSchedule()))
    }

    @Test
    fun stopRejectsCurrentTick() {
        val state = DeviceInfoMonitor.LifecycleState()
        val snapshot = DeviceInfoMonitor.readSnapshot(PrefMap())

        state.start(enabled = true, interactive = true)
        assertTrue(DeviceInfoMonitor.isCurrentTick(1, 1, snapshot, snapshot, state.canSchedule()))

        state.stop()
        assertFalse(DeviceInfoMonitor.isCurrentTick(1, 1, snapshot, snapshot, state.canSchedule()))
    }
}
