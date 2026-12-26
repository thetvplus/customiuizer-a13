package com.android.server.wm;

/**
 * Service entry points shared by the freeform hook tests.
 */
public class ActivityTaskManagerService {
    public Object mContext;

    public void onSystemReady() {}
    public void launchSmallFreeFormWindow(Object task, android.graphics.Rect bounds, int flags) {}
    public boolean resizeTask(int task, android.graphics.Rect bounds, int flags) { return true; }
}
