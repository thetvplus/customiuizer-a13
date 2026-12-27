package com.android.systemui.statusbar.phone

import android.content.Context
import android.media.AudioManager

open class PhoneStatusBarPolicy {
    @JvmField var mMuteVisible = false
    lateinit var mContext: Context
    @JvmField var mHasAlarm = false
    @JvmField val mNextAlarmController = AlarmController()
    class AlarmController {
        @JvmField var mCurrentUserId = 0
    }
    @JvmField val mIconController = Icons()
    @JvmField val mSlotBluetooth = "bt"
    @JvmField val mBluetooth = Bluetooth()

    class Bluetooth {
        var connected = false
        fun isBluetoothConnected() = connected
    }
    @JvmField val mSlotAlarmClock = "alarm_clock"

    fun updateAlarm() {}

    class Icons {
        val events = mutableListOf<Boolean>()
        val bluetooth = mutableListOf<Boolean>()
        fun setIconVisibility(slot: String, visible: Boolean) {
            if (slot == "alarm_clock") events += visible
            if (slot == "bt") bluetooth += visible
        }
    }
}

class MiuiPhoneStatusBarPolicy : PhoneStatusBarPolicy() {
    @JvmField val miuiDripLeftStatusBarIconController = Icons()

    fun onMiuiAlarmChanged() {
        mIconController.setIconVisibility(mSlotAlarmClock, mHasAlarm)
        miuiDripLeftStatusBarIconController.setIconVisibility(mSlotAlarmClock, mHasAlarm)
    }

    fun updateBluetooth() { mIconController.setIconVisibility(mSlotBluetooth, true) }

    fun updateVolumeZen() {
        mMuteVisible = ringerMode == AudioManager.RINGER_MODE_SILENT ||
            ringerMode == AudioManager.RINGER_MODE_VIBRATE
    }

    var ringerMode = AudioManager.RINGER_MODE_NORMAL
}
