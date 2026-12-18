package com.puretv.launcher;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One row of a PureTV panel: a pill holding a label on the left and either a
 * value or a tick on the right. The dialogs, the control center and the
 * settings screen are all built from these.
 *
 * <p>Every colour here is a state list rather than a focus listener. The
 * framework re-applies it whenever a row's state changes, so the highlight
 * cannot be left behind - the bug this replaces was a row that stayed dark
 * after focus came back to the list from a button underneath it. Focused is
 * solid white; a row that is already chosen keeps a light fill of its own,
 * so "where the cursor is" and "what I already picked" never look the same.
 */
public class PanelRow extends LinearLayout {

    /** A row at rest: the same dark chip as a top-bar pill. */
    public static final int FILL = 0xE614161C;
    /** A row that is already chosen, while the cursor is somewhere else. */
    public static final int FILL_ACTIVE = 0x26FFFFFF;
    /** The row the cursor is on; every focusable control fills with this. */
    public static final int FILL_FOCUSED = 0xFFFFFFFF;

    public static final int INK = 0xFFFFFFFF;
    public static final int INK_FOCUSED = 0xFF07080C;
    public static final int INK_DIM = 0x8AFFFFFF;

    private final TextView label;
    private final TextView value;
    private final ImageView tick;

    /**
     * Space between a panel's heading (or its description) and the first row.
     * A dialog gets this from its list's top padding plus the row margin, so
     * panels that add rows straight to the card use the same total.
     */
    public static final int HEAD_GAP = 22;
    /** Space between one row and the next. */
    public static final int ROW_GAP = 8;

    /** The dark card every screen and dialog sits in. */
    public static final int FILL_PANEL = 0xF20A0B10;

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /**
     * How wide a panel is: the same on every screen and in every dialog, so
     * only the height changes with the content.
     */
    public static int panelWidth(Context c) {
        int screenW = c.getResources().getDisplayMetrics().widthPixels;
        return Math.min(screenW - dp(c, 120), dp(c, 640));
    }

    /** An empty panel, ready for a title and rows. */
    public static LinearLayout panel(Context c) {
        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(VERTICAL);
        panel.setPadding(dp(c, 30), dp(c, 28), dp(c, 30), dp(c, 24));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(FILL_PANEL);
        bg.setCornerRadius(dp(c, 24));
        bg.setStroke(dp(c, 1), 0x26FFFFFF);
        panel.setBackground(bg);
        return panel;
    }

    /** A panel's heading. */
    public static TextView title(Context c, CharSequence text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTypeface(Fonts.medium(c));
        t.setTextSize(23);
        t.setTextColor(INK);
        return t;
    }

    /** The line under a heading that says what the panel is for. */
    public static TextView subtitle(Context c, CharSequence text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTypeface(Fonts.regular(c));
        t.setTextSize(15);
        t.setTextColor(0xB3FFFFFF);
        t.setPadding(0, dp(c, 8), 0, 0);
        return t;
    }

    /**
     * A standalone pill button, the same size as a Live TV language pill.
     *
     * <p>Only the focused control is solid white. An action at rest is a light
     * outlined chip and a secondary is a dark one, so a focused Cancel can
     * never be mistaken for the Save beside it.
     */
    public static TextView button(Context c, String text, boolean primary) {
        TextView b = new TextView(c);
        b.setText(text);
        b.setTypeface(primary ? Fonts.medium(c) : Fonts.regular(c));
        b.setTextSize(14);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 16), dp(c, 7), dp(c, 16), dp(c, 7));
        b.setMinimumHeight(dp(c, 32));
        b.setFocusable(true);
        b.setFocusableInTouchMode(false);
        b.setClickable(true);

        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused},
                shape(FILL_FOCUSED, 0, 0, dp(c, 21)));
        bg.addState(new int[]{}, primary
                ? shape(0x26FFFFFF, dp(c, 1), 0x4DFFFFFF, dp(c, 21))
                : shape(FILL, 0, 0, dp(c, 21)));
        b.setBackground(bg);
        b.setTextColor(ink());
        return b;
    }

    /** A pill with the three states every control in the app shares. */
    public static StateListDrawable pill(int radiusPx, int rest, int strokePx, int stroke) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused},
                shape(FILL_FOCUSED, 0, 0, radiusPx));
        s.addState(new int[]{android.R.attr.state_selected},
                shape(FILL_ACTIVE, 0, 0, radiusPx));
        s.addState(new int[]{}, shape(rest, strokePx, stroke, radiusPx));
        return s;
    }

    /** The veil a panel sits on, over the home screen's wallpaper. */
    public static final int SCRIM = 0xD907080C;

    /** White ink that flips to near-black on a focused (white) pill. */
    public static ColorStateList ink() {
        return new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_focused}, new int[]{}},
                new int[]{INK_FOCUSED, INK});
    }

    private static GradientDrawable shape(int fill, int strokePx, int stroke, int radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        if (strokePx > 0) g.setStroke(strokePx, stroke);
        return g;
    }

    public PanelRow(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(true);
        setFocusableInTouchMode(false);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        setClickable(true);
        setMinimumHeight(dp(context, 32));
        setPadding(dp(context, 16), dp(context, 7), dp(context, 14), dp(context, 7));
        setBackground(pill(dp(context, 21), FILL, 0, 0));

        label = new TextView(context);
        label.setDuplicateParentStateEnabled(true);
        label.setTypeface(Fonts.regular(context));
        label.setTextSize(14);
        label.setTextColor(ink());
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        addView(label, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        value = new TextView(context);
        value.setDuplicateParentStateEnabled(true);
        value.setTypeface(Fonts.regular(context));
        value.setTextSize(14);
        value.setTextColor(ink());
        value.setGravity(Gravity.END);
        value.setSingleLine(true);
        value.setVisibility(GONE);
        LayoutParams valueLp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        valueLp.leftMargin = dp(context, 12);
        addView(value, valueLp);

        tick = new ImageView(context);
        tick.setDuplicateParentStateEnabled(true);
        tick.setImageTintList(ink());
        tick.setVisibility(GONE);
        LayoutParams tickLp = new LayoutParams(dp(context, 18), dp(context, 18));
        tickLp.leftMargin = dp(context, 12);
        addView(tick, tickLp);
    }

    public PanelRow setText(CharSequence text) {
        label.setText(text);
        return this;
    }

    /**
     * A right-hand value. Dim when {@code ok} is false, so a missing permission
     * reads differently from a granted one without a second colour in the app.
     */
    public PanelRow setValue(String text, boolean ok) {
        if (text == null || text.isEmpty()) {
            value.setVisibility(GONE);
            return this;
        }
        value.setText(text);
        value.setTextColor(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_focused}, new int[]{}},
                new int[]{INK_FOCUSED, ok ? INK : INK_DIM}));
        value.setVisibility(VISIBLE);
        return this;
    }

    /** This row is the current choice, so it keeps a light fill unfocused. */
    public PanelRow setActive(boolean active) {
        setSelected(active);
        return this;
    }

    /** A tick on the right; pass 0 to take it away. */
    public PanelRow setTick(int resId, float alpha) {
        if (resId == 0) {
            tick.setVisibility(GONE);
            return this;
        }
        tick.setImageResource(resId);
        tick.setAlpha(alpha);
        tick.setVisibility(VISIBLE);
        return this;
    }
}
