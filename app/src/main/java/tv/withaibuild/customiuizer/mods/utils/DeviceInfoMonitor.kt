package tv.withaibuild.customiuizer.mods.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.PowerManager
import android.os.SystemClock
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.io.FileInputStream
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.SystemUIStatusBarHooks
import tv.withaibuild.customiuizer.mods.utils.DeviceInfoSysfsParser.MISSING
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.utils.PrefMap

/**
 * Owns the status-bar device-info ticker. UI slot creation remains in the A13 status-bar hook;
 * this controller only owns scheduling, sysfs reads, and delivery of changed text.
 */
object DeviceInfoMonitor {

    private val DF_1DEC = object : ThreadLocal<DecimalFormat>() {
        override fun initialValue() = DecimalFormat("0.0", DecimalFormatSymbols.getInstance(Locale.getDefault()))
    }
    private val DF_2DEC = object : ThreadLocal<DecimalFormat>() {
        override fun initialValue() = DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.getDefault()))
    }

    private fun format1(value: Float): String = DF_1DEC.get()!!.format(value)
    private fun format2(value: Double): String = DF_2DEC.get()!!.format(value)

    private const val MONITOR_MESSAGE = 200021
    private const val UPDATE_MESSAGE = 100021
    internal const val BASE_DELAY_MS = 2_000L
    internal const val MAX_DELAY_MS = 60_000L
    private const val OBSERVER_KEY = "systemui.deviceInfoMonitor"
    private const val SCREEN_RECEIVER_KEY = "systemui.deviceInfoMonitorScreenReceiver"

    private const val BATTERY_UEVENT_PATH =
        "/sys/class/power_supply/battery/uevent"
    private const val CPU_TEMP_PATH =
        "/sys/devices/virtual/thermal/thermal_zone0/temp"

    private val sysfsReadLock = Any()
    private val batteryReadBuffer =
        ByteArray(DeviceInfoSysfsParser.BATTERY_BUFFER_BYTES)
    private val cpuReadBuffer =
        ByteArray(DeviceInfoSysfsParser.CPU_BUFFER_BYTES)
    private val batteryValues = DeviceInfoSysfsParser.BatteryValues()

    internal data class Snapshot(
        val showBatteryDetail: Boolean = true,
        val showDeviceTemp: Boolean = true,
        val batteryInCharge: Boolean,
        val batteryContentOpt: Int,
        val batteryTempDecimal: Boolean,
        val batteryFixCurrentRatio: Boolean,
        val batteryPositive: Boolean,
        val batterySingleRow: Boolean,
        val batteryReverseOrder: Boolean,
        val batteryHideUnit: Int,
        val deviceTempContentOpt: Int,
        val deviceTempHideUnit: Boolean,
        val deviceTempSingleRow: Boolean,
        val deviceTempReverseOrder: Boolean
    ) {
        val enabled: Boolean
            get() = showBatteryDetail || showDeviceTemp
    }

    internal class LifecycleState {
        var running: Boolean = false
            private set
        var screenOn: Boolean = false
            private set

        fun start(enabled: Boolean, interactive: Boolean): Boolean {
            running = enabled
            screenOn = enabled && interactive
            return screenOn
        }

        fun stop() {
            running = false
            screenOn = false
        }

        fun onScreenOff() {
            screenOn = false
        }

        fun onScreenOn(): Boolean {
            if (!running || screenOn) return false
            screenOn = true
            return true
        }

        fun canSchedule(): Boolean = running && screenOn
    }

    // Keep a missing thermal zone from slowing down valid battery samples, and vice versa.
    internal class ReadBackoff {
        private var retryAt = 0L
        private var delay = BASE_DELAY_MS

        fun reset() {
            retryAt = 0L
            delay = BASE_DELAY_MS
        }

        fun canRead(now: Long) = now >= retryAt

        fun nextDelay(now: Long, needed: Boolean, success: Boolean): Long {
            if (!needed || success) {
                reset()
                return if (needed) BASE_DELAY_MS else MAX_DELAY_MS
            }
            if (canRead(now)) {
                delay = (delay * 2).coerceAtMost(MAX_DELAY_MS)
                retryAt = now + delay
            }
            return (retryAt - now).coerceAtLeast(BASE_DELAY_MS)
        }
    }

    internal fun isCurrentTick(
        activeGeneration: Int,
        currentGeneration: Int,
        tickSnapshot: Snapshot,
        latestSnapshot: Snapshot?,
        canSchedule: Boolean
    ): Boolean {
        return activeGeneration == currentGeneration &&
            tickSnapshot === latestSnapshot &&
            canSchedule
    }

    private class TextState {
        var show = false
        var text = ""
        var dirty = true

        fun reset() {
            show = false
            text = ""
            dirty = true
        }
    }

    private class ChargingStatus(private val status: Field, private val check: Method) {
        fun isCharging(): Boolean {
            return try {
                // The controller populates this field after SystemUI starts.
                val battery = status.get(null) ?: return false
                check.invoke(battery) == true
            } catch (t: Throwable) {
                RuntimeFatality.throwIfFatal(t)
                false
            }
        }

        companion object {
            fun resolve(loader: ClassLoader): ChargingStatus? {
                return try {
                    val utils = XposedHelpers.findClassIfExists("com.android.keyguard.charge.ChargeUtils", loader)
                        ?: return null
                    val status = XposedHelpers.findFieldIfExists(utils, "sBatteryStatus")
                        ?.takeIf { Modifier.isStatic(it.modifiers) } ?: return null
                    val check = XposedHelpers.findMethodExactIfExists(status.type, "isCharging")
                        ?.takeIf { !Modifier.isStatic(it.modifiers) && it.returnType == Boolean::class.javaPrimitiveType }
                        ?: return null
                    ChargingStatus(status, check)
                } catch (t: Throwable) {
                    RuntimeFatality.throwIfFatal(t)
                    null
                }
            }
        }
    }

    private val lock = Any()
    private val lifecycle = LifecycleState()
    private val batteryState = TextState()
    private val tempState = TextState()
    private val batteryRetry = ReadBackoff()
    private val cpuRetry = ReadBackoff()
    private var generation = 0
    private var mainHandler: Handler? = null
    private var backgroundHandler: Handler? = null
    private var snapshot: Snapshot? = null
    private var charging: ChargingStatus? = null

    @JvmStatic
    fun hook(
        lpparam: PackageReadyParam,
        showBatteryDetail: Boolean,
        showDeviceTemp: Boolean,
        addSlots: ((Any) -> Unit)? = null
    ) {
        if (!showBatteryDetail && !showDeviceTemp) return
        val loader = lpparam.classLoader
        val status = lazy { ChargingStatus.resolve(loader) }
        ModuleHelper.hookAllConstructors(
            "com.android.systemui.statusbar.policy.NetworkSpeedController",
            loader,
            object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null || param.isSkipped || param.getArgsCount() < 2) return
                    val context = param.getArg(0) as? Context ?: return
                    val looper = param.getArg(1) as? Looper ?: return
                    if (looper === Looper.getMainLooper() || !looper.thread.isAlive) return
                    val ui = start(context, looper, showBatteryDetail, showDeviceTemp, status) ?: return
                    if (addSlots == null || param.getArgsCount() < 3) return
                    val controller = param.getArg(2) ?: return
                    if (Looper.myLooper() === ui.looper) {
                        addSlots(controller)
                    } else {
                        ui.post {
                            if (synchronized(lock) { mainHandler === ui }) {
                                ModuleHelper.guarded("Attach status bar slots") { addSlots(controller) }
                            }
                        }
                    }
                }
            }
        )
    }

    private fun start(
        context: Context, looper: Looper, battery: Boolean, temperature: Boolean,
        status: Lazy<ChargingStatus?>
    ): Handler? {
        val application = context.applicationContext ?: context
        synchronized(lock) {
            if (backgroundHandler?.looper === looper && lifecycle.running) return mainHandler
            val power = application.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val activeGeneration = generation + 1
            if (!registerScreenReceiverLocked(application, activeGeneration)) return null
            generation = activeGeneration
            cancelUpdatesLocked(replacingController = true)

            mainHandler = object : Handler(Looper.getMainLooper()) {
                override fun handleMessage(msg: Message) {
                    ModuleHelper.guarded("DeviceInfoMonitor.updateHandler") {
                        if (msg.what != UPDATE_MESSAGE) return@guarded
                        val text = msg.obj as? String ?: return@guarded
                        val type = msg.arg1
                        val show = msg.arg2 != 0
                        synchronized(lock) {
                            val state = if (type == 91) batteryState else tempState
                            if (activeGeneration != generation || !lifecycle.canSchedule() ||
                                state.dirty || state.show != show || state.text != text) return@guarded
                        }
                        SystemUIStatusBarHooks.updateDeviceInfoIcon(type, show, text)
                    }
                }
            }

            backgroundHandler = object : Handler(looper) {
                override fun handleMessage(msg: Message) {
                    ModuleHelper.guarded("DeviceInfoMonitor.monitorHandler") {
                        if (msg.what == MONITOR_MESSAGE) runTick(activeGeneration)
                    }
                }
            }

            ModuleHelper.observePreferenceChange(OBSERVER_KEY) { key ->
                val name = key?.removePrefix("pref_key_")
                if (name == null || (battery && name.startsWith("system_statusbar_batterytempandcurrent")) ||
                    (temperature && name.startsWith("system_statusbar_showdevicetemperature"))) {
                    refreshConfiguration(activeGeneration, status)
                }
            }
            // Subscribe before reading either state, so startup cannot miss a screen or preference change.
            val current = readSnapshot(MainModule.mPrefs, battery, temperature)
            configureLocked(current, status)
            val interactive = try {
                power?.isInteractive == true
            } catch (t: Throwable) {
                RuntimeFatality.throwIfFatal(t)
                false
            }
            if (lifecycle.start(current.enabled, interactive) &&
                backgroundHandler?.sendEmptyMessage(MONITOR_MESSAGE) != true) stopLocked()
            return mainHandler
        }
    }

    private fun registerScreenReceiverLocked(context: Context, activeGeneration: Int): Boolean {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                ModuleHelper.guarded("DeviceInfoMonitor.screenReceiver") {
                    synchronized(lock) {
                        if (activeGeneration != generation) return@guarded
                        when (intent.action) {
                            Intent.ACTION_SCREEN_OFF -> {
                                if (!lifecycle.screenOn) return@guarded
                                lifecycle.onScreenOff()
                                // Reject an in-flight read even if the screen wakes before it finishes.
                                snapshot = snapshot?.copy()
                                backgroundHandler?.removeMessages(MONITOR_MESSAGE)
                                if (mainHandler?.hasMessages(UPDATE_MESSAGE) == true) {
                                    mainHandler?.removeMessages(UPDATE_MESSAGE)
                                    batteryState.reset()
                                    tempState.reset()
                                }
                            }
                            Intent.ACTION_SCREEN_ON -> {
                                if (lifecycle.onScreenOn()) {
                                    batteryRetry.reset()
                                    cpuRetry.reset()
                                    backgroundHandler?.removeMessages(MONITOR_MESSAGE)
                                    if (backgroundHandler?.sendEmptyMessage(MONITOR_MESSAGE) != true) stopLocked()
                                }
                            }
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        return ModuleHelper.registerModuleReceiver(
            context, SCREEN_RECEIVER_KEY, receiver, filter, Context.RECEIVER_NOT_EXPORTED
        )
    }

    private fun configureLocked(current: Snapshot, status: Lazy<ChargingStatus?>) {
        snapshot = current
        charging = if (current.showBatteryDetail && current.batteryInCharge) status.value else null
        batteryRetry.reset()
        cpuRetry.reset()
    }

    private fun refreshConfiguration(activeGeneration: Int, status: Lazy<ChargingStatus?>) {
        synchronized(lock) {
            if (activeGeneration != generation) return
            val previous = snapshot ?: return
            val current = readSnapshot(MainModule.mPrefs, previous.showBatteryDetail, previous.showDeviceTemp)
            if (current == previous) return
            cancelUpdatesLocked(replacingController = false)
            configureLocked(current, status)
            if (lifecycle.canSchedule() && backgroundHandler?.sendEmptyMessage(MONITOR_MESSAGE) != true) stopLocked()
        }
    }

    private fun runTick(activeGeneration: Int) {
        val current: Snapshot
        val status: ChargingStatus?
        synchronized(lock) {
            current = snapshot ?: return
            if (!isCurrentTick(activeGeneration, generation, current, snapshot, lifecycle.canSchedule())) return
            status = charging
        }

        val delay = try {
            sampleAndPublish(activeGeneration, current, status)
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            MAX_DELAY_MS
        }

        synchronized(lock) {
            if (!isCurrentTick(activeGeneration, generation, current, snapshot, lifecycle.canSchedule())) return
            // Without the charging API only a settings change can enable the battery-only display.
            if (current.batteryInCharge && status == null && !current.showDeviceTemp) return
            backgroundHandler?.removeMessages(MONITOR_MESSAGE)
            if (backgroundHandler?.sendEmptyMessageDelayed(MONITOR_MESSAGE, delay) != true) stopLocked()
        }
    }

    private fun sampleAndPublish(activeGeneration: Int, current: Snapshot, status: ChargingStatus?): Long {
        val checkCharge = current.showBatteryDetail && current.batteryInCharge
        val showBattery = current.showBatteryDetail && (!checkCharge || status?.isCharging() == true)
        val tempMode = current.deviceTempContentOpt
        val needBatteryTemp = current.showDeviceTemp && tempMode != 3
        val needCpuTemp = current.showDeviceTemp && tempMode != 2
        val needBatteryUevent = showBattery || needBatteryTemp
        val now = SystemClock.uptimeMillis()
        val readBattery: Boolean
        val readCpu: Boolean
        synchronized(lock) {
            if (!isCurrentTick(activeGeneration, generation, current, snapshot, lifecycle.canSchedule())) return MAX_DELAY_MS
            readBattery = needBatteryUevent && batteryRetry.canRead(now)
            readCpu = needCpuTemp && cpuRetry.canRead(now)
        }

        var batteryTemperature = MISSING
        var batteryCurrentNow = MISSING
        var batteryVoltageNow = MISSING
        var cpuTemperature = MISSING
        synchronized(sysfsReadLock) {
            if (readBattery) {
                val length = readSysfsFile(BATTERY_UEVENT_PATH, batteryReadBuffer)
                if (DeviceInfoSysfsParser.parseBatteryUevent(batteryReadBuffer, length, batteryValues)) {
                    batteryTemperature = batteryValues.temperature
                    batteryCurrentNow = batteryValues.currentNow
                    batteryVoltageNow = batteryValues.voltageNow
                }
            }
            if (readCpu) {
                val length = readSysfsFile(CPU_TEMP_PATH, cpuReadBuffer)
                cpuTemperature = DeviceInfoSysfsParser.parseCpuTemperature(cpuReadBuffer, length)
            }
        }

        val batteryText = if (showBattery) {
            buildBatteryInfo(current, batteryTemperature, batteryCurrentNow, batteryVoltageNow)
        } else ""
        val tempText = if (current.showDeviceTemp) {
            buildDeviceInfo(current, batteryTemperature, cpuTemperature)
        } else ""

        if (current.showBatteryDetail) publish(activeGeneration, current, 91, batteryText)
        if (current.showDeviceTemp) publish(activeGeneration, current, 92, tempText)

        synchronized(lock) {
            if (!isCurrentTick(activeGeneration, generation, current, snapshot, lifecycle.canSchedule())) return MAX_DELAY_MS
            val usableBattery = batteryText.isNotEmpty() || (needBatteryTemp && batteryTemperature != MISSING)
            val batteryDelay = batteryRetry.nextDelay(now, needBatteryUevent, usableBattery)
            val cpuDelay = cpuRetry.nextDelay(now, needCpuTemp, cpuTemperature != MISSING)
            // Poll for plug-in while waiting. A missing file still keeps its own retry deadline.
            return if (checkCharge && status != null && !showBattery) BASE_DELAY_MS else minOf(batteryDelay, cpuDelay)
        }
    }

    // A new view can attach between two identical samples. Copy the values under the
    // sampler lock and perform all view/dispatcher work after releasing it.
    internal fun currentReading(type: Int): Pair<Boolean, String> = synchronized(lock) {
        val state = if (type == 91) batteryState else tempState
        state.show to state.text
    }

    private fun publish(activeGeneration: Int, current: Snapshot, type: Int, text: String) {
        synchronized(lock) {
            if (!isCurrentTick(activeGeneration, generation, current, snapshot, lifecycle.canSchedule())) return
            val handler = mainHandler ?: return
            val state = if (type == 91) batteryState else tempState
            val show = text.isNotEmpty()
            if (state.dirty || state.show != show || state.text != text) {
                state.dirty = false
                state.show = show
                state.text = text
                handler.obtainMessage(
                    UPDATE_MESSAGE,
                    type,
                    if (show) 1 else 0,
                    text
                ).sendToTarget()
            }
        }
    }

    private fun readSysfsFile(path: String, buffer: ByteArray): Int {
        return try {
            FileInputStream(path).use { input ->
                var offset = 0
                val capacity = buffer.size
                while (offset < capacity) {
                    val read = input.read(buffer, offset, capacity - offset)
                    if (read < 0) return@use offset
                    if (read == 0) return@use -1
                    offset += read
                }
                if (input.read() >= 0) return@use -1
                offset
            }
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            -1
        }
    }

    private fun cancelUpdatesLocked(replacingController: Boolean) {
        backgroundHandler?.removeMessages(MONITOR_MESSAGE)
        // A preference refresh invalidates samples, but the pending slot registration is still needed.
        if (replacingController) mainHandler?.removeCallbacksAndMessages(null)
        else mainHandler?.removeMessages(UPDATE_MESSAGE)
        batteryState.reset()
        tempState.reset()
    }

    private fun stopLocked() {
        generation++
        cancelUpdatesLocked(replacingController = true)
        ModuleHelper.unregisterModuleReceiver(SCREEN_RECEIVER_KEY)
        ModuleHelper.removePreferenceObserver(OBSERVER_KEY, null)
        backgroundHandler = null
        mainHandler = null
        charging = null
        snapshot = null
        lifecycle.stop()
    }

    @JvmStatic
    internal fun readSnapshot(
        prefs: PrefMap<String, Any>,
        showBatteryDetail: Boolean =
            prefs.getBoolean("system_statusbar_batterytempandcurrent"),
        showDeviceTemp: Boolean =
            prefs.getBoolean("system_statusbar_showdevicetemperature")
    ): Snapshot {
        return Snapshot(
            showBatteryDetail = showBatteryDetail,
            showDeviceTemp = showDeviceTemp,
            batteryInCharge =
                prefs.getBoolean("system_statusbar_batterytempandcurrent_incharge"),
            batteryContentOpt =
                prefs.getStringAsInt("system_statusbar_batterytempandcurrent_content", 1),
            batteryTempDecimal =
                prefs.getBoolean("system_statusbar_batterytempandcurrent_temp_decimal"),
            batteryFixCurrentRatio =
                prefs.getBoolean("system_statusbar_batterytempandcurrent_fixcurrentratio"),
            batteryPositive =
                prefs.getBoolean("system_statusbar_batterytempandcurrent_positive"),
            batterySingleRow =
                prefs.getBoolean("system_statusbar_batterytempandcurrent_singlerow"),
            batteryReverseOrder =
                prefs.getBoolean("system_statusbar_batterytempandcurrent_reverseorder"),
            batteryHideUnit =
                prefs.getStringAsInt("system_statusbar_batterytempandcurrent_hideunit", 0),
            deviceTempContentOpt =
                prefs.getStringAsInt("system_statusbar_showdevicetemperature_content", 1),
            deviceTempHideUnit =
                prefs.getBoolean("system_statusbar_showdevicetemperature_hideunit"),
            deviceTempSingleRow =
                prefs.getBoolean("system_statusbar_showdevicetemperature_singlerow"),
            deviceTempReverseOrder =
                prefs.getBoolean("system_statusbar_showdevicetemperature_reverseorder")
        )
    }

    private fun joinReadings(first: String, second: String, reverse: Boolean, singleRow: Boolean): String {
        if (first.isEmpty()) return second
        if (second.isEmpty()) return first
        val separator = if (singleRow) " " else "\n"
        return if (reverse) "$second$separator$first" else "$first$separator$second"
    }

    @JvmStatic
    internal fun buildBatteryInfo(
        current: Snapshot,
        batteryTemperature: Long,
        batteryCurrentNow: Long,
        batteryVoltageNow: Long
    ): String {
        val opt = current.batteryContentOpt.takeIf { it in 1..5 } ?: 1
        val hideTemp = current.batteryHideUnit == 1 || current.batteryHideUnit == 2
        val hideElectrical = current.batteryHideUnit == 1 || current.batteryHideUnit == 3
        val temperature = if ((opt == 1 || opt == 4) && batteryTemperature != MISSING) {
            val value = if (current.batteryTempDecimal || batteryTemperature % 10 != 0L) {
                (batteryTemperature / 10f).toString()
            } else {
                (batteryTemperature / 10).toString()
            }
            if (hideTemp) value else "$value\u2103"
        } else ""
        if (batteryCurrentNow == MISSING) return temperature
        val milliamps = if (current.batteryFixCurrentRatio) {
            -batteryCurrentNow
        } else {
            -Math.round(batteryCurrentNow / 1_000.0)
        }
        val amperage = if (opt == 1 || opt == 3 || opt == 5) {
            val value = if (current.batteryPositive) Math.abs(milliamps) else milliamps
            if (Math.abs(value) >= 1000) {
                format2(value / 1000.0) + if (hideElectrical) "" else "A"
            } else {
                value.toString() + if (hideElectrical) "" else "mA"
            }
        } else ""
        val power = if ((opt == 2 || opt == 4 || opt == 5) && batteryVoltageNow > 0) {
            val watts = Math.abs(batteryVoltageNow / 1_000_000.0 * milliamps) / 1000.0
            format2(watts) + if (hideElectrical) "" else "W"
        } else ""
        return when (opt) {
            2 -> power
            3 -> amperage
            4 -> joinReadings(temperature, power, current.batteryReverseOrder, current.batterySingleRow)
            5 -> joinReadings(amperage, power, current.batteryReverseOrder, current.batterySingleRow)
            else -> joinReadings(temperature, amperage, current.batteryReverseOrder, current.batterySingleRow)
        }
    }

    @JvmStatic
    internal fun buildDeviceInfo(
        current: Snapshot,
        batteryTemperature: Long,
        cpuTemperature: Long
    ): String {
        val unit = if (current.deviceTempHideUnit) "" else "\u2103"
        val battery = if (current.deviceTempContentOpt != 3 && batteryTemperature != MISSING) {
            format1(batteryTemperature / 10f) + unit
        } else ""
        val cpu = if (current.deviceTempContentOpt != 2 && cpuTemperature != MISSING) {
            format1(cpuTemperature / 1000f) + unit
        } else ""
        return joinReadings(battery, cpu, current.deviceTempReverseOrder, current.deviceTempSingleRow)
    }
}
