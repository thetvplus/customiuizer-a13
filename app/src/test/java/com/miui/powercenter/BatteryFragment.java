package com.miui.powercenter;

/** Present so D1 can hide BatteryFragment without affecting later features. */
public class BatteryFragment {
    public static class NonHandler extends java.lang.ref.WeakReference<Object> {
        public NonHandler() { super(null); }
    }
    // An inherited Handler.handleMessage must never become a process-wide hook.
    public static class UnrelatedHandler extends android.os.Handler {
        public UnrelatedHandler() { super(android.os.Looper.getMainLooper()); }
        public final java.lang.ref.WeakReference<Object> owner = new java.lang.ref.WeakReference<>(null);
    }
    /** ROM-derived handler shape only; no Android rendering simulation. */
    public static class BatteryHandler extends android.os.Handler {
        public BatteryHandler() { super(android.os.Looper.getMainLooper()); }
        public final java.lang.ref.WeakReference<Object> owner = new java.lang.ref.WeakReference<>(null);
        public int calls;
        public RuntimeException failure;
        @Override public void handleMessage(android.os.Message msg) {
            calls++;
            if (failure != null) throw failure;
        }
    }
}
