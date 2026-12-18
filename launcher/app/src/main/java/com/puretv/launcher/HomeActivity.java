package com.puretv.launcher;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.util.Log;
import android.os.Looper;
import android.provider.Settings;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;

public class HomeActivity extends Activity implements AppAdapter.Listener {

    private static final int COLUMNS = 6;
    private static final String PREFS = "puretv";
    private static final String KEY_LAST_FOCUS = "last_focus_pkg";

    /** How often the wallpaper moves on to the next recommendation. */
    private static final long ROTATE_MS = 30000;

    /** How often the real download speed is measured again. */
    private static final long SPEED_INTERVAL = 120000;

    /** The speed probe. Kept small so it does not eat the monthly data allowance. */
    private static final String SPEED_TEST_URL =
            "https://speed.cloudflare.com/__down?bytes=4000000";
    private static final String SPEED_WARMUP_URL =
            "https://speed.cloudflare.com/__down?bytes=20000";

    private RecyclerView grid;
    private GridLayoutManager layoutManager;
    private AppAdapter adapter;

    private ImageView backdropView;
    private TextView greetingView, clockView, dateView, captionView;
    private TextView wifiLabel;
    private ImageView wifiIcon, btnLike, btnDislike;
    private View btnRefresh, btnBin, btnWifi, btnSettings, btnLiveTv, btnPureTv;
    private LinearLayout pillCluster, editBanner, voteRow;
    private View topBar;

    private OrderStore orderStore;
    private BackdropStore backdropStore;

    private final List<AppEntry> entries = new ArrayList<>();
    private final List<AppEntry> hiddenEntries = new ArrayList<>();
    private final List<AppEntry> allEntries = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private boolean editMode = false;
    private int editIndex = -1;
    private boolean refreshing = false;
    private boolean measuringSpeed = false;
    private double measuredMbps = 0;

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            handler.postDelayed(this, 10000);
        }
    };

    /**
     * The wallpaper walks through the downloaded stills on its own, so the
     * screen is never static. Nothing is downloaded here.
     */
    private final Runnable rotate = new Runnable() {
        @Override
        public void run() {
            rotateBackdrop();
            handler.postDelayed(this, ROTATE_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // The first run walks through the two permissions that make PureTV
        // answer the home button on a Fire TV Stick.
        if (!SetupActivity.isDone(this)) {
            startActivity(new Intent(this, SetupActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_home);

        orderStore = new OrderStore(this);
        backdropStore = new BackdropStore(this);

        backdropView = findViewById(R.id.backdrop);
        editBanner = findViewById(R.id.editBanner);

        // The top bar is part of the grid, so its views only exist once the
        // adapter has created that row. onTopBarReady wires it up.

        grid = findViewById(R.id.grid);
        layoutManager = new GridLayoutManager(this, COLUMNS);
        grid.setLayoutManager(layoutManager);
        grid.setHasFixedSize(false);
        grid.setItemAnimator(null);
        grid.setFocusable(true);
        grid.setClipToPadding(false);
        grid.setClipChildren(false);
        ((ViewGroup) grid).setClipChildren(false);

        adapter = new AppAdapter(this);
        grid.setAdapter(adapter);

        // The top bar and the hidden section heading span the whole row.
        layoutManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                int t = adapter.getItemViewType(position);
                return (t == AppAdapter.TYPE_TOPBAR || t == AppAdapter.TYPE_HIDDEN_HEADER)
                        ? COLUMNS : 1;
            }
        });

        // Scrolling takes the whole screen with it: the clock and the pills
        // slide up out of the way instead of staying pinned.
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                float off = Math.min(rv.getPaddingTop(), rv.getScrollY());
                topBar.setTranslationY(-off);
                editBanner.setTranslationY(-off);
            }
        });

    }

    /**
     * The top bar is the first row of the grid, so the adapter creates it.
     * This wires the views up the first time it appears.
     */
    @Override
    public void onTopBarReady(View bar) {
        if (topBar != null) return;      // already wired up

        topBar = bar;
        greetingView = bar.findViewById(R.id.greeting);
        clockView = bar.findViewById(R.id.clock);
        dateView = bar.findViewById(R.id.date);
        captionView = bar.findViewById(R.id.caption);
        wifiLabel = bar.findViewById(R.id.wifiLabel);
        wifiIcon = bar.findViewById(R.id.wifiIcon);
        btnLike = bar.findViewById(R.id.btnLike);
        btnDislike = bar.findViewById(R.id.btnDislike);
        voteRow = bar.findViewById(R.id.voteRow);
        btnRefresh = bar.findViewById(R.id.btnRefresh);
        btnBin = bar.findViewById(R.id.btnBin);
        btnWifi = bar.findViewById(R.id.btnWifi);
        btnSettings = bar.findViewById(R.id.btnSettings);
        btnLiveTv = bar.findViewById(R.id.btnLiveTv);
        btnPureTv = bar.findViewById(R.id.btnPureTv);
        pillCluster = bar.findViewById(R.id.pillCluster);

        applyFonts();
        wireTopBar();
        alignTopBarWithCards();
        updateClock();
        updateWifiChip();
        // The top bar only exists now, so this is the first chance the caption
        // and the vote buttons can be shown.
        showCaption(backdropStore.currentCaption());
    }

    /**
     * Line the top bar up with the app cards.
     *
     * <p>A card is 132dp wide and sits centred in its column, so it is inset
     * from the edge of the grid by a few dp. The top bar gets the same inset,
     * which puts the greeting level with the first card and the Settings pill
     * level with the last one.
     */
    private void alignTopBarWithCards() {
        View content = topBar.findViewById(R.id.topBarContent);
        if (content == null) return;

        float density = getResources().getDisplayMetrics().density;
        int gridWidth = grid.getWidth();
        if (gridWidth <= 0) {            grid.post(new Runnable() {
                @Override
                public void run() {
                    alignTopBarWithCards();
                }
            });
            return;
        }

        // The grid's content width, not its full width - the padding is what
        // the cards sit inside of.
        int contentWidth = grid.getWidth() - grid.getPaddingLeft() - grid.getPaddingRight();
        if (contentWidth <= 0) {
            grid.post(new Runnable() {
                @Override
                public void run() {
                    alignTopBarWithCards();
                }
            });
            return;
        }

        float columnWidth = contentWidth / (float) COLUMNS;
        float cardWidth = 132f * density;
        float inset = Math.max(0f, (columnWidth - cardWidth) / 2f);

        ViewGroup.MarginLayoutParams lp =
                (ViewGroup.MarginLayoutParams) content.getLayoutParams();
        lp.leftMargin = (int) inset;
        lp.rightMargin = (int) inset;
        content.setLayoutParams(lp);
    }

    private void wireTopBar() {
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                nextRecommendation();
            }
        });
        btnBin.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pruneOldImages();
            }
        });
        btnWifi.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openWifiSettings();
            }
        });
        // The sliders open the control center; PureTV's own settings are the
        // last row in it, so there is one way in and one place to look.
        btnPureTv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ControlCenter.show(HomeActivity.this);
            }
        });
        btnSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSettings();
            }
        });
        clockView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDateTimeSettings();
            }
        });
        btnLike.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                keepCurrent();
            }
        });
        btnDislike.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dislikeCurrent();
            }
        });
        // The vote buttons turn solid white when focused, so their icons have
        // to flip to dark to stay visible.
        for (View v : new View[]{btnLike, btnDislike}) {
            v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    tintIcon((ImageView) v, hasFocus ? 0xFF07080C : 0xFFFFFFFF);
                }
            });
        }

        // A focused chip turns solid white, so its label and icon flip to dark.
        // That makes the focused control in the top bar unmistakable.
        View.OnFocusChangeListener pillFocus = new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                tintPill(v, hasFocus);
            }
        };
        for (View v : new View[]{btnRefresh, btnBin, btnWifi, btnLiveTv, btnPureTv, btnSettings}) {
            v.setOnFocusChangeListener(pillFocus);
        }

        // Focus chain: settings <- live tv <- wifi <- clock, and the clock
        // drops down to like -> dislike -> bin -> refresh.
        clockView.setNextFocusLeftId(R.id.btnWifi);
        clockView.setNextFocusRightId(View.NO_ID);
        clockView.setNextFocusDownId(R.id.btnLike);
        btnLike.setNextFocusLeftId(R.id.clock);
        btnLike.setNextFocusRightId(R.id.btnDislike);
        btnDislike.setNextFocusLeftId(R.id.btnLike);
        btnDislike.setNextFocusRightId(R.id.btnBin);
        btnBin.setNextFocusLeftId(R.id.btnDislike);
        btnBin.setNextFocusRightId(R.id.btnRefresh);
        btnRefresh.setNextFocusLeftId(R.id.btnBin);
        btnRefresh.setNextFocusRightId(View.NO_ID);
        btnWifi.setNextFocusLeftId(R.id.clock);
        btnWifi.setNextFocusRightId(R.id.btnLiveTv);
        btnLiveTv.setNextFocusLeftId(R.id.btnWifi);
        btnLiveTv.setNextFocusRightId(R.id.btnPureTv);
        btnPureTv.setNextFocusLeftId(R.id.btnLiveTv);
        btnPureTv.setNextFocusRightId(R.id.btnSettings);
        btnSettings.setNextFocusLeftId(R.id.btnPureTv);
        btnSettings.setNextFocusRightId(View.NO_ID);

        btnLiveTv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(HomeActivity.this, LiveTvActivity.class));
            }
        });

        updateWifiChip();

        requestWifiNamePermission();
    }

    private void tintPill(View chip, boolean focused) {
        int textColor = focused ? 0xFF07080C : 0xFFFFFFFF;
        int iconColor = focused ? 0xFF07080C : 0xFFFFFFFF;

        if (chip == btnRefresh) {
            tintIcon(findViewById(R.id.refreshIcon), iconColor);
        } else if (chip == btnBin) {
            tintIcon(findViewById(R.id.binIcon), iconColor);
        } else if (chip == btnWifi) {
            tintIcon(wifiIcon, iconColor);
            wifiLabel.setTextColor(textColor);
        } else if (chip == btnLiveTv) {
            tintIcon(findViewById(R.id.liveTvIcon), iconColor);
            TextView lv = findViewById(R.id.liveTvLabel);
            if (lv != null) lv.setTextColor(textColor);
        } else if (chip == btnSettings) {
            tintIcon(findViewById(R.id.settingsIcon), iconColor);
            TextView l = findViewById(R.id.settingsLabel);
            if (l != null) l.setTextColor(textColor);
        } else if (chip == btnPureTv) {
            tintIcon(findViewById(R.id.pureTvIcon), iconColor);
        }
    }

    private void tintIcon(ImageView icon, int color) {
        if (icon == null) return;
        icon.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
    }

    /**
     * Android 9 hides the SSID from apps that do not hold a location
     * permission. Ask once, quietly, so the top bar can show the network name.
     */
    private void requestWifiNamePermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        try {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
            }
        } catch (Throwable ignored) {
        }
    }

    private void applyFonts() {
        if (clockView == null) return;
        Typeface thin = Fonts.thin(this);
        Typeface regular = Fonts.regular(this);
        Typeface medium = Fonts.medium(this);

        // The clock is the only place the thin weight is used - it is big enough
        // to stay legible. Everything else uses regular or medium so it can be
        // read from a sofa.
        clockView.setTypeface(thin);
        clockView.setTextSize(44);

        greetingView.setTypeface(regular);
        greetingView.setTextSize(17);
        greetingView.setAlpha(0.9f);

        dateView.setTypeface(regular);
        dateView.setTextSize(16);
        dateView.setAlpha(0.9f);

        captionView.setTypeface(regular);
        captionView.setTextSize(15);
        captionView.setAlpha(0.85f);

        wifiLabel.setTypeface(regular);
        wifiLabel.setTextSize(15);

        TextView editTitle = findViewById(R.id.editTitle);
        TextView editHint = findViewById(R.id.editHint);
        editTitle.setTypeface(medium);
        editTitle.setTextSize(14);
        editHint.setTypeface(regular);
        editHint.setTextSize(14);
        editHint.setAlpha(0.85f);
    }

    // ------------------------------------------------------------------ clock

    private void updateClock() {
        if (clockView == null) return;
        Date now = new Date();
        int hour = now.getHours();
        int h12 = hour % 12;
        if (h12 == 0) h12 = 12;
        String ampm = hour < 12 ? "AM" : "PM";
        clockView.setText(h12 + ":" + new SimpleDateFormat("mm", Locale.US).format(now) + " " + ampm);

        SimpleDateFormat df = new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault());
        dateView.setText(df.format(now));

        greetingView.setText(greeting(hour, now.getMinutes()));
    }

    /**
     * The greeting, with the name appended.
     *
     * <p>The small hours are still night, so the day only starts at 05:30.
     */
    private String greeting(int hour, int minute) {
        String base;
        if (hour < 5 || (hour == 5 && minute < 30)) {
            base = getString(R.string.greeting_night);
        } else if (hour < 12) {
            base = getString(R.string.greeting_morning);
        } else if (hour < 17) {
            base = getString(R.string.greeting_afternoon);
        } else {
            base = getString(R.string.greeting_evening);
        }
        String name = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString("user_name", "");
        if (name == null || name.isEmpty()) name = getString(R.string.user_name);
        if (name.isEmpty()) return base;
        return base + " " + name;
    }


    // ------------------------------------------------------------------ apps

    /**
     * Load the launchable apps and split them into the visible grid and the
     * hidden section.
     *
     * <p>The order is always taken from the saved order first, and anything
     * that is not in it (a newly installed app) keeps its place at the end.
     * That way a new version of the launcher never moves your apps around.
     */
    private void loadApps() {
        allEntries.clear();
        allEntries.addAll(new AppRepository(this, orderStore).load());
        splitApps();
        restoreFocus();
    }

    /** Rebuild the visible and hidden lists from the loaded app list. */
    private void splitApps() {
        Set<String> hidden = new HashSet<>(AppRepository.split(orderStore.getHidden()));

        entries.clear();
        hiddenEntries.clear();
        for (AppEntry e : allEntries) {
            if (hidden.contains(e.packageName)) hiddenEntries.add(e);
            else entries.add(e);
        }
        adapter.setItems(entries, hiddenEntries);
        adapter.setShowHidden(editMode);
    }

    private void restoreFocus() {
        if (entries.isEmpty()) return;
        // The launcher always opens at the top with the first app focused, the
        // way Apple TV does. The last focused tile is remembered for when you
        // come back to it by scrolling.
        grid.scrollToPosition(0);
        focusAppAt(0, 3);
    }

    /**
     * Put the focus on an app tile.
     *
     * <p>The tile may not be laid out yet, so this is retried a few times
     * before giving up. Without it the focus would sit on the clock, which is
     * the first focusable view in the top bar.
     */
    private void focusAppAt(final int index, final int attempts) {
        grid.post(new Runnable() {
            @Override
            public void run() {
                View v = layoutManager.findViewByPosition(index + 1);  // 0 is the top bar
                if (v != null) {
                    v.requestFocus();
                    return;
                }
                if (attempts > 0) {
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            focusAppAt(index, attempts - 1);
                        }
                    }, 120);
                }
            }
        });
    }

    @Override
    public void onAppLaunched(AppEntry entry) {
        if (editMode) {
            // In edit mode, OK hides the app instead of launching it.
            hideApp(entry);
            return;
        }
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        intent.setPackage(entry.packageName);
        intent.setComponent(new ComponentName(entry.packageName, entry.launchActivity.name));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Intent i2 = new Intent(Intent.ACTION_MAIN);
            i2.setComponent(new ComponentName(entry.launchActivity.packageName, entry.launchActivity.name));
            i2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(i2);
            } catch (ActivityNotFoundException e2) {
                Toast.makeText(HomeActivity.this, "Could not open " + entry.label, Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    public void onLongPressed(AppEntry entry) {
        enterEditMode();
    }

    @Override
    public void onFocusChanged(int index, View view) {
        if (!editMode && index >= 0 && index < entries.size()) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(KEY_LAST_FOCUS, entries.get(index).packageName).apply();
        }
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    // ------------------------------------------------------------- edit mode

    private void enterEditMode() {
        if (editMode) return;

        // Work out which tile the user is pointing at. If focus is up in the
        // top bar, fall back to the tile that was last focused.
        View focused = grid.getFocusedChild();
        int pos = RecyclerView.NO_POSITION;
        if (focused != null) {
            pos = grid.getChildAdapterPosition(focused);
        }
        if (pos == RecyclerView.NO_POSITION) {
            pos = adapter.getFocusedIndex();
        }
        if (pos == RecyclerView.NO_POSITION || pos < 0) pos = 0;
        if (entries.isEmpty()) return;

        editMode = true;
        editIndex = pos;
        editBanner.setVisibility(View.VISIBLE);
        // This adds the hidden section to the end of the list, so it can be
        // scrolled to.
        adapter.setShowHidden(true);

        // Pull focus into the grid so the D-pad starts moving the app.
        grid.post(new Runnable() {
            @Override
            public void run() {
                View v = layoutManager.findViewByPosition(editIndex);
                if (v != null) v.requestFocus();
            }
        });
    }

    private void exitEditMode() {
        if (!editMode) return;
        editMode = false;
        editBanner.setVisibility(View.GONE);
        adapter.setShowHidden(false);
        saveOrder();
    }

    /**
     * Save the order the user has arranged.
     *
     * <p>Both the visible apps and the hidden ones are written, in the order
     * they are in, so that hiding an app and bringing it back later does not
     * move anything.
     */
    private void saveOrder() {
        List<String> names = new ArrayList<>();
        for (AppEntry e : entries) names.add(e.packageName);
        for (AppEntry e : hiddenEntries) names.add(e.packageName);
        orderStore.setOrder(AppRepository.join(names));
    }

    /**
     * Hide an app. It leaves the grid and joins the hidden section at the
     * bottom of the list.
     */
    private void hideApp(AppEntry entry) {
        List<String> hidden = new ArrayList<>(AppRepository.split(orderStore.getHidden()));
        if (!hidden.contains(entry.packageName)) hidden.add(entry.packageName);
        orderStore.setHidden(AppRepository.join(hidden));

        int idx = entries.indexOf(entry);
        adapter.hide(entry);
        entries.remove(entry);
        hiddenEntries.add(entry);

        // Keep the focus on the grid.
        final int target = Math.max(0, Math.min(idx, entries.size() - 1));
        grid.post(new Runnable() {
            @Override
            public void run() {
                View v = layoutManager.findViewByPosition(target);
                if (v != null) v.requestFocus();
            }
        });
        saveOrder();
    }

    /**
     * Bring a hidden app back. It leaves the hidden section and joins the
     * grid again, at the end of the visible list.
     */
    private void restoreApp(AppEntry entry) {
        List<String> hidden = new ArrayList<>(AppRepository.split(orderStore.getHidden()));
        hidden.remove(entry.packageName);
        orderStore.setHidden(AppRepository.join(hidden));

        adapter.restore(entry);
        hiddenEntries.remove(entry);
        entries.add(entry);

        // Put the focus back on the app that came back.
        grid.post(new Runnable() {
            @Override
            public void run() {
                View v = layoutManager.findViewByPosition(entries.size() - 1);
                if (v != null) v.requestFocus();
            }
        });
        saveOrder();
    }

    @Override
    public void onRestore(AppEntry entry) {
        restoreApp(entry);
    }

    /**
     * Move the focused tile within the ordered list.
     *
     * <p>Left and right move it by one place in the flat list, so it walks
     * from one row into the next when it reaches the edge. Holding the key
     * down repeats, which is how an app travels from the last row all the way
     * to the front row.
     */
    private void moveInEdit(int delta) {
        if (!editMode) return;
        View focused = grid.getFocusedChild();
        if (focused == null) return;
        int pos = grid.getChildAdapterPosition(focused);
        if (pos == RecyclerView.NO_POSITION) return;
        if (pos >= adapter.visibleCount() + 1) return;   // in the hidden section

        int appPos = pos - 1;          // position 0 is the top bar
        int target = appPos + delta;
        if (target < 0 || target >= entries.size()) return;

        AppEntry moved = entries.remove(appPos);
        entries.add(target, moved);

        // notifyItemMoved keeps the ViewHolder (and therefore the focus) with
        // the app. notifyDataSetChanged would drop the focus and make the
        // launcher look like it restarted.
        adapter.moveVisible(appPos, target);
        editIndex = target;

        // Make sure the moved app is still on screen.
        grid.scrollToPosition(target + 1);

        saveOrder();
    }

    // ------------------------------------------------------------- key handling

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        try {
            return handleKeyEvent(event);
        } catch (Throwable t) {
            // A launcher that dies takes the whole home screen with it, so
            // never let a key handler throw.
            Log.w("PureTV", "key handling failed", t);
            return true;
        }
    }

    private boolean handleKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();

        // Menu / Settings key enters and leaves edit mode.
        if (key == KeyEvent.KEYCODE_MENU || key == KeyEvent.KEYCODE_SETTINGS) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (editMode) exitEditMode();
                else enterEditMode();
            }
            return true;
        }

        if (key == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (editMode) {
                    exitEditMode();
                    return true;
                }
                // Home does nothing at the root.
                return true;
            }
            return true;
        }

        if (event.getAction() != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event);

        boolean gridFocused = grid != null && grid.getFocusedChild() != null;
        boolean topFocused = topBar != null && topBar.findFocus() != null;

        if (editMode && gridFocused) {
            // LEFT and RIGHT move the focused app - but only in the visible
            // section. In the hidden section there is nothing to rearrange,
            // so the keys fall through to the grid's own focus search and
            // simply walk the highlight from one hidden tile to the next.
            boolean inHidden = false;
            if (adapter != null) {
                int pos = grid.getChildAdapterPosition(grid.getFocusedChild());
                inHidden = pos != RecyclerView.NO_POSITION
                        && pos >= adapter.visibleCount() + 1;
            }
            if (!inHidden) {
                switch (key) {
                    case KeyEvent.KEYCODE_DPAD_LEFT:
                        moveInEdit(-1);
                        return true;
                    case KeyEvent.KEYCODE_DPAD_RIGHT:
                        moveInEdit(1);
                        return true;
                }
            }
        }

        if (gridFocused && key == KeyEvent.KEYCODE_DPAD_UP) {
            View focused = grid.getFocusedChild();
            int pos = focused == null ? 0 : grid.getChildAdapterPosition(focused);
            // position 0 is the top bar, so the first row of apps is position 1
            if (pos != RecyclerView.NO_POSITION && pos > 0 && pos <= COLUMNS) {
                // UP from the first row always lands on the settings gear,
                // the rightmost control in the bar.
                grid.smoothScrollToPosition(0);
                btnSettings.requestFocus();
                return true;
            }
        }

        if (topFocused) {
            if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (topBar.findFocus() == clockView) {
                    // Down from the clock goes to the like button.
                    btnLike.requestFocus();
                    return true;
                }
                focusGridFromTop();
                return true;
            }
            // LEFT and RIGHT inside the bar are handled explicitly - the
            // framework's focus search is unreliable here because the grid
            // keeps a stale focused child after scrolling.
            if (key == KeyEvent.KEYCODE_DPAD_LEFT) {
                View f = topBar.findFocus();
                if (f == btnSettings) {
                    btnPureTv.requestFocus();
                    return true;
                }
                if (f == btnPureTv) {
                    btnLiveTv.requestFocus();
                    return true;
                }
                if (f == btnLiveTv) {
                    btnWifi.requestFocus();
                    return true;
                }
                if (f == btnWifi) {
                    clockView.requestFocus();
                    return true;
                }
                if (f == clockView) return true;   // bar edge
            }
            if (key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                View f = topBar.findFocus();
                if (f == clockView) {
                    btnWifi.requestFocus();
                    return true;
                }
                if (f == btnWifi) {
                    btnLiveTv.requestFocus();
                    return true;
                }
                if (f == btnLiveTv) {
                    btnPureTv.requestFocus();
                    return true;
                }
                if (f == btnPureTv) {
                    btnSettings.requestFocus();
                    return true;
                }
                if (f == btnSettings) return true;  // bar edge
            }
        }

        return super.dispatchKeyEvent(event);
    }

    /** Move focus from a pill down into the grid. */
    private void focusGridFromTop() {
        if (entries.isEmpty()) return;
        int pos = adapter.getFocusedIndex();
        if (pos < 0) pos = 0;
        View v = layoutManager.findViewByPosition(pos + 1);   // position 0 is the top bar
        if (v == null) v = layoutManager.findViewByPosition(1);
        if (v != null) v.requestFocus();
    }

    // ------------------------------------------------------------- backdrop

    /**
     * Move the wallpaper on to the next still that is already on disk.
     * Nothing is downloaded.
     */
    private void rotateBackdrop() {
        if (refreshing) return;
        if (backdropStore.poolSize() < 2) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Bitmap bmp = backdropStore.advance();
                if (bmp == null) return;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        showBackdrop(bmp, backdropStore.currentCaption());
                    }
                });
            }
        }).start();
    }

    /**
     * The refresh control updates the whole pool of recommendations. Titles
     * that are already in the pool keep the image they have.
     */
    private void nextRecommendation() {
        if (refreshing) return;
        refreshing = true;
        setRefreshBusy(true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final BackdropStore.Result res;
                final Bitmap bmp;
                try {
                    res = backdropStore.fetchPool();
                    bmp = res.ok ? backdropStore.loadCurrentBitmap() : null;
                } catch (Throwable t) {
                    // An uncaught throw here would take the launcher down with it.
                    Log.w("PureTV", "pool refresh failed", t);
                    return;
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        refreshing = false;
                        setRefreshBusy(false);
                        if (bmp != null) {
                            showBackdrop(bmp, backdropStore.currentCaption());
                            Toast.makeText(HomeActivity.this,
                                    "Pool updated - " + res.downloaded + " new image(s)",
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(HomeActivity.this,
                                    "Could not update: " + (res.error == null ? "unknown" : res.error),
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    /** Download a fresh pool of recommendation stills. */
    private void fetchPoolAsync() {
        refreshing = true;
        setRefreshBusy(true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final BackdropStore.Result res;
                final Bitmap bmp;
                try {
                    res = backdropStore.fetchPool();
                    bmp = res.ok ? backdropStore.loadCurrentBitmap() : null;
                } catch (Throwable t) {
                    Log.w("PureTV", "pool fetch failed", t);
                    return;
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        refreshing = false;
                        setRefreshBusy(false);
                        if (bmp != null) {
                            showBackdrop(bmp, backdropStore.currentCaption());
                        } else {
                            Toast.makeText(HomeActivity.this,
                                    "Recommendations failed: "
                                            + (res.error == null ? "unknown" : res.error),
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    /**
     * Dim the refresh button while it is working.
     *
     * <p>It is deliberately not disabled: a disabled view loses the focus, and
     * the focus would jump to the clock.
     */
    private void setRefreshBusy(boolean busy) {
        if (btnRefresh == null) return;
        btnRefresh.setAlpha(busy ? 0.45f : 1f);
    }

    /**
     * The like button pins the current recommendation - it keeps its place in
     * the pool across every refresh - and moves on to the next one.
     */
    private void keepCurrent() {
        if (refreshing) return;
        BackdropStore.Item item = backdropStore.currentItem();
        if (item != null) {
            backdropStore.addLiked(item.title);
            Toast.makeText(this, "Pinned", Toast.LENGTH_SHORT).show();
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Bitmap bmp = backdropStore.advance();
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (bmp != null) showBackdrop(bmp, backdropStore.currentCaption());
                    }
                });
            }
        }).start();
    }

    /**
     * The dislike button throws the current recommendation away for good and
     * moves on to the next one.
     */
    private void dislikeCurrent() {
        if (refreshing) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Bitmap bmp = backdropStore.removeCurrent();
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (bmp != null) {
                            showBackdrop(bmp, backdropStore.currentCaption());
                            Toast.makeText(HomeActivity.this, "Removed", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(HomeActivity.this,
                                    "No more recommendations left", Toast.LENGTH_SHORT).show();
                            fetchPoolAsync();
                        }
                    }
                });
            }
        }).start();
    }

    /** Delete every cached recommendation still except the one on screen. */
    private void pruneOldImages() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final int deleted = backdropStore.pruneOld();
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(HomeActivity.this,
                                deleted == 0 ? "Nothing to delete"
                                             : "Deleted " + deleted + " older image(s)",
                                Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }

    private void showBackdrop(Bitmap bmp, String caption) {
        if (captionView == null) {
            // The top bar has not been created yet. It will pick the caption up
            // when it appears.
            return;
        }
        if (bmp != null) {
            Bitmap old = (Bitmap) backdropView.getTag();
            backdropView.setImageBitmap(bmp);
            backdropView.setTag(bmp);
            // Release the previous still straight away rather than waiting for
            // a garbage collection. It is 1.8 MB each.
            if (old != null && old != bmp && !old.isRecycled()) {
                old.recycle();
            }
        }
        if (caption != null && !caption.isEmpty()) {
            // The caption stays put. It used to fade away, which made it look
            // like the recommendation had vanished.
            captionView.setText(caption);
            captionView.setVisibility(View.VISIBLE);
            captionView.setAlpha(0.85f);
            voteRow.setVisibility(View.VISIBLE);
        }
    }

    // ------------------------------------------------------------- wifi / settings

    /**
     * The network name and link speed, for example "Shanti Neer · 150 Mbps".
     *
     * <p>From API 27 the framework redacts the SSID unless the caller holds a
     * location permission, so the plain getter can come back as
     * "&lt;unknown ssid&gt;". The copy in the active NetworkInfo extras is used
     * as a fallback, which is not location gated.
     */
    /**
     * Measure the real download speed.
     *
     * <p>The value WifiInfo reports is the negotiated link rate, which on a
     * box like this sits at 150 Mbps whatever the internet can actually
     * deliver. This times a small download instead.
     */
    private void measureSpeed() {
        if (measuringSpeed) return;
        measuringSpeed = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final double mbps = downloadSpeedMbps();
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        measuringSpeed = false;
                        if (mbps > 0) {
                            // Smooth it so the number does not jump around.
                            if (measuredMbps > 0) {
                                measuredMbps = measuredMbps * 0.4 + mbps * 0.6;
                            } else {
                                measuredMbps = mbps;
                            }
                            updateWifiChip();
                        }
                    }
                });
            }
        }).start();
    }

    /** Times a download and returns the megabits per second. */
    private double downloadSpeedMbps() {
        // A warm-up request pays for DNS and the TLS handshake, so the timed
        // request measures the real throughput rather than the setup time.
        fetch(SPEED_WARMUP_URL, true);

        long start = System.currentTimeMillis();
        int bytes = fetch(SPEED_TEST_URL, false);
        long ms = System.currentTimeMillis() - start;

        if (ms <= 0 || bytes <= 0) return 0;
        return (bytes * 8.0) / ms / 1000.0;   // bits per second -> Mbps
    }

    /** Downloads a URL and returns the number of bytes received. */
    private int fetch(String url, boolean discard) {
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            URL u = new URL(url);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", "PureTV/1.0");
            conn.setInstanceFollowRedirects(true);
            conn.setUseCaches(false);

            in = new BufferedInputStream(conn.getInputStream());
            byte[] buf = new byte[32768];
            int total = 0;
            int n;
            while ((n = in.read(buf)) > 0) total += n;
            return discard ? 0 : total;
        } catch (Throwable t) {
            Log.w("PureTV", "speed measurement failed", t);
            return 0;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
            if (conn != null) conn.disconnect();
        }
    }

    /** Update the Wi-Fi chip: label, speed and the bar icon that matches it. */
    private void updateWifiChip() {
        if (wifiLabel == null) return;
        WifiState st = readWifi();
        StringBuilder sb = new StringBuilder();
        sb.append(st.name != null ? st.name : "Wi-Fi");

        double mbps = measuredMbps;
        if (mbps <= 0) mbps = st.mbps;
        if (mbps > 0) {
            sb.append("  ·  ");
            if (mbps < 10) {
                sb.append(String.format(Locale.US, "%.1f", mbps));
            } else {
                sb.append(Math.round(mbps));
            }
            sb.append(" Mbps");
        }
        wifiLabel.setText(sb.toString());

        if (wifiIcon != null) {
            int res;
            if (mbps >= 50) res = R.drawable.ic_wifi_4;
            else if (mbps >= 20) res = R.drawable.ic_wifi_3;
            else if (mbps >= 5) res = R.drawable.ic_wifi_2;
            else if (mbps > 0) res = R.drawable.ic_wifi_1;
            else res = R.drawable.ic_wifi_1;
            wifiIcon.setImageResource(res);
            // re-apply the focus tint, setImageResource clears the colour filter
            View f = topBar.findFocus();
            if (f == btnWifi) {
                tintIcon(wifiIcon, 0xFF07080C);
            } else {
                tintIcon(wifiIcon, 0xFFFFFFFF);
            }
        }
    }

    private static class WifiState {
        String name;
        int mbps;
    }

    private WifiState readWifi() {
        WifiState st = new WifiState();
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            WifiManager wm = (WifiManager) getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                WifiInfo info = wm.getConnectionInfo();
                if (info != null) {
                    String ssid = info.getSSID();
                    if (isRealSsid(ssid)) st.name = ssid.replace("\"", "");
                    st.mbps = info.getLinkSpeed();
                }
            }
            if (st.name == null && cm != null) {
                NetworkInfo ni = cm.getActiveNetworkInfo();
                if (ni != null && ni.getType() == ConnectivityManager.TYPE_WIFI) {
                    String parsed = parseSsid(ni.getExtraInfo());
                    if (parsed != null) st.name = parsed;
                }
            }
        } catch (Throwable ignored) {
        }
        return st;
    }

    private boolean isRealSsid(String ssid) {
        if (ssid == null) return false;
        String s = ssid.replace("\"", "").trim();
        return !s.isEmpty() && !"0x".equals(s) && !"<unknown ssid>".equalsIgnoreCase(s);
    }

    /** Pull the SSID out of the WifiInfo extra string. */
    private String parseSsid(String extra) {
        if (extra == null) return null;
        int i = extra.indexOf("SSID:");
        if (i < 0) return null;
        String rest = extra.substring(i + 5).trim();
        if (rest.startsWith("\"")) {
            int end = rest.indexOf('"', 1);
            if (end > 0) return rest.substring(1, end);
        } else {
            int end = rest.indexOf(',');
            String s = (end > 0 ? rest.substring(0, end) : rest).trim();
            if (!s.isEmpty() && !"null".equals(s)) return s;
        }
        return null;
    }

    private void openWifiSettings() {
        HomeWatcher.suppressCover();
        try {
            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException ignored) {
            }
        }
    }

    /** The gear: the TV's own settings, with our cover stood down first. */
    private void openSettings() {
        HomeWatcher.suppressCover();
        try {
            startActivity(new Intent(Settings.ACTION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException ignored) {
        }
    }

    /** The clock opens the date and time settings. */
    private void openDateTimeSettings() {
        HomeWatcher.suppressCover();
        Intent[] options = {
                new Intent(Settings.ACTION_DATE_SETTINGS),
                new Intent(Settings.ACTION_SETTINGS),
        };
        for (Intent i : options) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            } catch (ActivityNotFoundException ignored) {
            }
        }
    }

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        try {
            onResumeWork();
        } catch (Throwable t) {
            // A launcher that dies takes the home screen with it.
            Log.w("PureTV", "resume failed", t);
        }
    }

    private void onResumeWork() {
        HomeWatcher.pureResumed = true;
        updateClock();
        handler.removeCallbacks(rotate);
        handler.postDelayed(rotate, ROTATE_MS);
        handler.removeCallbacks(clockTick);
        handler.postDelayed(clockTick, 10000);

        // Self-heal: the watcher is what answers the home button on a Fire
        // TV Stick, so it must be running whenever the launcher is up.
        if (SetupActivity.isDone(this) && HomeWatcher.hasUsageAccess(this)
                && !HomeWatcher.running(this)) {
            HomeWatcher.start(this);
        }

        loadApps();

        Bitmap cached = backdropStore.loadCurrentBitmap();
        if (cached != null) {
            backdropView.setImageBitmap(cached);
            showCaption(backdropStore.currentCaption());
        } else if (!refreshing) {
            // First run: pull a pool of recommendations straight away.
            fetchPoolAsync();
        }

        measureSpeed();
        handler.removeCallbacks(speedTick);
        handler.postDelayed(speedTick, SPEED_INTERVAL);
    }

    /** Show the caption under the clock, if there is one. */
    private void showCaption(String cap) {
        if (captionView == null) return;
        if (cap == null || cap.isEmpty()) return;
        captionView.setText(cap);
        captionView.setVisibility(View.VISIBLE);
        if (voteRow != null) voteRow.setVisibility(View.VISIBLE);
    }

    /** Keeps the measured download speed fresh. */
    private final Runnable speedTick = new Runnable() {
        @Override
        public void run() {
            measureSpeed();
            handler.postDelayed(this, SPEED_INTERVAL);
        }
    };

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1) {
            updateWifiChip();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        HomeWatcher.pureResumed = false;
        handler.removeCallbacks(clockTick);
    }
}
