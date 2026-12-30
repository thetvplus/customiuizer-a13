package com.android.server.audio

import android.content.ContentResolver
import android.media.IVolumeController
import android.util.SparseIntArray

class AudioService {

    companion object {
        @JvmField
        var mStreamVolumeAlias = IntArray(12) { it }
        @JvmField
        var MAX_STREAM_VOLUME = intArrayOf(5, 7, 15, 7, 7, 15, 7, 15, 7, 15)
    }

    class NotificationState {
        var mode = 0
        var reads = 0
        fun getZenMode(): Int {
            reads++
            return mode
        }
    }

    @JvmField val mNm = NotificationState()
    var mContentResolver: ContentResolver? = null

    fun createStreamStates() {}

    fun updateStreamVolumeAlias(updateTypes: Boolean, caller: String) {}

    fun shouldZenMuteStream(streamType: Int): Boolean = false

    inner class VolumeController {
        @JvmField var mController: IVolumeController? = null
        var calls = 0
        var nativeResult = false
        var nativeFailure: RuntimeException? = null
        var lastArgs: List<Any?> = emptyList()
        var nativeStateUpdated = false

        // Preserve the once-only native decision and its state changes. The ROM's
        // timing/AudioSystem checks are not simulated by this JVM fixture.
        fun suppressAdjustment(streamType: Int, flags: Int, isMuteAdjust: Boolean): Boolean {
            calls++
            lastArgs = listOf(streamType, flags, isMuteAdjust)
            nativeStateUpdated = true
            nativeFailure?.let { throw it }
            return nativeResult
        }
    }

    inner class VolumeStreamState {
        var mStreamType: Int = 0
        var mIndexMap: SparseIntArray = SparseIntArray()

        val requestedDeviceTypes = mutableListOf<Int>()
        val validIndexCalls = mutableListOf<Pair<Int, Int>>()

        var failGetSettingNameForDeviceAt: Int = -1
        var failGetValidIndexAt: Int = -1

        fun getSettingNameForDevice(deviceType: Int): String {
            if (deviceType == failGetSettingNameForDeviceAt) {
                throw RuntimeException("simulated getSettingNameForDevice failure for $deviceType")
            }
            requestedDeviceTypes.add(deviceType)
            return "volume_${mStreamType}_$deviceType"
        }

        fun getValidIndex(index: Int, allowMax: Boolean): Int {
            val deviceType = requestedDeviceTypes.lastOrNull() ?: -1
            if (deviceType == failGetValidIndexAt) {
                throw RuntimeException("simulated getValidIndex failure for $deviceType")
            }
            validIndexCalls.add(deviceType to index)
            return index.coerceIn(0, 100)
        }

        fun readSettings() {}
    }

    fun requestAudioFocus(clientId: String, packageName: String): Int = -1

    fun requestAudioFocus(clientId: String, packageName: String, another: String): Int = -1

    fun requestAudioFocus(
        dispatcher: Any?,
        streamType: Int,
        durationHint: Int,
        focusChange: Int,
        clientId: String,
        callingPackage: String
    ): Int = -1
}
