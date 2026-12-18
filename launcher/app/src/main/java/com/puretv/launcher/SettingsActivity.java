package com.puretv.launcher;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * PureTV's own settings: five entries, and a panel behind the two that hold
 * more.
 *
 * <p>Every level is the control center's panel, so walking down and back up
 * looks like one surface. Back goes up a level.
 */
public class SettingsActivity extends Activity {

    private static final int LEVEL_ROOT = 0;
    private static final int LEVEL_WALLPAPER = 1;
    private static final int LEVEL_USAGE = 2;

    private int level = LEVEL_ROOT;
    /** Rows added on this level, so the first one gets the heading gap. */
    private int rows;

    private PanelRow watcherRow, usageRow, feedRow, nameRow;
    private PanelRow tmdbRow, omdbRow, langsRow, perLangRow;

    private BackdropStore store;
    private boolean refreshing = false;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new BackdropStore(this);
        render();
    }

    @Override
    public void onBackPressed() {
        if (level != LEVEL_ROOT) {
            level = LEVEL_ROOT;
            render();
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------- screens

    private void render() {
        rows = 0;
        watcherRow = null;
        usageRow = null;
        feedRow = null;
        nameRow = null;
        tmdbRow = null;
        omdbRow = null;
        langsRow = null;
        perLangRow = null;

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

        if (level == LEVEL_WALLPAPER) {
            panel.addView(PanelRow.title(this, "Wallpaper"));
            firstFocus = buildWallpaper(panel);

        } else if (level == LEVEL_USAGE) {
            panel.addView(PanelRow.title(this, "Usage"));
            watcherRow = row(panel, "Home watcher", new Runnable() {
                @Override
                public void run() {
                    if (HomeWatcher.running(SettingsActivity.this)) {
                        HomeWatcher.stop(SettingsActivity.this);
                    } else {
                        HomeWatcher.start(SettingsActivity.this);
                    }
                    refreshRows();
                }
            });
            usageRow = row(panel, "Usage access", new Runnable() {
                @Override
                public void run() {
                    openUsageAccess();
                }
            });
            firstFocus = watcherRow;
            back(panel);

        } else {
            panel.addView(PanelRow.title(this, getString(R.string.pill_puretv_settings)));
            firstFocus = row(panel, "Wallpaper", new Runnable() {
                @Override
                public void run() {
                    level = LEVEL_WALLPAPER;
                    render();
                }
            });
            nameRow = row(panel, "Your name", new Runnable() {
                @Override
                public void run() {
                    showNameDialog();
                }
            });
            row(panel, "Run setup (FireTV)", new Runnable() {
                @Override
                public void run() {
                    SetupActivity.start(SettingsActivity.this,
                            SetupActivity.PLATFORM_FIRESTICK);
                }
            });
            row(panel, "Run setup (Android TV)", new Runnable() {
                @Override
                public void run() {
                    SetupActivity.start(SettingsActivity.this,
                            SetupActivity.PLATFORM_ANDROID);
                }
            });
            usageRow = row(panel, "Usage", new Runnable() {
                @Override
                public void run() {
                    level = LEVEL_USAGE;
                    render();
                }
            });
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

    private PanelRow buildWallpaper(LinearLayout panel) {
        // The keys and the language mix only exist in the TMDB edition; the
        // private build draws its stills from the feed and has neither.
        PanelRow first = null;
        if (PoolSourceFactory.create().wantsUserKeys()) {
            tmdbRow = row(panel, "TMDB API key", new Runnable() {
                @Override
                public void run() {
                    editApiKey("tmdb_key", "TMDB API key");
                }
            });
            omdbRow = row(panel, "OMDb API key", new Runnable() {
                @Override
                public void run() {
                    editApiKey("omdb_key", "OMDb API key");
                }
            });
            langsRow = row(panel, "Wallpaper source language", new Runnable() {
                @Override
                public void run() {
                    pickLanguages();
                }
            });
            perLangRow = row(panel, "Titles per language", new Runnable() {
                @Override
                public void run() {
                    pickPerLanguage();
                }
            });
            first = tmdbRow;
        }

        feedRow = row(panel, "Refresh the pool", new Runnable() {
            @Override
            public void run() {
                refreshPool();
            }
        });
        row(panel, "Prune cached images", new Runnable() {
            @Override
            public void run() {
                final int deleted = store.pruneOld();
                Toast.makeText(SettingsActivity.this,
                        deleted == 0 ? "Nothing to delete" : "Deleted " + deleted,
                        Toast.LENGTH_SHORT).show();
            }
        });
        row(panel, "Clear liked titles", new Runnable() {
            @Override
            public void run() {
                store.clearLiked();
                Toast.makeText(SettingsActivity.this, "Cleared", Toast.LENGTH_SHORT).show();
            }
        });
        row(panel, "Clear disliked titles", new Runnable() {
            @Override
            public void run() {
                store.clearDisliked();
                Toast.makeText(SettingsActivity.this, "Cleared", Toast.LENGTH_SHORT).show();
            }
        });
        if (first == null) first = feedRow;
        back(panel);
        return first;
    }

    /** The one way up, the same secondary the control center carries. */
    private void back(LinearLayout panel) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        row.setPadding(0, dp(20), 0, 0);

        TextView b = PanelRow.button(this, "Back", false);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                level = LEVEL_ROOT;
                render();
            }
        });
        row.addView(b);
        panel.addView(row);
    }

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            if (isFinishing()) return;
            refreshRows();
            handler.postDelayed(this, 1200);
        }
    };

    private void refreshRows() {
        boolean access = HomeWatcher.hasUsageAccess(this);
        boolean running = access && HomeWatcher.running(this);

        if (usageRow != null) {
            // On the root panel this row is a doorway, not a switch, so it
            // reports the watcher's state rather than the permission.
            usageRow.setValue(level == LEVEL_ROOT
                    ? (running ? "Running" : "Stopped")
                    : (access ? "Granted" : "Missing"),
                    level == LEVEL_ROOT ? running : access);
        }
        if (watcherRow != null) watcherRow.setValue(running ? "Running" : "Stopped", running);
        if (feedRow != null) feedRow.setValue(store.poolSize() + " cached", true);
        if (nameRow != null) nameRow.setValue(displayName(), true);

        if (PoolSourceFactory.create().wantsUserKeys()) {
            boolean tmdb = !getSharedPreferences("puretv", MODE_PRIVATE)
                    .getString("tmdb_key", "").isEmpty();
            boolean omdb = !getSharedPreferences("puretv", MODE_PRIVATE)
                    .getString("omdb_key", "").isEmpty();
            if (tmdbRow != null) tmdbRow.setValue(tmdb ? "Saved" : "Not set", tmdb);
            if (omdbRow != null) omdbRow.setValue(omdb ? "Saved" : "Not set", omdb);
            if (langsRow != null) {
                langsRow.setValue(store.poolLanguages().size() + " picked", true);
            }
            if (perLangRow != null) {
                perLangRow.setValue(String.valueOf(store.perLanguage()), true);
            }
        }
    }

    private void openUsageAccess() {
        try {
            HomeWatcher.suppressCover();
            startActivity(new Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS));
        } catch (Throwable t) {
            Toast.makeText(this,
                    "Not available. Grant it with:\nadb shell appops set "
                            + getPackageName() + " GET_USAGE_STATS allow",
                    Toast.LENGTH_LONG).show();
        }
    }

    private String displayName() {
        String n = getSharedPreferences("puretv", MODE_PRIVATE)
                .getString("user_name", "");
        if (n == null || n.isEmpty()) n = getString(R.string.user_name);
        return n;
    }

    /** Edit the greeting name. Focusing the field opens the TV keyboard. */
    private void showNameDialog() {
        PureTVDialog.input(this, "Your name",
                "Shown in the greeting.",
                "Your name",
                getSharedPreferences("puretv", MODE_PRIVATE).getString("user_name", ""),
                "Save", new PureTVDialog.OnAccept() {
                    @Override
                    public void onAccept(PureTVDialog dlg) {
                        getSharedPreferences("puretv", MODE_PRIVATE).edit()
                                .putString("user_name", dlg.value(0)).apply();
                        refreshRows();
                    }
                }).show();
    }

    /** Public edition: enter an API key with the TV keyboard. */
    private void editApiKey(final String prefKey, final String label) {
        PureTVDialog.input(this, label,
                "Typed with the TV keyboard.",
                label,
                getSharedPreferences("puretv", MODE_PRIVATE).getString(prefKey, ""),
                "Save", new PureTVDialog.OnAccept() {
                    @Override
                    public void onAccept(PureTVDialog dlg) {
                        getSharedPreferences("puretv", MODE_PRIVATE).edit()
                                .putString(prefKey, dlg.value(0)).apply();
                        refreshRows();
                    }
                }).show();
    }

    /** Public edition: which languages the wallpaper pool draws from. */
    private void pickLanguages() {
        final String[][] langs = BackdropStore.LANGUAGES;
        final List<String> chosen = store.poolLanguages();
        final boolean[] checked = new boolean[langs.length];
        for (int i = 0; i < langs.length; i++) checked[i] = chosen.contains(langs[i][0]);

        PureTVDialog.multiChoice(this, "Wallpaper source language",
                "Every still comes from one of these.",
                labels(langs), checked, new PureTVDialog.OnAccept() {
                    @Override
                    public void onAccept(PureTVDialog dlg) {
                        boolean[] on = dlg.checked();
                        List<String> picked = new ArrayList<>();
                        for (int i = 0; i < langs.length; i++) {
                            if (on[i]) picked.add(langs[i][0]);
                        }
                        if (picked.isEmpty()) {
                            Toast.makeText(SettingsActivity.this, "Pick at least one",
                                    Toast.LENGTH_SHORT).show();
                            return;
                        }
                        store.setPoolLanguages(picked);
                        refreshRows();
                        Toast.makeText(SettingsActivity.this,
                                "Refresh the pool to apply", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    /** Public edition: how many stills each chosen language may contribute. */
    private void pickPerLanguage() {
        final String[] counts = new String[BackdropStore.POOL_TARGET];
        for (int i = 0; i < counts.length; i++) counts[i] = String.valueOf(i + 1);
        int current = store.perLanguage();
        PureTVDialog.singleChoice(this, "Titles per language",
                "Stills per language, per refresh. Twelve in all, shared out.",
                counts, current - 1, new PureTVDialog.OnAccept() {
                    @Override
                    public void onAccept(PureTVDialog dlg) {
                        store.setPerLanguage(dlg.selected() + 1);
                        refreshRows();
                        Toast.makeText(SettingsActivity.this,
                                "Refresh the pool to apply", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    private static String[] labels(String[][] pairs) {
        String[] out = new String[pairs.length];
        for (int i = 0; i < pairs.length; i++) out[i] = pairs[i][1];
        return out;
    }

    private void refreshPool() {
        if (refreshing) return;
        refreshing = true;
        Toast.makeText(this, "Fetching…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final BackdropStore.Result r = store.fetchPool();
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        refreshing = false;
                        Toast.makeText(SettingsActivity.this,
                                r.ok ? "Added " + r.downloaded + " image(s)"
                                        : "Failed: " + r.error,
                                Toast.LENGTH_SHORT).show();
                        refreshRows();
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------------------- rows

    private PanelRow row(LinearLayout parent, String label, final Runnable onClick) {
        PanelRow r = new PanelRow(this);
        r.setText(label);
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
