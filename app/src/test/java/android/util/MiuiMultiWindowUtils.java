package android.util;

import android.app.ActivityOptions;
import android.content.Context;

public class MiuiMultiWindowUtils {
    public static ActivityOptions getActivityOptions(Context context, String pkg) {
        return null;
    }

    public static ActivityOptions getActivityOptions(Context context, String pkg, boolean freeform, boolean animation) {
        return freeform ? new ActivityOptions(pkg) : null;
    }


    public static boolean isForceResizeable() {
        return false;
    }

    public static boolean isPkgMainActivityResizeable(Context context, String pkg) {
        return false;
    }
}
