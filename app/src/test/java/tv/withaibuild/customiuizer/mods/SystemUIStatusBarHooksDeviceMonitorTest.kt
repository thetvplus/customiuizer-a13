package tv.withaibuild.customiuizer.mods

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tv.withaibuild.customiuizer.mods.utils.DeviceInfoMonitor
import tv.withaibuild.customiuizer.mods.utils.DeviceInfoSysfsParser
import tv.withaibuild.customiuizer.mods.utils.DeviceInfoSysfsParser.MISSING
import tv.withaibuild.customiuizer.utils.PrefMap
import java.util.Locale

class SystemUIStatusBarHooksDeviceMonitorTest {

    private lateinit var originalLocale: Locale

    @Before
    fun setLocale() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.ROOT)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    private fun p(key: String): String =
        if (key.startsWith("pref_key_")) key else "pref_key_$key"

    private fun prefs(vararg entries: Pair<String, Any?>): PrefMap<String, Any> {
        val map = PrefMap<String, Any>()
        for ((k, v) in entries) if (v != null) map[p(k)] = v
        return map
    }

    @Test
    fun snapshotReadsAllDynamicValues() {
        val map = prefs(
            "system_statusbar_batterytempandcurrent_incharge" to true,
            "system_statusbar_batterytempandcurrent_content" to "4",
            "system_statusbar_batterytempandcurrent_temp_decimal" to true,
            "system_statusbar_batterytempandcurrent_fixcurrentratio" to true,
            "system_statusbar_batterytempandcurrent_positive" to true,
            "system_statusbar_batterytempandcurrent_singlerow" to true,
            "system_statusbar_batterytempandcurrent_reverseorder" to true,
            "system_statusbar_batterytempandcurrent_hideunit" to "2",
            "system_statusbar_showdevicetemperature_content" to "2",
            "system_statusbar_showdevicetemperature_hideunit" to true,
            "system_statusbar_showdevicetemperature_singlerow" to true,
            "system_statusbar_showdevicetemperature_reverseorder" to true
        )

        val snap = DeviceInfoMonitor.readSnapshot(map)

        assertTrue(snap.batteryInCharge)
        assertEquals(4, snap.batteryContentOpt)
        assertTrue(snap.batteryTempDecimal)
        assertTrue(snap.batteryFixCurrentRatio)
        assertTrue(snap.batteryPositive)
        assertTrue(snap.batterySingleRow)
        assertTrue(snap.batteryReverseOrder)
        assertEquals(2, snap.batteryHideUnit)
        assertEquals(2, snap.deviceTempContentOpt)
        assertTrue(snap.deviceTempHideUnit)
        assertTrue(snap.deviceTempSingleRow)
        assertTrue(snap.deviceTempReverseOrder)
    }

    @Test
    fun snapshotDoesNotIncludeFixedSlotSettings() {
        val map = prefs(
            "system_statusbar_batterytempandcurrent" to true,
            "system_statusbar_showdevicetemperature" to true,
            "system_statusbar_batterytempandcurrent_atright" to true,
            "system_statusbar_showdevicetemperature_atright" to true,
            "system_statusbar_batterytempandcurrent_fontsize" to 30,
            "system_statusbar_batterytempandcurrent_leftmargin" to 4
        )

        val snap = DeviceInfoMonitor.readSnapshot(map)

        // Slot placement and style remain fixed outside the controller snapshot.
        assertEquals(1, snap.batteryContentOpt)
    }

    @Test
    fun snapshotUsesHookTimeMasterTogglesWhenProvided() {
        val map = prefs(
            "system_statusbar_batterytempandcurrent" to false,
            "system_statusbar_showdevicetemperature" to true
        )

        val snap = DeviceInfoMonitor.readSnapshot(
            map,
            showBatteryDetail = true,
            showDeviceTemp = false
        )

        assertTrue(snap.showBatteryDetail)
        assertFalse(snap.showDeviceTemp)
        assertTrue(snap.enabled)
    }

    @Test
    fun snapshotUsesDefaultsForMissingAndMalformedValues() {
        val map = prefs(
            "system_statusbar_batterytempandcurrent_incharge" to "notABoolean",
            "system_statusbar_batterytempandcurrent_content" to "bad",
            "system_statusbar_batterytempandcurrent_hideunit" to "alsoBad"
        )

        val snap = DeviceInfoMonitor.readSnapshot(map)

        assertFalse(snap.batteryInCharge)
        assertEquals(1, snap.batteryContentOpt)
        assertEquals(0, snap.batteryHideUnit)
    }

    @Test
    fun snapshotIsConsistentAndImmutablePerTick() {
        val map = prefs(
            "system_statusbar_batterytempandcurrent_content" to "1",
            "system_statusbar_batterytempandcurrent_hideunit" to "0"
        )

        val snap = DeviceInfoMonitor.readSnapshot(map)

        // Mutating the map after the snapshot is taken must not change the snapshot.
        map[p("system_statusbar_batterytempandcurrent_content")] = 5
        map[p("system_statusbar_batterytempandcurrent_hideunit")] = 3

        assertEquals(1, snap.batteryContentOpt)
        assertEquals(0, snap.batteryHideUnit)
    }

    @Test
    fun nextTickSeesUpdatedPreferences() {
        val map = prefs(
            "system_statusbar_batterytempandcurrent_content" to "1",
            "system_statusbar_batterytempandcurrent_hideunit" to "0"
        )

        val first = DeviceInfoMonitor.readSnapshot(map)
        assertEquals(1, first.batteryContentOpt)

        map[p("system_statusbar_batterytempandcurrent_content")] = 4
        val second = DeviceInfoMonitor.readSnapshot(map)
        assertEquals(4, second.batteryContentOpt)
    }

    @Test
    fun buildBatteryInfoUsesSnapshotConsistently() {
        val snap = DeviceInfoMonitor.Snapshot(
            batteryInCharge = false,
            batteryContentOpt = 1,
            batteryTempDecimal = false,
            batteryFixCurrentRatio = false,
            batteryPositive = false,
            batterySingleRow = true,
            batteryReverseOrder = false,
            batteryHideUnit = 0,
            deviceTempContentOpt = 1,
            deviceTempHideUnit = false,
            deviceTempSingleRow = false,
            deviceTempReverseOrder = false
        )

        val text = DeviceInfoMonitor.buildBatteryInfo(snap, 350, -1_250_000, 4_200_000)

        // Temp = 35 (350/10, no decimal because 350 % 10 == 0)
        // Current = -1 * round(-1250000 / 1000) = 1250 mA -> 1.25 A
        assertEquals("35\u2103 1.25A", text)
    }

    @Test
    fun buildBatteryInfoReactsToSnapshotChanges() {
        val snap = DeviceInfoMonitor.Snapshot(
            batteryInCharge = false,
            batteryContentOpt = 1,
            batteryTempDecimal = false,
            batteryFixCurrentRatio = false,
            batteryPositive = true,
            batterySingleRow = true,
            batteryReverseOrder = false,
            batteryHideUnit = 0,
            deviceTempContentOpt = 1,
            deviceTempHideUnit = false,
            deviceTempSingleRow = false,
            deviceTempReverseOrder = false
        )

        val text = DeviceInfoMonitor.buildBatteryInfo(snap, 351, -500_000, 4_200_000)

        // positive => raw current made absolute; 500 mA displayed as 500 mA.
        // temp 351 -> 35.1 (not divisible by 10)
        assertEquals("35.1\u2103 500mA", text)
    }

    @Test
    fun buildBatteryInfoDisplaysGenuineZeroValues() {
        val snap = DeviceInfoMonitor.Snapshot(
            batteryInCharge = false,
            batteryContentOpt = 1,
            batteryTempDecimal = false,
            batteryFixCurrentRatio = false,
            batteryPositive = false,
            batterySingleRow = true,
            batteryReverseOrder = false,
            batteryHideUnit = 0,
            deviceTempContentOpt = 1,
            deviceTempHideUnit = false,
            deviceTempSingleRow = false,
            deviceTempReverseOrder = false
        )

        val text = DeviceInfoMonitor.buildBatteryInfo(snap, 0, 0, 0)

        // Both keys are present. An idle battery can have a measured current of zero.
        assertEquals("0\u2103 0mA", text)
    }

    @Test
    fun buildDeviceInfoDualTemperatureReadsBoth() {
        val snap = DeviceInfoMonitor.Snapshot(
            batteryInCharge = false,
            batteryContentOpt = 1,
            batteryTempDecimal = false,
            batteryFixCurrentRatio = false,
            batteryPositive = false,
            batterySingleRow = false,
            batteryReverseOrder = false,
            batteryHideUnit = 0,
            deviceTempContentOpt = 1,
            deviceTempHideUnit = false,
            deviceTempSingleRow = true,
            deviceTempReverseOrder = true
        )

        val text = DeviceInfoMonitor.buildDeviceInfo(snap, 360, 45_000)

        // reverse order with single row: CPU 45.0℃ before battery 36.0℃
        assertEquals("45.0\u2103 36.0\u2103", text)
    }

    @Test
    fun buildDeviceInfoBatteryOnlyDoesNotNeedCpu() {
        val snap = DeviceInfoMonitor.Snapshot(
            batteryInCharge = false,
            batteryContentOpt = 1,
            batteryTempDecimal = false,
            batteryFixCurrentRatio = false,
            batteryPositive = false,
            batterySingleRow = false,
            batteryReverseOrder = false,
            batteryHideUnit = 0,
            deviceTempContentOpt = 2,
            deviceTempHideUnit = false,
            deviceTempSingleRow = true,
            deviceTempReverseOrder = false
        )

        val text = DeviceInfoMonitor.buildDeviceInfo(snap, 360, 0)

        // content=2: only battery temperature, CPU may be 0
        assertEquals("36.0\u2103", text)
    }

    @Test
    fun buildDeviceInfoCpuOnlyDoesNotNeedBattery() {
        val snap = DeviceInfoMonitor.Snapshot(
            batteryInCharge = false,
            batteryContentOpt = 1,
            batteryTempDecimal = false,
            batteryFixCurrentRatio = false,
            batteryPositive = false,
            batterySingleRow = false,
            batteryReverseOrder = false,
            batteryHideUnit = 0,
            deviceTempContentOpt = 3,
            deviceTempHideUnit = false,
            deviceTempSingleRow = false,
            deviceTempReverseOrder = false
        )

        val text = DeviceInfoMonitor.buildDeviceInfo(snap, 0, 45_000)

        // content=3: only CPU temperature, battery may be 0
        assertEquals("45.0\u2103", text)
    }

    @Test
    fun buildDeviceInfoIllegalContentFallsBackToDual() {
        val snap = DeviceInfoMonitor.Snapshot(
            batteryInCharge = false,
            batteryContentOpt = 1,
            batteryTempDecimal = false,
            batteryFixCurrentRatio = false,
            batteryPositive = false,
            batterySingleRow = false,
            batteryReverseOrder = false,
            batteryHideUnit = 0,
            deviceTempContentOpt = 42,
            deviceTempHideUnit = false,
            deviceTempSingleRow = true,
            deviceTempReverseOrder = false
        )

        val text = DeviceInfoMonitor.buildDeviceInfo(snap, 360, 45_000)

        // Illegal content value falls back to mode 1 (battery + CPU)
        assertEquals("36.0\u2103 45.0\u2103", text)
    }

    @Test fun missingFieldsDoNotInventPowerCurrentOrTemperature() {
        val settings = DeviceInfoMonitor.readSnapshot(prefs()).copy(batterySingleRow = true)
        fun format(opt: Int, temp: Long = MISSING, current: Long = MISSING, voltage: Long = MISSING) =
            DeviceInfoMonitor.buildBatteryInfo(settings.copy(batteryContentOpt = opt), temp, current, voltage)
        for (mode in 1..5) assertEquals("", format(mode))
        assertEquals("24.5℃", format(1, temp = 245))
        assertEquals("0mA", format(1, current = 0))
        assertEquals("", format(2, current = 2345))
        assertEquals("", format(2, current = 0, voltage = 0))
        assertEquals("", format(2, current = 2345, voltage = -1))
        assertEquals("0.00W", format(2, current = 0, voltage = 4_000_000))
        assertEquals("-500mA", format(3, current = 500_000))
        assertEquals("2.00W", format(4, current = -500_000, voltage = 4_000_000))
        assertEquals("0℃", format(4, temp = 0, voltage = 4_000_000))
        assertEquals("500mA", format(5, current = -500_000))
        assertEquals("500mA 2.00W", format(5, current = -500_000, voltage = 4_000_000))
        assertEquals("0℃ 0mA", format(123, temp = 0, current = 0))
    }

    @Test fun unitsReversalAndCurrentCorrectionApplyOnlyToPresentValues() {
        val snap = DeviceInfoMonitor.readSnapshot(prefs()).copy(
            batteryContentOpt = 5, batteryReverseOrder = true, batteryHideUnit = 1,
            batteryPositive = true, batteryFixCurrentRatio = true
        )
        fun format(current: Long, voltage: Long) = DeviceInfoMonitor.buildBatteryInfo(snap, MISSING, current, voltage)
        assertEquals("5.00\n1.25", format(1250, 4_000_000))
        assertEquals("1.25", format(-1250, MISSING))
        assertEquals("2147483.65", format(Int.MIN_VALUE.toLong(), MISSING))
    }

    @Test fun dualTemperatureKeepsAvailableSensorAndHonorsSingleSourceSelection() {
        val snap = DeviceInfoMonitor.readSnapshot(prefs()).copy(deviceTempReverseOrder = true)
        fun format(temp: Long, cpu: Long, mode: Int = 1) =
            DeviceInfoMonitor.buildDeviceInfo(snap.copy(deviceTempContentOpt = mode), temp, cpu)
        assertEquals("", format(MISSING, MISSING))
        assertEquals("0.0℃", format(0, MISSING))
        assertEquals("-4.5℃", format(MISSING, -4500))
        assertEquals("0.0℃\n0.0℃", format(0, 0))
        assertEquals("", format(MISSING, 39000, 2))
        assertEquals("", format(350, MISSING, 3))
        assertEquals("0.0℃", format(MISSING, 0, 3))
    }

    @Test fun repeatedPartialParsesRestoreReadingsOnlyWhenEachKeyRecovers() {
        val snap = DeviceInfoMonitor.readSnapshot(prefs()).copy(batteryContentOpt = 4, batteryReverseOrder = true)
        val values = DeviceInfoSysfsParser.BatteryValues()
        fun read(text: String): String {
            val bytes = text.toByteArray()
            assertTrue(DeviceInfoSysfsParser.parseBatteryUevent(bytes, bytes.size, values))
            return DeviceInfoMonitor.buildBatteryInfo(snap, values.temperature, values.currentNow, values.voltageNow)
        }
        val complete = "POWER_SUPPLY_TEMP=-35\nPOWER_SUPPLY_CURRENT_NOW=-1000000\nPOWER_SUPPLY_VOLTAGE_NOW=4200000"
        assertEquals("4.20W\n-3.5℃", read(complete))
        assertEquals("-3.5℃", read(complete + "\nPOWER_SUPPLY_CURRENT_NOW=bad"))
        assertEquals("", read(""))
        assertEquals("4.20W\n-3.5℃", read(complete))
    }
}
