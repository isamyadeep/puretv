package com.puretv.launcher;

import android.content.Context;
import android.graphics.Typeface;
import android.util.Log;

/**
 * Loads the bundled Outfit typeface (SIL Open Font License 1.1).
 *
 * <p>Outfit is published as a single variable font, so the light and thin
 * weights are produced with {@code Typeface.Builder.setFontVariationSettings},
 * which is public API from API 26 onwards. This launcher targets API 28, so
 * that is always available.
 */
public final class Fonts {

    private static final String TAG = "PureTV";
    private static final String ASSET = "fonts/Outfit-Variable.ttf";

    private static final int[] WEIGHTS = {200, 300, 400, 500};
    private static final Typeface[] CACHE = new Typeface[WEIGHTS.length];

    private static Typeface base;

    private Fonts() {
    }

    public static synchronized Typeface base(Context ctx) {
        if (base == null) {
            try {
                base = new Typeface.Builder(ctx.getApplicationContext().getAssets(), ASSET).build();
            } catch (Throwable t) {
                Log.e(TAG, "font load failed, falling back to sans-serif", t);
                base = Typeface.create("sans-serif", Typeface.NORMAL);
            }
        }
        return base;
    }

    /** A weight instance of the variable font. weight is the CSS-style wght axis value. */
    public static Typeface weight(Context ctx, final int weight) {
        int slot = -1;
        for (int i = 0; i < WEIGHTS.length; i++) {
            if (WEIGHTS[i] == weight) slot = i;
        }
        if (slot < 0) slot = 2;

        synchronized (Fonts.class) {
            if (CACHE[slot] != null) return CACHE[slot];
            try {
                Typeface t = new Typeface.Builder(ctx.getApplicationContext().getAssets(), ASSET)
                        // The axis tag has to be quoted, as produced by
                        // FontVariationAxis.toFontVariationSettings().
                        .setFontVariationSettings("'wght' " + weight)
                        .build();
                CACHE[slot] = t;
                return t;
            } catch (Throwable t) {
                Log.w(TAG, "variation settings failed for wght=" + weight, t);
                return base(ctx);
            }
        }
    }

    public static Typeface thin(Context ctx) {
        return weight(ctx, 200);
    }

    public static Typeface light(Context ctx) {
        return weight(ctx, 300);
    }

    public static Typeface regular(Context ctx) {
        return weight(ctx, 400);
    }

    public static Typeface medium(Context ctx) {
        return weight(ctx, 500);
    }
}
