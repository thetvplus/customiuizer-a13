package com.miui.appmanager.fragment;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import androidx.preference.Preference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Exact AppInfo entry points with an independently assigned Activity owner. */
public class AMAppInformationFragment {
    public PackageInfo mPackageInfo;
    public Activity host;
    public final List<String> addedKeys = new ArrayList<>();
    public final Bundle arguments = new Bundle();
    private final HashMap<String, Row> rows = new HashMap<>();
    private Object screen = new Object();

    public static class Row {
        private final String key;
        public final String value;

        Row(String key, String value) {
            this.key = key;
            this.value = value;
        }

        public String getKey() { return key; }
    }

    public Bundle getArguments() { return arguments; }
    public Object getPreferenceScreen() { return screen; }
    public Row findPreference(CharSequence key) { return rows.get(key.toString()); }

    public void replaceScreen() {
        screen = new Object();
        rows.clear();
    }

    public void addPref(String key, String title, String value) {
        addedKeys.add(key);
        rows.put(key, new Row(key, value));
    }

    public void onCreatePreferences(Bundle state, String rootKey) {}

    public boolean onPreferenceTreeClick(Preference preference) {
        return false;
    }

    public Activity getActivity() {
        return host;
    }

    public static PackageInfo packageInfo(String packageName, String sourceDir, String dataDir) {
        PackageInfo info = new PackageInfo();
        info.packageName = packageName;
        info.versionCode = 1;
        ApplicationInfo app = new ApplicationInfo();
        app.packageName = packageName;
        app.uid = 10000;
        app.targetSdkVersion = 33;
        app.sourceDir = sourceDir;
        app.dataDir = dataDir;
        info.applicationInfo = app;
        return info;
    }
}
