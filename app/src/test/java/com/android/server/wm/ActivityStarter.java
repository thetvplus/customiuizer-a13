package com.android.server.wm;

/**
 * Test stub for ActivityStarter used by OpenAppInFreeForm hook tests.
 */
public class ActivityStarter {
    public Object mService;

    public static final class Request {
        public android.content.Intent intent;
        public String callingPackage;
        public Object activityOptions;
    }

    public int executeRequest(Request request) { return 0; }

    public void executeRequest(int code, Object request) {}

    public void setActivityOptions(Object options) {}
}
