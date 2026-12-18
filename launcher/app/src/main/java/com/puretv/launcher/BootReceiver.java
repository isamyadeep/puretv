package com.puretv.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Starts the home watcher when the TV boots, when the user unlocks, and
 * after PureTV itself is updated - the three moments a foreground service
 * can be started without tripping background-start restrictions.
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String action = intent != null ? intent.getAction() : "";
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                || Intent.ACTION_USER_PRESENT.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            if (SetupActivity.isDone(ctx)) {
                HomeWatcher.start(ctx);
                // Fire OS re-asserts its home stack a few times while boot
                // settles, without emitting usage events. Two extra covers
                // paper over the window the fight loop can miss.
                HomeWatcher.scheduleBootCovers(ctx);
            }
        }
    }
}
