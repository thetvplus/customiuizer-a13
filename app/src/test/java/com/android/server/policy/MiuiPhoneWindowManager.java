package com.android.server.policy;

import android.os.PowerManager;
import android.view.KeyEvent;

public class MiuiPhoneWindowManager extends BaseMiuiPhoneWindowManager {
    public static boolean SUPPORT_POWERFP;
    public int enrollment;
    public int enrollmentQueries;
    public int nativeFingerprintEvents;
    public PowerManager mPowerManager;
    public PowerManager.WakeLock mBroadcastWakeLock;

    protected int hasEnrolledFingerpirntForAuthentication() {
        enrollmentQueries++;
        return enrollment;
    }

    private void processBackFingerprintDpcenterEvent(KeyEvent event, boolean interactive) {
        nativeFingerprintEvents++;
    }

    public int interceptKeyBeforeQueueing(KeyEvent event, int flags) {
        return 17;
    }
}
