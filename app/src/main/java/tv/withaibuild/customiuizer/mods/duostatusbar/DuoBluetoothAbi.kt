package tv.withaibuild.customiuizer.mods.duostatusbar

import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import java.lang.reflect.Field
import java.lang.reflect.Method

/** Bluetooth is independent of the wired-headset policy and the stock signal views. */
internal class DuoBluetoothAbi private constructor(abi: DuoAbi, batteryHints: Boolean) {
    private val bluetooth = abi.cls("statusbar.policy.BluetoothControllerImpl")
    val enabled = abi.field(bluetooth, "mEnabled", Boolean::class.javaPrimitiveType)
    val connection = abi.field(bluetooth, "mConnectionState", Int::class.javaPrimitiveType)
    val audioOnly = abi.field(bluetooth, "mAudioProfileOnly", Boolean::class.javaPrimitiveType)
    val active = abi.field(bluetooth, "mIsActive", Boolean::class.javaPrimitiveType)
    // MIUI 14 refreshes mAudioProfileOnly through updateConnected and mIsActive in updateActive.
    // Hook the writers instead of depending on the device/profile argument order of the callback.
    val connectionChanged = abi.method(bluetooth, "updateConnected")
    val activeChanged = abi.method(bluetooth, "updateActive")
    val battery = if (batteryHints) DuoBluetoothBatteryAbi.resolve(bluetooth) else null

    companion object {
        fun resolve(abi: DuoAbi, batteryHints: Boolean): DuoBluetoothAbi? = try {
            DuoBluetoothAbi(abi, batteryHints)
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            XposedHelpers.log("Duo Bluetooth indicators unavailable: ${t.message}")
            null
        }
    }
}

/** Xiaomi's ten-step hands-free battery is optional and independent of connection indicators. */
internal class DuoBluetoothBatteryAbi private constructor(type: Class<*>) {
    val level: Field = type.getDeclaredField("mBluetoothBattery").apply {
        require(this.type == Int::class.javaPrimitiveType)
        isAccessible = true
    }
    val devices: Field = type.getDeclaredField("mConnectedDevices").apply {
        require(Collection::class.java.isAssignableFrom(this.type))
        isAccessible = true
    }
    val changed: Method = type.getDeclaredMethod("setBluetoothBattery", Int::class.javaPrimitiveType).apply {
        require(returnType == Void.TYPE)
        isAccessible = true
    }
    companion object {
        fun resolve(type: Class<*>): DuoBluetoothBatteryAbi? = try { DuoBluetoothBatteryAbi(type) } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            XposedHelpers.log("Duo Bluetooth battery colors unavailable: ${t.message}")
            null
        }
    }
}
