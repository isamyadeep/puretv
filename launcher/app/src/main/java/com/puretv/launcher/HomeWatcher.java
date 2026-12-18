package com.puretv.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/**
 * The home watcher - PureTV's way of being the home app on a Fire TV Stick.
 *
 * <p>Fire OS protects its own launcher from every adb lever (disable,
 * uninstall --user 0, force-stop, hide, suspend - all refused) and ignores
 * the preferred home activity, so the HOME button always starts the Amazon
 * launcher first. This service watches the usage-event stream, and the moment
 * the Amazon launcher (or any other stock launcher) comes to the front, it
 * starts PureTV over it. The stock launcher is never touched; it is simply
 * covered, in well under a second.
 *
 * <p>It needs Usage Access (android:package_usage_stats), granted from the
 * setup screen or with
 *   adb shell appops set com.puretv.launcher GET_USAGE_STATS allow
 */
public class HomeWatcher extends Service {

    private static final String TAG = "PureTV";
    private static final String CHANNEL = "homewatcher";
    private static final int NOTIFICATION_ID = 41;

    /** How often the usage-event stream is polled (the accessibility
     *  service reacts instantly; this is the fallback). */
    private static final long POLL_MS = 300;

    /**
     * A sighting of the launcher is confirmed before covering. Opening the
     * Fire TV settings makes the launcher's home window flash up first and
     * the settings window appear a moment later; covering instantly would
     * bury the settings launch. Half a second is long enough for the
     * settings window to announce itself, short enough that a HOME press
     * still feels immediate.
     */
    private static final long CONFIRM_MS = 500;

    /** If a settings window shows up this soon after we covered, the cover
     *  was a mistake - reopen the settings screen it interrupted. */
    private static final long UNDO_MS = 2500;

    /** Intent action: cover now, whatever the poll saw. */
    public static final String ACTION_COVER = "com.puretv.launcher.COVER";

    /**
     * The stock launchers that must be covered. The Amazon one is what the
     * HOME button starts on a Fire Stick; the Google ones cover the Mi Box
     * and similar if their stock launcher is ever re-enabled.
     */
    private static final String[] WATCHED = {
            "com.amazon.tv.launcher",
            "com.amazon.firehomestarter",
            "com.google.android.tvlauncher",
            "com.google.android.apps.tv.launcherx",
    };

    private Handler handler;
    private UsageStatsManager usage;
    private long lastEventTime = 0;
    private long coveredAt = 0;
    private boolean firstCheck = true;

    /** Set by HomeActivity - true while PureTV's own screen is in the
     *  foreground. The cover loop trusts this, not usage events, because
     *  Fire OS re-asserts its home stack without emitting another event. */
    public static volatile boolean pureResumed = false;

    /**
     * While the user sits in the Fire TV settings - which on Fire OS is an
     * activity of the launcher package itself - covering must not happen.
     * The accessibility service sees the window class and raises this
     * flag; both the instant and the polled path honour it.
     */
    private static final long SUPPRESS_MS = 30000;
    private static volatile long suppressUntil = 0;

    /**
     * A deliberate stand-down raised by PureTV's own buttons right before
     * they open the TV's settings. The launcher home window always flashes
     * up first when settings opens - while this is active that flash is
     * treated as part of the settings launch, not as a home press. (A real
     * home press within the window is swallowed too; the next press, after
     * the six seconds, covers again.)
     */
    private static final long PRE_ARM_MS = 6000;
    private static volatile long preArmUntil = 0;

    /** The last launcher window class the accessibility service reported,
     *  and when. The polled path trusts this over its own package-only
     *  events, which cannot tell the launcher's home from its settings. */
    private static volatile String lastLauncherClass = "";
    private static volatile long lastLauncherClassAt = 0;

    /** When PureTV last covered, so a settings window arriving right after
     *  a cover can undo it. */
    private static volatile long lastCoveredAt = 0;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        usage = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, buildNotification());
        if (intent != null && ACTION_COVER.equals(intent.getAction())) {
            // The accessibility service saw a stock launcher window; wait a
            // beat for a settings window to identify itself, then cover.
            scheduleConfirm();
            return START_STICKY;
        }
        handler.removeCallbacks(poll);
        handler.postDelayed(poll, POLL_MS);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(poll);
        super.onDestroy();
    }

    public static void start(Context ctx) {
        Intent i = new Intent(ctx, HomeWatcher.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
        } catch (Throwable t) {
            // e.g. background start restrictions right after boot
            Log.w(TAG, "watcher start failed", t);
        }
    }

    /**
     * Two extra covers shortly after boot. During boot Fire OS re-asserts
     * its home stack several times without emitting usage events, so the
     * poll can win the first fight and still find the launcher back on top
     * a few seconds later. These land at +10 s and +25 s, exactly in the
     * gap between the fight window and the no-event watchdog.
     */
    public static void scheduleBootCovers(final Context ctx) {
        android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                ctx.startService(new Intent(ctx, HomeWatcher.class).setAction(ACTION_COVER));
            }
        }, 10000);
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                ctx.startService(new Intent(ctx, HomeWatcher.class).setAction(ACTION_COVER));
            }
        }, 25000);
    }

    /**
     * Called by the accessibility service when one of the watched packages
     * shows a window: cover right now, skipping the poll latency.
     *
     * <p>The class name matters: Fire OS hosts its whole settings UI inside
     * the launcher package (com.amazon.tv.launcher.ui.SettingsActivity), so
     * package alone cannot tell "the user pressed HOME" from "the user
     * opened Settings". Only the launcher's home screens are covered; a
     * settings window stands the watcher down, and any other window while
     * the user is inside settings (subpages, dialogs) keeps it down.
     */
    public static void requestCover(Context ctx, String pkg, String cls) {
        if (!isWatched(pkg)) return;
        {
            long now = System.currentTimeMillis();
            lastLauncherClass = cls == null ? "" : cls;
            lastLauncherClassAt = now;
            Log.i(TAG, "launcher window: " + cls);
            if (isSettingsClass(cls)) {
                suppress(now);
                maybeUndoCover(ctx, pkg, cls, now);
                return;
            }
            if (isHomeClass(cls)) {
                if (now < preArmUntil) {
                    // The settings launch we pre-armed: its home flash is
                    // not a home press, and on Fire OS the settings render
                    // inside that very home window - stay stood down.
                    Log.i(TAG, "pre-armed - home flash is the settings launch");
                    return;
                }
                suppressUntil = 0;          // a real home screen: resume work
            } else if (now < suppressUntil) {
                suppress(now);              // settings subpage or dialog
                return;
            }
            try {
                ctx.startService(new Intent(ctx, HomeWatcher.class)
                        .setAction(ACTION_COVER));
            } catch (Throwable t) {
                Log.w(TAG, "cover request failed", t);
            }
            return;
        }
    }

    /**
     * We covered and a settings window has now appeared: our cover raced
     * the settings launch and won. Reopen the exact screen it interrupted.
     */
    private static void maybeUndoCover(Context ctx, String pkg, String cls, long now) {
        if (now - lastCoveredAt > UNDO_MS) return;
        Log.i(TAG, "undoing a cover that raced the settings launch");
        try {
            Intent reopen = new Intent();
            reopen.setComponent(new android.content.ComponentName(pkg, cls));
            reopen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(reopen);
        } catch (Throwable t) {
            Log.w(TAG, "could not reopen the settings screen", t);
        }
    }

    /**
     * Stand the watcher down for a while. Called when a settings window is
     * seen, and by PureTV's own settings buttons before they open the TV's
     * settings, so the cover can never bury what they just launched.
     */
    public static void suppressCover() {
        long now = System.currentTimeMillis();
        suppress(now);
        preArmUntil = now + PRE_ARM_MS;
    }

    private static void suppress(long now) {
        suppressUntil = now + SUPPRESS_MS;
        Log.i(TAG, "launcher settings active - covering suppressed");
    }

    /** Is this one of the packages the watcher covers? */
    private static boolean isWatched(String pkg) {
        for (String w : WATCHED) {
            if (w.equals(pkg)) return true;
        }
        return false;
    }

    /** Fire OS settings screens all have "Settings" in the activity class. */
    private static boolean isSettingsClass(String cls) {
        return cls != null && cls.toLowerCase().contains("settings");
    }

    /** The launcher home activities: HomeActivity, HomeActivity_vNext, ... */
    private static boolean isHomeClass(String cls) {
        return cls != null && cls.toLowerCase().contains("homeactivity");
    }

    public static void stop(Context ctx) {
        ctx.stopService(new Intent(ctx, HomeWatcher.class));
    }

    /** Is this service running? Cheap and good enough for a settings row. */
    public static boolean running(Context ctx) {
        android.app.ActivityManager am =
                (android.app.ActivityManager) ctx.getSystemService(ACTIVITY_SERVICE);
        if (am == null) return false;
        for (android.app.ActivityManager.RunningServiceInfo s : am.getRunningServices(200)) {
            if (HomeWatcher.class.getName().equals(s.service.getClassName())) return true;
        }
        return false;
    }

    /** Does the app hold Usage Access? */
    public static boolean hasUsageAccess(Context ctx) {
        android.app.AppOpsManager ops =
                (android.app.AppOpsManager) ctx.getSystemService(APP_OPS_SERVICE);
        int mode = ops.checkOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), ctx.getPackageName());
        return mode == android.app.AppOpsManager.MODE_ALLOWED;
    }

    /**
     * The no-event watchdog, run by every poll pass. Pressing HOME while
     * already on the launcher home is a no-op that emits nothing, and
     * backing out of the in-window settings produces no event either (same
     * package, same window) - the stream can fall silent with the stock
     * launcher out front and the watcher would never know. So: if a watched
     * launcher was the last thing to come to the foreground, nothing has
     * happened for 30 s, PureTV is not up and the settings stand-down is
     * over, cover. A genuine settings subpage (settings.v2) or any app
     * foregrounds in its own name and keeps this quiet, however long the
     * user stays.
     */
    private void watchdog(long now) {
        if (pureResumed) return;
        if (lastFgPackage == null || !isWatched(lastFgPackage)) return;
        if (lastFgAt <= 0 || now - lastFgAt < 30000) return;
        if (now < suppressUntil) return;
        if (now - lastCoveredAt < 10000) return;
        Log.i(TAG, "no events with the launcher out front - covering");
        cover();
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            try {
                check();
            } catch (Throwable t) {
                Log.w(TAG, "watcher poll failed", t);
            }
            handler.postDelayed(this, POLL_MS);
        }
    };

    private void check() {
        if (usage == null) return;

        long now = System.currentTimeMillis();
        // The first check after the service starts also looks back over the
        // last half minute, so a TV that has just booted straight into the
        // stock launcher is covered without waiting for a keypress.
        long back = firstCheck ? 30000 : 4000;
        firstCheck = false;
        long from = Math.max(lastEventTime - 250, now - back);
        UsageEvents events = usage.queryEvents(from, now);
        if (events == null) {
            Log.w(TAG, "queryEvents returned null");
            return;
        }

        UsageEvents.Event e = new UsageEvents.Event();
        String topPackage = null;
        long fgAt = 0;
        // Only react to events not seen in a previous pass. The query
        // window deliberately overlaps the last pass (events can flush
        // late), but re-reading an old launcher event must not re-trigger
        // a cover - that is what used to bury the Fire TV settings a few
        // seconds after it opened.
        long seenBefore = lastEventTime;
        while (events.hasNextEvent()) {
            events.getNextEvent(e);
            lastEventTime = Math.max(lastEventTime, e.getTimeStamp());
            // 1 = MOVE_TO_FOREGROUND, 2 = MOVE_TO_BACKGROUND on API 28
            if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND
                    && e.getTimeStamp() > seenBefore) {
                topPackage = e.getPackageName();
                fgAt = e.getTimeStamp();
            }
        }

        if (topPackage != null) {
            lastFgPackage = topPackage;
            lastFgAt = fgAt;
            if (!topPackage.equals(lastLogged)) {
                Log.i(TAG, "foreground: " + topPackage);
                lastLogged = topPackage;
            }
        }

        // Runs every pass, new events or not (see watchdog).
        watchdog(System.currentTimeMillis());

        if (topPackage == null || getPackageName().equals(topPackage)) return;
        if (System.currentTimeMillis() < suppressUntil) return;
        boolean watched = isWatched(topPackage);
        if (!watched) return;

        // The usage stream only knows the package. If the accessibility
        // service has recently seen the launcher's window, trust its class:
        // home -> head for a confirmed cover, settings -> stand down.
        String cls = lastLauncherClass;
        long clsAge = System.currentTimeMillis() - lastLauncherClassAt;
        if (clsAge < 3000 && !cls.isEmpty()) {
            if (isSettingsClass(cls)) {
                suppress(System.currentTimeMillis());
                return;
            }
            scheduleConfirm();
            return;
        }

        // No accessibility sighting (service off, or the window is still
        // being created): wait a beat so a settings screen that is opening
        // right now can identify itself before we cover.
        scheduleConfirm();
    }

    /** Cover after a short confirmation window. */
    private void scheduleConfirm() {
        handler.removeCallbacks(confirmCover);
        handler.postDelayed(confirmCover, CONFIRM_MS);
    }

    private final Runnable confirmCover = new Runnable() {
        @Override
        public void run() {
            if (System.currentTimeMillis() < suppressUntil) {
                Log.i(TAG, "cover confirmed - but suppressed (settings)");
                return;
            }
            if (pureResumed) return;
            cover();
        }
    };

    private String lastLogged = "";
    private volatile String lastFgPackage = null;
    private volatile long lastFgAt = 0;

    /** Start PureTV over the stock launcher. */
    private void cover() {
        // If PureTV was just started, the launcher may have taken the front
        // again for a moment - do not fight it more than once a second.
        if (System.currentTimeMillis() - coveredAt < 1000) return;
        if (System.currentTimeMillis() < suppressUntil) return;
        // PureTV is already the foreground: nothing to cover.
        if (pureResumed) return;

        // Last look before covering: if the top task we can see is one of the
        // watched launchers showing a settings screen, stand down. This is
        // the guard for the polled path when the accessibility service is
        // off; it stays silent when the system hides other apps' tasks.
        try {
            android.app.ActivityManager am =
                    (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am != null) {
                for (android.app.ActivityManager.RunningTaskInfo t : am.getRunningTasks(1)) {
                    if (t.topActivity != null) {
                        String p = t.topActivity.getPackageName();
                        String c = t.topActivity.getClassName();
                        for (String w : WATCHED) {
                            if (w.equals(p) && isSettingsClass(c)) {
                                suppress(System.currentTimeMillis());
                                Log.i(TAG, "top task is launcher settings - not covering");
                                return;
                            }
                        }
                    }
                    break;
                }
            }
        } catch (Throwable t) {
            // best effort only
        }

        coveredAt = System.currentTimeMillis();
        lastCoveredAt = coveredAt;

        // Present ourselves as a home activity: Fire OS keeps its launcher
        // in the home stack and re-asserts it over anything launched into a
        // normal stack, so the HOME categories matter as much as the flags.
        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        home.addCategory(Intent.CATEGORY_DEFAULT);
        home.setComponent(new android.content.ComponentName(this, HomeActivity.class));
        home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        try {
            startActivity(home);
            Log.i(TAG, "covered the stock launcher");
        } catch (Throwable t) {
            Log.w(TAG, "cover failed", t);
            return;
        }

        // Fire OS re-asserts its home stack without emitting another usage
        // event, so keep pushing our task to the front until HomeActivity
        // itself confirms it is resumed. The first push is immediate.
        handler.postDelayed(new Runnable() {
            int attempts = 0;

            @Override
            public void run() {
                if (pureResumed || attempts >= 20) return;
                // The settings undo may have fired mid-fight: stand down.
                if (System.currentTimeMillis() < suppressUntil) return;
                attempts++;
                moveToFront();
                handler.postDelayed(this, 300);
            }
        }, 100);
    }

    /** Bring the PureTV task back to the front. */
    private void moveToFront() {
        try {
            android.app.ActivityManager am =
                    (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am == null) return;
            for (android.app.ActivityManager.RunningTaskInfo t : am.getRunningTasks(10)) {
                if (t.baseActivity != null
                        && t.baseActivity.getPackageName().equals(getPackageName())) {
                    am.moveTaskToFront(t.id,
                            android.app.ActivityManager.MOVE_TASK_WITH_HOME);
                    Log.i(TAG, "moved our task to front");
                    return;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "moveTaskToFront failed", t);
        }
    }

    private android.app.Notification buildNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL, "Home watcher",
                    android.app.NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                    .createNotificationChannel(ch);
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setContentTitle("PureTV")
                .setContentText("Watching for the home button")
                .setSmallIcon(R.drawable.ic_launcher_puretv)
                .setPriority(Notification.PRIORITY_MIN)
                .setOngoing(true);
        return b.build();
    }
}
