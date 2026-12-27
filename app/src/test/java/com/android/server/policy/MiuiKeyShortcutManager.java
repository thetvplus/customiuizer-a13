package com.android.server.policy;

/** HyperOS 1 separates the availability check from the configured camera mode. */
public class MiuiKeyShortcutManager {
    public boolean isEnableVolumeDownKeyLaunchCamera() {
        return false;
    }

    public int getVolumeDownKeyLaunchCamera() { return 0; }
}
