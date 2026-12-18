package com.puretv.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * PureTV's own dialog: the same dark panel and pill rows as the rest of the
 * app, in place of the platform AlertDialog.
 *
 * <p>The panel sits on the same near-black scrim as the control center, and
 * every row turns solid white when focused, exactly like a settings row or a
 * top-bar chip. The row the cursor is on and the row you already picked are
 * deliberately different: focus is white, the pick keeps a light fill behind
 * its tick.
 */
public class PureTVDialog extends Dialog {

    private static final int SCRIM = PanelRow.SCRIM;
    private static final int INK = PanelRow.INK;

    /** Called when the positive button is pressed. */
    public interface OnAccept {
        void onAccept(PureTVDialog dialog);
    }

    private final Activity activity;
    private final String title;
    private String body;

    private String[] items;
    private boolean[] checked;
    private int selected = -1;
    private boolean multiChoice;
    private OnAccept onAccept;
    private OnAccept onPick;
    private OnAccept onNegative;

    private String[] hints;
    private String[] values;
    private EditText[] fields;

    private String positiveLabel = "Save";
    private String negativeLabel = "Cancel";

    /** Where the cursor starts, and where it lands again on a second open. */
    private View firstRow;
    private View activeRow;
    private View primaryButton;
    private View secondaryButton;

    private PureTVDialog(Activity activity, String title) {
        super(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        this.activity = activity;
        this.title = title;
    }

    // ------------------------------------------------------------- factories

    /** A list the user ticks several of. {@link #checked()} reads the result. */
    public static PureTVDialog multiChoice(Activity activity, String title, String body,
            String[] items, boolean[] checked, OnAccept onAccept) {
        PureTVDialog d = new PureTVDialog(activity, title);
        d.body = body;
        d.items = items;
        d.checked = checked == null ? new boolean[items.length] : checked;
        d.multiChoice = true;
        d.onAccept = onAccept;
        return d;
    }

    /** A list the user picks one of; picking closes the dialog. */
    public static PureTVDialog singleChoice(Activity activity, String title, String body,
            String[] items, int selected, OnAccept onPick) {
        PureTVDialog d = new PureTVDialog(activity, title);
        d.body = body;
        d.items = items;
        d.selected = selected;
        d.onPick = onPick;
        return d;
    }

    /** One text field. {@link #value(int)} reads it back. */
    public static PureTVDialog input(Activity activity, String title, String body,
            String hint, String value, String positiveLabel, OnAccept onAccept) {
        PureTVDialog d = new PureTVDialog(activity, title);
        d.body = body;
        d.hints = new String[]{hint};
        d.values = new String[]{value};
        d.positiveLabel = positiveLabel;
        d.onAccept = onAccept;
        return d;
    }

    /** Two stacked text fields, e.g. a name and its URL. */
    public static PureTVDialog twoInput(Activity activity, String title, String body,
            String hint1, String value1, String hint2, String value2,
            String positiveLabel, OnAccept onAccept) {
        PureTVDialog d = new PureTVDialog(activity, title);
        d.body = body;
        d.hints = new String[]{hint1, hint2};
        d.values = new String[]{value1, value2};
        d.positiveLabel = positiveLabel;
        d.onAccept = onAccept;
        return d;
    }

    /** What the secondary button does. Without one it simply closes. */
    public PureTVDialog onNegative(String label, OnAccept action) {
        this.negativeLabel = label;
        this.onNegative = action;
        return this;
    }

    // ------------------------------------------------------------- results

    /** The ticked rows of a multi-choice dialog. */
    public boolean[] checked() {
        return checked;
    }

    /** The row picked in a single-choice dialog, or -1. */
    public int selected() {
        return selected;
    }

    /** The text of field {@code index}, trimmed. */
    public String value(int index) {
        if (fields == null || index >= fields.length) return "";
        return fields[index].getText().toString().trim();
    }

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onStart() {
        super.onStart();
        Window w = getWindow();
        if (w != null) {
            GradientDrawable scrim = new GradientDrawable();
            scrim.setColor(SCRIM);
            w.setBackgroundDrawable(scrim);
        }
        setContentView(build());
    }

    private View build() {
        View panel = buildPanel();

        // Keeps the panel off the edges on a wide TV screen.
        LinearLayout outer = new LinearLayout(activity);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setGravity(Gravity.CENTER);
        outer.setPadding(dp(60), dp(28), dp(60), dp(28));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                PanelRow.panelWidth(activity), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        outer.addView(panel, lp);

        if (fields != null && fields.length > 0) {
            final EditText first = fields[0];
            first.post(new Runnable() {
                @Override
                public void run() {
                    first.requestFocus();
                }
            });
        } else {
            outer.post(new Runnable() {
                @Override
                public void run() {
                    focusDefault();
                }
            });
        }
        return outer;
    }

    /**
     * Start the cursor on the row that is already picked, so opening a picker
     * the second time lands where you left it. A dialog with nothing to pick
     * starts on its action button.
     */
    private void focusDefault() {
        View target = activeRow != null ? activeRow
                : firstRow != null ? firstRow
                : primaryButton != null ? primaryButton : secondaryButton;
        if (target != null) target.requestFocus();
    }

    private View buildPanel() {
        LinearLayout panel = PanelRow.panel(activity);
        panel.addView(PanelRow.title(activity, title));
        if (body != null && !body.isEmpty()) {
            View sub = PanelRow.subtitle(activity, body);
            if (body.length() > 400) {
                // A crash report is longer than a panel, so it scrolls.
                ScrollView box = new ScrollView(activity);
                box.setVerticalScrollBarEnabled(false);
                int screenH = activity.getResources().getDisplayMetrics().heightPixels;
                box.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.round(screenH * 0.42f)));
                box.addView(sub);
                panel.addView(box);
            } else {
                panel.addView(sub);
            }
        }
        if (items != null && items.length > 0) {
            panel.addView(buildItems());
        }
        if (hints != null && hints.length > 0) {
            panel.addView(buildFields());
        }
        panel.addView(buildButtons());
        return panel;
    }

    private View buildItems() {
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setFocusable(false);
        list.setPadding(0, dp(14), 0, dp(2));

        for (int i = 0; i < items.length; i++) {
            final int index = i;
            final boolean on = multiChoice ? checked[index] : selected == index;

            final PanelRow row = new PanelRow(activity);
            row.setText(items[i]);
            row.setActive(on);
            // A box in every multi-choice row, so "pick several" reads at a
            // glance; single-choice rows only show the check on the picked one.
            if (multiChoice) {
                row.setTick(on ? R.drawable.ic_check : R.drawable.ic_checkbox,
                        on ? 1f : 0.4f);
            } else {
                row.setTick(on ? R.drawable.ic_check : 0, 1f);
            }

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            row.setLayoutParams(lp);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (multiChoice) {
                        checked[index] = !checked[index];
                        boolean now = checked[index];
                        row.setActive(now);
                        row.setTick(now ? R.drawable.ic_check : R.drawable.ic_checkbox,
                                now ? 1f : 0.4f);
                        return;
                    }
                    selected = index;
                    dismiss();
                    if (onPick != null) onPick.onAccept(PureTVDialog.this);
                }
            });

            if (on && activeRow == null) activeRow = row;
            if (firstRow == null) firstRow = row;
            list.addView(row);
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        // The list is only as tall as its rows, up to a little over half the
        // screen, so a short list does not leave a hole in the panel.
        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        int wanted = items.length * dp(40) + dp(16);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.min(wanted, Math.round(screenH * 0.52f))));
        scroll.addView(list);
        return scroll;
    }

    private View buildFields() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(18), 0, 0);

        fields = new EditText[hints.length];
        for (int i = 0; i < hints.length; i++) {
            EditText e = new EditText(activity);
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT
                    | (isUrlHint(hints[i]) ? InputType.TYPE_TEXT_VARIATION_URI : 0));
            e.setHint(hints[i]);
            e.setText(values == null ? "" : values[i]);
            e.setTypeface(Fonts.regular(activity));
            e.setTextSize(17);
            e.setTextColor(INK);
            e.setHintTextColor(0x66FFFFFF);
            e.setPadding(dp(18), dp(12), dp(18), dp(12));

            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0x14FFFFFF);
            bg.setCornerRadius(dp(10));
            bg.setStroke(dp(1), 0x33FFFFFF);
            e.setBackground(bg);
            e.setSelectAllOnFocus(false);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = dp(10);
            e.setLayoutParams(lp);

            fields[i] = e;
            box.addView(e);
        }
        return box;
    }

    private View buildButtons() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        row.setPadding(0, dp(20), 0, 0);

        if (negativeLabel != null) {
            secondaryButton = button(negativeLabel, false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismiss();
                    if (onNegative != null) onNegative.onAccept(PureTVDialog.this);
                }
            });
            row.addView(secondaryButton);
        }
        if (onAccept != null) {
            primaryButton = button(positiveLabel, true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismiss();
                    onAccept.onAccept(PureTVDialog.this);
                }
            });
            row.addView(primaryButton);
        }
        return row;
    }

    private View button(String text, boolean primary, View.OnClickListener click) {
        TextView b = PanelRow.button(activity, text, primary);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private static boolean isUrlHint(String hint) {
        return hint != null && hint.startsWith("http");
    }

    private int dp(float v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }
}
