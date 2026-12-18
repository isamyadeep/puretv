package com.puretv.launcher;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persists the user's own ordering of the app grid.
 *
 * <p>The grid is a single ordered list rendered six per row, so "the front row"
 * is simply the first six entries of that list. Moving an app to the front row
 * therefore means moving it into the first six positions - nothing is hardcoded.
 */
public class OrderStore {

    private static final String PREFS = "puretv";
    private static final String KEY_ORDER = "app_order";
    private static final String KEY_HIDDEN = "app_hidden";

    private final SharedPreferences prefs;

    public OrderStore(Context ctx) {
        this.prefs = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Comma separated package names, in the user's order. */
    public String getOrder() {
        return prefs.getString(KEY_ORDER, "");
    }

    public void setOrder(String csv) {
        prefs.edit().putString(KEY_ORDER, csv).apply();
    }

    /** Comma separated package names the user chose to hide. */
    public String getHidden() {
        return prefs.getString(KEY_HIDDEN, "");
    }

    public void setHidden(String csv) {
        prefs.edit().putString(KEY_HIDDEN, csv).apply();
    }

    public void save(String orderCsv, String hiddenCsv) {
        prefs.edit()
                .putString(KEY_ORDER, orderCsv)
                .putString(KEY_HIDDEN, hiddenCsv)
                .apply();
    }
}
