package com.android.server.policy;

import android.os.PowerManager;
import android.view.KeyEvent;

public class MiuiPhoneWindowManager extends BaseMiuiPhoneWindowManager {
    public PowerManager mPowerManager;
    public PowerManager.WakeLock mBroadcastWakeLock;

    public int interceptKeyBeforeQueueing(KeyEvent event, int flags) {
        return 17;
    }
}
