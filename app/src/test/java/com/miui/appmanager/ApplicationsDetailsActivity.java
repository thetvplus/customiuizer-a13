package com.miui.appmanager;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

/** Later-feature sentinel for B2B-D1 and OpenByDefault / AppsDisable hooks. */
public class ApplicationsDetailsActivity extends Activity {
    public ApplicationInfo app;
    public PackageInfo info;

    public void onCreate(Bundle savedInstanceState) { super.onCreate(savedInstanceState); }
    public void initView() {}
    public void onClick(View view) {}
    public boolean onCreateOptionsMenu(Menu menu) { return true; }
    public boolean onOptionsItemSelected(MenuItem item) { return false; }
}
