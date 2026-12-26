package android.view;

/** Window fields used by the Toast and volume dialog tests. */
public interface WindowManager extends ViewManager {
    class LayoutParams extends ViewGroup.LayoutParams {
        public static final int TYPE_APPLICATION = 2;
        public static final int TYPE_TOAST = 2005;
        public static final int TYPE_APPLICATION_OVERLAY = 2038;
        public int type;
        public static final int FLAG_NOT_FOCUSABLE = 8;
        public int flags;
        public float dimAmount;
        public long hideTimeoutMilliseconds = -1;

        public LayoutParams() { super(0, 0); }
    }
}
