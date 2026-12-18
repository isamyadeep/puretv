package com.puretv.launcher;

import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;

/** One launchable app shown in the PureTV grid. */
public class AppEntry {

    public final String packageName;
    public final String label;
    public final Drawable icon;
    public final ActivityInfo launchActivity;
    public final ApplicationInfo appInfo;
    public final PackageManager pm;

    public AppEntry(String packageName, String label, Drawable icon,
                    ActivityInfo launchActivity, ApplicationInfo appInfo,
                    PackageManager pm) {
        this.packageName = packageName;
        this.label = label;
        this.icon = icon;
        this.launchActivity = launchActivity;
        this.appInfo = appInfo;
        this.pm = pm;
    }

    /** Stable key used when persisting the user's ordering. */
    public String key() {
        return packageName;
    }
}
