package com.android.server.policy;

import android.content.Context;
import android.os.Handler;

/** Test stub for BaseMiuiPhoneWindowManager reflection targets. */
public class BaseMiuiPhoneWindowManager {
    public Context mContext;
    public Handler mHandler;

    public int shortcuts;
    public int nativePosts;

    public void startedWakingUp(int reason) {
    }

    public void postKeyLongPress(int key, boolean locked) {
        nativePosts++;
    }

    public void removeKeyLongPress(int key) {
    }

    public void markShortcutTriggered() {
        shortcuts++;
    }
}
