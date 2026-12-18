package com.puretv.launcher;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.provider.Settings;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * The control center: quick jumps into the TV's own settings, in the same
 * panel the rest of the app's dialogs use. Opened by holding the gear.
 */
public final class ControlCenter {

    private ControlCenter() {
    }

    public static void show(final Activity activity) {
        final List<String> labels = new ArrayList<>();
        final List<Intent> targets = new ArrayList<>();

        // PureTV's own settings come first: they are what this panel is mostly
        // opened for. The rest are jumps into the TV's own screens.
        add(labels, targets, "PureTV settings",
                new Intent(activity, SettingsActivity.class));
        add(labels, targets, "Wi-Fi", new Intent(Settings.ACTION_WIFI_SETTINGS));
        add(labels, targets, "Display", new Intent(Settings.ACTION_DISPLAY_SETTINGS));
        add(labels, targets, "Sound", new Intent(Settings.ACTION_SOUND_SETTINGS));
        add(labels, targets, "Date and time", new Intent(Settings.ACTION_DATE_SETTINGS));

        PureTVDialog.singleChoice(activity, "Control Center", null,
                labels.toArray(new String[0]), -1, new PureTVDialog.OnAccept() {
                    @Override
                    public void onAccept(PureTVDialog dlg) {
                        int which = dlg.selected();
                        if (which < 0 || which >= targets.size()) return;
                        Intent intent = targets.get(which);

                        // Tell the watcher to stand down first, so it cannot
                        // bury the screen we are about to launch - on Fire OS
                        // these panels all live inside the launcher package.
                        if (intent.getAction() != null
                                && intent.getAction().startsWith("android.settings.")) {
                            HomeWatcher.suppressCover();
                        }
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        try {
                            activity.startActivity(intent);
                        } catch (ActivityNotFoundException e) {
                            Toast.makeText(activity, "Not available on this TV",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                }).show();
    }

    private static void add(List<String> labels, List<Intent> targets,
            String label, Intent intent) {
        labels.add(label);
        targets.add(intent);
    }
}
