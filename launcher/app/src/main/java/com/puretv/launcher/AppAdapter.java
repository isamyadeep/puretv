package com.puretv.launcher;

import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * The app grid.
 *
 * <p>Two kinds of row live in this one list:
 * * the apps you can see, which fill the grid normally;
 * * a section at the very bottom, only present while editing, holding the
 *   apps you hid. They are greyed out and carry a crossed-out eye badge.
 *
 * <p>Because the hidden section sits at the end of the same list, you reach it
 * by scrolling down - it never takes space away from the grid.
 */
public class AppAdapter extends RecyclerView.Adapter<AppAdapter.VH> {

    private static final String TAG = "PureTV";

    /** How much bigger the focused card gets. */
    private static final float FOCUS_SCALE = 1.22f;

    public static final int TYPE_TOPBAR = 0;
    public static final int TYPE_APP = 1;
    public static final int TYPE_HIDDEN_HEADER = 2;
    public static final int TYPE_HIDDEN = 3;

    public interface Listener {
        void onAppLaunched(AppEntry entry);

        void onLongPressed(AppEntry entry);

        /** Focus moved to a different tile. */
        void onFocusChanged(int index, View view);

        /** A hidden app was picked, so it can be brought back. */
        void onRestore(AppEntry entry);

        /** The top bar was created, so the activity can wire it up. */
        void onTopBarReady(View topBar);
    }

    private final List<AppEntry> visible = new ArrayList<>();
    private final List<AppEntry> hidden = new ArrayList<>();
    private final Listener listener;
    private boolean showHidden = false;
    private int focusedIndex = -1;

    public AppAdapter(Listener listener) {
        this.listener = listener;
        setHasStableIds(true);
    }

    /** How many apps are in the visible part of the grid. */
    public int visibleCount() {
        return visible.size();
    }

    public boolean hasHidden() {
        return !hidden.isEmpty();
    }

    /** Set both lists. */
    public void setItems(List<AppEntry> newVisible, List<AppEntry> newHidden) {
        visible.clear();
        visible.addAll(newVisible);
        hidden.clear();
        hidden.addAll(newHidden);
        notifyDataSetChanged();
    }

    /** Show or hide the hidden section at the bottom. */
    public void setShowHidden(boolean show) {
        if (showHidden == show) return;
        showHidden = show;
        if (!hidden.isEmpty()) {
            if (show) {
                notifyItemRangeInserted(visible.size() + 1, 1 + hidden.size());
            } else {
                notifyItemRangeRemoved(visible.size() + 1, 1 + hidden.size());
            }
        }
    }

    public AppEntry get(int position) {
        if (position < 1 || position > visible.size()) return null;
        return visible.get(position - 1);
    }

    public int indexOf(String pkg) {
        for (int i = 0; i < visible.size(); i++) {
            if (visible.get(i).packageName.equals(pkg)) return i;
        }
        return -1;
    }

    @Override
    public int getItemCount() {
        int n = 1 + visible.size();          // the top bar is always there
        if (showHidden && !hidden.isEmpty()) n += 1 + hidden.size();
        return n;
    }

    @Override
    public int getItemViewType(int position) {
        if (position == 0) return TYPE_TOPBAR;
        if (position <= visible.size()) return TYPE_APP;
        if (position == visible.size() + 1) return TYPE_HIDDEN_HEADER;
        return TYPE_HIDDEN;
    }

    @Override
    public long getItemId(int position) {
        int type = getItemViewType(position);
        if (type == TYPE_TOPBAR) return Long.MIN_VALUE;
        if (type == TYPE_APP) return visible.get(position - 1).packageName.hashCode();
        if (type == TYPE_HIDDEN_HEADER) return Long.MIN_VALUE + 1;
        return hidden.get(position - visible.size() - 2).packageName.hashCode();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inf = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_TOPBAR) return new VH(inf.inflate(R.layout.item_topbar, parent, false));
        if (viewType == TYPE_HIDDEN_HEADER) return new VH(inf.inflate(R.layout.item_hidden_header, parent, false));
        if (viewType == TYPE_HIDDEN) return new VH(inf.inflate(R.layout.item_hidden_app, parent, false));
        return new VH(inf.inflate(R.layout.item_app, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull final VH holder, int position) {
        int type = getItemViewType(position);

        if (type == TYPE_TOPBAR) {
            if (listener != null) listener.onTopBarReady(holder.itemView);
            return;
        }

        if (type == TYPE_HIDDEN_HEADER) {
            holder.header.setText(holder.itemView.getContext()
                    .getString(R.string.hidden_section, hidden.size()));
            return;
        }

        if (type == TYPE_HIDDEN) {
            final AppEntry entry = hidden.get(position - visible.size() - 2);
            holder.art.setImageDrawable(entry.icon);
            holder.art.setAlpha(0.3f);
            holder.label.setText(entry.label);
            holder.label.setAlpha(0.35f);
            holder.itemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (listener != null) listener.onRestore(entry);
                }
            });
            holder.itemView.setOnLongClickListener(null);
            holder.itemView.setFocusable(true);
            holder.itemView.setFocusableInTouchMode(false);
            holder.itemView.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    holder.art.setAlpha(hasFocus ? 0.85f : 0.3f);
                    holder.label.setAlpha(hasFocus ? 0.95f : 0.35f);
                    v.setScaleX(hasFocus ? 1.14f : 1f);
                    v.setScaleY(hasFocus ? 1.14f : 1f);
                }
            });
            return;
        }

        final AppEntry entry = visible.get(position - 1);

        // TV apps contribute their 320x180 banner artwork, which fills the
        // card the way it does on the stock apps page. Everything else gets
        // its icon centred on the card.
        Drawable art = bannerFor(entry);
        if (art != null) {
            holder.art.setImageDrawable(art);
            holder.art.setPadding(0, 0, 0, 0);
            holder.art.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        } else {
            holder.art.setImageDrawable(entry.icon);
            int pad = (int) (holder.itemView.getResources().getDisplayMetrics().density * 12);
            holder.art.setPadding(pad, pad, pad, pad);
            holder.art.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        }

        holder.label.setText(entry.label);
        holder.label.setTypeface(com.puretv.launcher.Fonts.medium(holder.itemView.getContext()));

        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onAppLaunched(entry);
            }
        });

        holder.itemView.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (listener != null) listener.onLongPressed(entry);
                return true;
            }
        });

        holder.itemView.setFocusable(true);
        holder.itemView.setFocusableInTouchMode(false);

        holder.itemView.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                applyFocusVisuals(holder, hasFocus);
                if (hasFocus && listener != null) {
                    int pos = holder.getBindingAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION && pos > 0 && pos <= visible.size()) {
                        focusedIndex = pos - 1;
                        listener.onFocusChanged(pos - 1, v);
                    }
                }
            }
        });

        roundCorners(holder.card);
        applyFocusVisuals(holder, holder.itemView.hasFocus());
    }

    /**
     * The app's 320x180 banner artwork if it has one.
     * Returns null when the app has no banner, so the icon is used instead.
     */
    private Drawable bannerFor(AppEntry entry) {
        try {
            Drawable banner = entry.launchActivity.loadBanner(entry.pm);
            if (banner == null) return null;
            int w = banner.getIntrinsicWidth();
            int h = banner.getIntrinsicHeight();
            // A real banner is roughly 16:9. Anything squarer is the icon.
            if (w > 0 && h > 0 && w / (float) h > 1.3f) return banner;
            return null;
        } catch (Throwable t) {
            Log.w(TAG, "banner load failed for " + entry.packageName, t);
        }
        return null;
    }

    /**
     * Give the card a rounded outline so the artwork is clipped to it.
     *
     * <p>android:clipToOutline is API 31+, and this TV is API 28, so the
     * outline has to be set in code for every tile to get the same radius.
     */
    private static void roundCorners(final FrameLayout card) {
        final float radius = card.getResources().getDisplayMetrics().density * 10f;
        card.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        card.setClipToOutline(true);
    }

    @Override
    public void onViewRecycled(@NonNull VH holder) {
        super.onViewRecycled(holder);
        resetScale(holder);
    }

    private void applyFocusVisuals(VH holder, boolean focused) {
        holder.label.setAlpha(focused ? 1f : 0f);
        holder.card.setScaleX(focused ? FOCUS_SCALE : 1f);
        holder.card.setScaleY(focused ? FOCUS_SCALE : 1f);
        // Lift the whole row item so the enlarged card draws over its
        // neighbours, the way the stock apps page does.
        holder.itemView.setTranslationZ(focused ? 30f : 0f);
        holder.itemView.setElevation(focused ? 30f : 0f);
        holder.card.setTranslationZ(focused ? 30f : 0f);
        holder.card.setElevation(focused ? 30f : 0f);

        // The card grows around its centre, so its bottom edge drops. Push the
        // name down to keep a clear gap under the card.
        if (focused) {
            float h = holder.card.getHeight();
            if (h <= 0) h = 76f * holder.itemView.getResources().getDisplayMetrics().density;
            float drop = h * (FOCUS_SCALE - 1f) / 2f
                    + 4f * holder.itemView.getResources().getDisplayMetrics().density;
            holder.label.setTranslationY(drop);
        } else {
            holder.label.setTranslationY(0f);
        }
    }

    private void resetScale(VH holder) {
        if (holder.card == null) return;
        holder.card.setScaleX(1f);
        holder.card.setScaleY(1f);
        holder.card.setTranslationZ(0f);
        holder.card.setElevation(0f);
        holder.itemView.setTranslationZ(0f);
        holder.itemView.setElevation(0f);
        holder.label.setAlpha(0f);
        holder.label.setTranslationY(0f);
    }

    public int getFocusedIndex() {
        return focusedIndex;
    }

    // ------------------------------------------------------------- editing

    /** Move an app inside the visible part of the list. */
    public void moveVisible(int from, int to) {
        if (from < 0 || from >= visible.size()) return;
        if (to < 0 || to >= visible.size()) return;
        AppEntry moved = visible.remove(from);
        visible.add(to, moved);
        // notifyItemMoved keeps the ViewHolder, and therefore the focus, with
        // the app. notifyDataSetChanged would drop the focus and make the
        // launcher look like it had restarted.
        notifyItemMoved(from + 1, to + 1);
    }

    /** Take an app out of the visible list and put it in the hidden section. */
    public void hide(AppEntry entry) {
        int at = visible.indexOf(entry);
        if (at < 0) return;
        visible.remove(at);
        hidden.add(entry);
        notifyItemRemoved(at + 1);
        if (showHidden) {
            notifyItemRangeInserted(visible.size() + 1, 1 + hidden.size());
        }
    }

    /** Bring a hidden app back into the visible list. */
    public void restore(AppEntry entry) {
        int at = hidden.indexOf(entry);
        if (at < 0) return;
        hidden.remove(at);
        visible.add(entry);
        if (showHidden) {
            notifyItemRangeRemoved(visible.size() + 1 + at, 1);
        }
        notifyItemInserted(visible.size());
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView art;
        final TextView label;
        final TextView header;
        final FrameLayout card;

        VH(@NonNull View itemView) {
            super(itemView);
            art = itemView.findViewById(R.id.art);
            label = itemView.findViewById(R.id.label);
            header = itemView.findViewById(R.id.hiddenHeader);
            card = itemView.findViewById(R.id.card);
        }
    }
}
