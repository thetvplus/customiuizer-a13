package android.provider;

import android.content.ContentResolver;

public final class Settings {
    public static final class System {
        // Use -2 as "value missing, fall back to def"
        public static final int MISSING = -2;
        private static int overrideValue = MISSING;
        private static long overrideLong;
        private static Throwable throwOnGetIntForUser = null;

        public static void setOverrideValue(int value) {
            overrideValue = value;
        }

        public static void setOverrideLong(long value) {
            overrideLong = value;
        }

        public static void setThrowOnGetIntForUser(Throwable t) {
            throwOnGetIntForUser = t;
        }

        public static int getIntForUser(ContentResolver resolver, String name, int def, int user) {
            if (throwOnGetIntForUser != null) {
                Throwable t = throwOnGetIntForUser;
                throwOnGetIntForUser = null;
                if (t instanceof RuntimeException) throw (RuntimeException) t;
                if (t instanceof Error) throw (Error) t;
                throw new RuntimeException(t);
            }
            if (overrideValue == MISSING) return def;
            return overrideValue;
        }

        public static long getLong(ContentResolver resolver, String name, long def) {
            return overrideLong;
        }

        public static boolean putLong(ContentResolver resolver, String name, long value) {
            return true;
        }

        public static boolean putInt(ContentResolver resolver, String name, int value) {
            return true;
        }
    }
}
