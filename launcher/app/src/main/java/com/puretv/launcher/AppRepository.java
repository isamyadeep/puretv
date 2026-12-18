package com.puretv.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds the list of launchable apps and applies the user's saved ordering.
 *
 * <p>Apps are queried from both LEANBACK_LAUNCHER and LAUNCHER so that plain
 * Android apps (e.g. MX Player, Termux) show up on this TV too.
 */
public class AppRepository {

    private static final String TAG = "PureTV";

    private final Context ctx;
    private final PackageManager pm;
    private final OrderStore store;

    public AppRepository(Context ctx, OrderStore store) {
        this.ctx = ctx.getApplicationContext();
        this.pm = this.ctx.getPackageManager();
        this.store = store;
    }

    /** All launchable apps, ordered by the user's preference then alphabetically. */
    public List<AppEntry> load() {
        // package name -> preferred launch activity
        Map<String, ActivityInfo> best = new LinkedHashMap<>();
        Set<String> leanbackPkgs = new HashSet<>();

        collect(best, leanbackPkgs, true);
        collect(best, leanbackPkgs, false);

        Set<String> hidden = new HashSet<>();

        List<AppEntry> entries = new ArrayList<>();
        for (Map.Entry<String, ActivityInfo> e : best.entrySet()) {
            if (e.getKey().equals(ctx.getPackageName())) continue;   // never list ourselves
            ActivityInfo ai = e.getValue();
            ApplicationInfo appInfo = ai.applicationInfo;
            if (appInfo == null) continue;
            CharSequence lbl = ai.loadLabel(pm);
            String label = lbl != null ? lbl.toString() : e.getKey();
            Drawable icon = null;
            try {
                icon = ai.loadIcon(pm);
            } catch (Throwable t) {
                Log.w(TAG, "no icon for " + e.getKey());
            }
            if (icon == null) continue;
            entries.add(new AppEntry(e.getKey(), label, icon, ai, appInfo, pm));
        }

        // Apply the user's saved order: known packages first, in saved sequence,
        // then anything new, alphabetically.
        final List<String> saved = AppRepository.split(store.getOrder());
        Collections.sort(entries, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                int ia = saved.indexOf(a.packageName);
                int ib = saved.indexOf(b.packageName);
                if (ia < 0) ia = Integer.MAX_VALUE;
                if (ib < 0) ib = Integer.MAX_VALUE;
                if (ia != ib) return Integer.compare(ia, ib);
                return a.label.compareToIgnoreCase(b.label);
            }
        });

        return entries;
    }

    private void collect(Map<String, ActivityInfo> best, Set<String> leanbackPkgs, boolean leanback) {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        if (leanback) {
            intent.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        } else {
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
        }

        List<ResolveInfo> list;
        try {
            list = pm.queryIntentActivities(intent, 0);
        } catch (Throwable t) {
            return;
        }
        if (list == null) return;

        for (ResolveInfo ri : list) {
            ActivityInfo ai = ri.activityInfo;
            if (ai == null) continue;
            String pkg = ai.packageName;
            if (leanback) leanbackPkgs.add(pkg);

            ActivityInfo existing = best.get(pkg);
            if (existing == null) {
                best.put(pkg, ai);
            } else if (leanbackPkgs.contains(pkg) && !leanback) {
                // keep the LEANBACK activity when both categories match
                continue;
            } else if (leanback) {
                best.put(pkg, ai);
            }
        }
    }

    static List<String> split(String csv) {
        List<String> out = new ArrayList<>();
        if (csv == null) return out;
        for (String s : csv.split(",")) {
            s = s.trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    static String join(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(list.get(i));
        }
        return sb.toString();
    }
}
