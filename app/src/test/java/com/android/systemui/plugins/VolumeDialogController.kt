package com.android.systemui.plugins

interface VolumeDialogController {
    class State(val activeStream: Int)
    class StreamState(var level: Int, var levelMax: Int, val levelMin: Int = 0)
}
