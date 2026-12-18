package com.puretv.launcher;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

/**
 * The instant half of the home cover.
 *
 * <p>Usage-events (HomeWatcher) can lag by seconds before Fire OS flushes
 * them, so the accessibility stream does the fast reaction: the moment the
 * stock launcher's window state changes, it asks HomeWatcher to cover -
 * typically in well under half a second. HomeWatcher's usage polling stays
 * as the fallback for the boot case.
 *
 * <p>The service is restricted to the stock launcher packages and cannot
 * read window content - it only hears "that package appeared". Enable once:
 *   adb shell settings put secure enabled_accessibility_services \
 *       com.puretv.launcher/.HomeAccessibility
 *   adb shell settings put secure accessibility_enabled 1
 */
public class HomeAccessibility extends AccessibilityService {

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = event.getPackageName();
        if (pkg == null) return;
        CharSequence cls = event.getClassName();
        HomeWatcher.requestCover(this, pkg.toString(),
                cls == null ? "" : cls.toString());
    }

    @Override
    public void onInterrupt() {
    }
}
