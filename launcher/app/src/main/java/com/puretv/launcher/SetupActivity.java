package com.puretv.launcher;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * First-run setup, in PureTV's own design: the same panel and pill rows as the
 * control center, one screen per decision.
 *
 * <p>The two boxes need different steps, so it opens on a picker. A Fire TV
 * Stick is already running a launcher package the watcher stands down for, and
 * all it needs is Usage Access plus the watcher. A stock Android TV has to be
 * told to use PureTV as its home app first, which is a system dialog, so that
 * flow asks for the home role and then for the same two things.
 */
public class SetupActivity extends Activity {

    private static final String KEY_DONE = "setup_done";
    private static final String EXTRA_PLATFORM = "setup_platform";

    /** Open one flow directly, skipping the picker. */
    public static final int PLATFORM_FIRESTICK = 1;
    public static final int PLATFORM_ANDROID = 2;
    private static final int STEP_CHOICE = 0;
    private static final int STEP_FIRESTICK = 1;
    private static final int STEP_ANDROID = 2;
    private static final int REQ_HOME = 31;

    private int step = STEP_CHOICE;
    /** Rows added on this screen, so the first one gets the heading gap. */
    private int rows;
    /** Launched for one box from settings, so Back leaves instead of re-asking. */
    private boolean flowOnly;
    private PanelRow usageRow, watcherRow, homeRow;
    private final Handler handler = new Handler(Looper.getMainLooper());

    public static boolean isDone(Context ctx) {
        return ctx.getSharedPreferences("puretv", MODE_PRIVATE)
                .getBoolean(KEY_DONE, false);
    }

    static void markDone(Context ctx) {
        ctx.getSharedPreferences("puretv", MODE_PRIVATE)
                .edit().putBoolean(KEY_DONE, true).apply();
    }

    public static void start(Context ctx, int platform) {
        Intent i = new Intent(ctx, SetupActivity.class);
        i.putExtra(EXTRA_PLATFORM, platform);
        ctx.startActivity(i);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int platform = getIntent().getIntExtra(EXTRA_PLATFORM, 0);
        if (platform == PLATFORM_FIRESTICK) {
            step = STEP_FIRESTICK;
            flowOnly = true;
        } else if (platform == PLATFORM_ANDROID) {
            step = STEP_ANDROID;
            flowOnly = true;
        }
        render();
    }

    @Override
    public void onBackPressed() {
        if (!flowOnly && step != STEP_CHOICE) {
            step = STEP_CHOICE;
            render();
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------- screens

    private void render() {
        rows = 0;
        usageRow = null;
        watcherRow = null;
        homeRow = null;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(PanelRow.SCRIM);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setGravity(Gravity.CENTER);
        outer.setPadding(dp(60), dp(28), dp(60), dp(28));
        scroll.addView(outer, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout panel = PanelRow.panel(this);
        LinearLayout.LayoutParams panelLp = new LinearLayout.LayoutParams(
                PanelRow.panelWidth(this), ViewGroup.LayoutParams.WRAP_CONTENT);
        panelLp.gravity = Gravity.CENTER_HORIZONTAL;
        outer.addView(panel, panelLp);

        PanelRow firstFocus;

        if (step == STEP_CHOICE) {
            panel.addView(PanelRow.title(this, "Set up Pure TV"));
            panel.addView(PanelRow.subtitle(this,
                    "Pick the box you are setting up."));

            firstFocus = row(panel, "Set Up Pure TV (Firestick)", null,
                    new Runnable() {
                        @Override
                        public void run() {
                            step = STEP_FIRESTICK;
                            render();
                        }
                    });
            row(panel, "Set Up Pure TV (Android)", null,
                    new Runnable() {
                        @Override
                        public void run() {
                            step = STEP_ANDROID;
                            render();
                        }
                    });

        } else if (step == STEP_FIRESTICK) {
            panel.addView(PanelRow.title(this, "Set Up Pure TV (Firestick)"));
            panel.addView(PanelRow.subtitle(this,
                    "Usage access, then the watcher."));

            usageRow = row(panel, "Usage access", null, new Runnable() {
                @Override
                public void run() {
                    openUsageAccess();
                }
            });
            watcherRow = row(panel, "Home watcher", null, new Runnable() {
                @Override
                public void run() {
                    toggleWatcher();
                }
            });
            firstFocus = usageRow;
            actions(panel);

        } else {
            panel.addView(PanelRow.title(this, "Set Up Pure TV (Android)"));
            panel.addView(PanelRow.subtitle(this,
                    "Home app first, then the watcher."));

            homeRow = row(panel, "Default home app", null, new Runnable() {
                @Override
                public void run() {
                    requestHome();
                }
            });
            usageRow = row(panel, "Usage access", null, new Runnable() {
                @Override
                public void run() {
                    openUsageAccess();
                }
            });
            watcherRow = row(panel, "Home watcher", null, new Runnable() {
                @Override
                public void run() {
                    toggleWatcher();
                }
            });
            firstFocus = homeRow;
            actions(panel);
        }

        setContentView(root);
        refreshRows();

        if (firstFocus != null) {
            final PanelRow target = firstFocus;
            target.post(new Runnable() {
                @Override
                public void run() {
                    target.requestFocus();
                }
            });
        }
    }

    /** Back to the picker, then the way out - the same pair every dialog has. */
    private void actions(LinearLayout panel) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        row.setPadding(0, dp(20), 0, 0);

        TextView back = PanelRow.button(this, "Back", false);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (flowOnly) {
                    finish();
                    return;
                }
                step = STEP_CHOICE;
                render();
            }
        });
        row.addView(back);

        TextView go = PanelRow.button(this, "Open PureTV", true);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                markDone(SetupActivity.this);
                HomeWatcher.start(SetupActivity.this);
                startActivity(new Intent(SetupActivity.this, HomeActivity.class));
                finish();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(10);
        row.addView(go, lp);
        panel.addView(row);
    }

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            if (isFinishing()) return;
            refreshRows();
            handler.postDelayed(this, 800);
        }
    };

    private void refreshRows() {
        boolean access = HomeWatcher.hasUsageAccess(this);
        boolean running = access && HomeWatcher.running(this);
        if (homeRow != null) {
            boolean home = isDefaultHome();
            homeRow.setValue(home ? "PureTV" : "Not set", home);
        }
        if (usageRow != null) {
            usageRow.setValue(access ? "Granted" : "Not granted", access);
        }
        if (watcherRow != null) {
            watcherRow.setValue(running ? "Running" : "Stopped", running);
        }
    }

    // ------------------------------------------------------------- actions

    /** True when the system already resolves the home button to us. */
    private boolean isDefaultHome() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager rm = getSystemService(RoleManager.class);
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                return rm.isRoleHeld(RoleManager.ROLE_HOME);
            }
        }
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = getPackageManager()
                .resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null
                && getPackageName().equals(ri.activityInfo.packageName);
    }

    /**
     * Put up the system's own "use PureTV as your Home app?" dialog. Android 10
     * and up can do exactly that through the home role; older TVs have no role
     * dialog, so they get the Home screen picker instead.
     */
    private void requestHome() {
        HomeWatcher.suppressCover();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager rm = getSystemService(RoleManager.class);
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                if (rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                    Toast.makeText(this, "PureTV is already the home app",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                try {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME),
                            REQ_HOME);
                    return;
                } catch (Throwable ignored) {
                    // Fall through to the settings screens below.
                }
            }
        }
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
            return;
        } catch (Throwable ignored) {
            // Some boxes hide that screen.
        }
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
            return;
        } catch (Throwable ignored) {
            // ...and that one.
        }
        Toast.makeText(this, "Open Settings and pick PureTV as the home app",
                Toast.LENGTH_LONG).show();
    }

    private void openUsageAccess() {
        HomeWatcher.suppressCover();
        try {
            startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        } catch (Throwable t) {
            // Fire TV hides this screen, but adb can grant the same thing:
            Toast.makeText(this,
                    "Not available on this TV. Grant it with:\nadb shell appops set "
                            + getPackageName() + " GET_USAGE_STATS allow",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void toggleWatcher() {
        if (HomeWatcher.running(this)) {
            HomeWatcher.stop(this);
        } else {
            HomeWatcher.start(this);
        }
        handler.postDelayed(refresh, 100);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_HOME) refreshRows();
    }

    // ------------------------------------------------------------- rows

    private PanelRow row(LinearLayout parent, String label, String value, final Runnable onClick) {
        PanelRow r = new PanelRow(this);
        r.setText(label);
        if (value != null) r.setValue(value, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(rows++ == 0 ? PanelRow.HEAD_GAP : PanelRow.ROW_GAP);
        r.setLayoutParams(lp);
        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onClick.run();
            }
        });
        parent.addView(r);
        return r;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(refresh);
    }
}
