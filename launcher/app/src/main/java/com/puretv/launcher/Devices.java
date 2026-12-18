package com.puretv.launcher;

import android.os.Build;

import java.util.Locale;

/** What kind of TV we are running on. */
public final class Devices {
    private Devices() {}

    /**
     * True on Amazon Fire TV sticks and TVs (manufacturer "Amazon", models
     * all "AFT*"). There the TV's own settings live inside the launcher
     * package, so the app pre-arms the watcher and offers Fire TV settings
     * entries. On other Android TVs - Mi Box and friends - settings are a
     * normal package, so those entries would only confuse.
     */
    public static boolean isFireTv() {
        if ("Amazon".equalsIgnoreCase(Build.MANUFACTURER)) return true;
        String model = Build.MODEL;
        return model != null && model.toUpperCase(Locale.US).startsWith("AFT");
    }
}
