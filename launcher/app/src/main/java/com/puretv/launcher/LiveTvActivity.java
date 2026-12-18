package com.puretv.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Live TV: channel tiles with logos, tap plays in VLC.
 *
 * <p>The first source is built from the languages the user picks in the
 * Languages chip - any iptv-org language file, not a fixed trio - so the
 * language pills work there. Country and category playlists carry no
 * language metadata, so the pills hide for them, and the user can add
 * their own M3U/M3U8 URLs as extra sources. Categories filter on the
 * playlist's group-title. Playlists are cached for 12 hours.
 */
public class LiveTvActivity extends Activity {

    private static final String TAG = "PureTV";
    private static final long CACHE_TTL_MS = 12 * 60 * 60 * 1000L;
    private static final int COLUMNS = 6;

    /** The iptv-org language files the picker offers: ISO 639-3 code and
     *  display name, in iptv-org's own order of size. */
    private static final String[][] LANG_CATALOG = {
            {"eng", "English"},
            {"hin", "Hindi"},
            {"ben", "Bengali"},
            {"tam", "Tamil"},
            {"tel", "Telugu"},
            {"mal", "Malayalam"},
            {"kan", "Kannada"},
            {"mar", "Marathi"},
            {"guj", "Gujarati"},
            {"pan", "Punjabi"},
            {"urd", "Urdu"},
            {"asm", "Assamese"},
            {"ori", "Odia"},
            {"nep", "Nepali"},
            {"sin", "Sinhala"},
            {"ara", "Arabic"},
            {"spa", "Spanish"},
            {"fra", "French"},
            {"deu", "German"},
            {"por", "Portuguese"},
            {"rus", "Russian"},
            {"tur", "Turkish"},
            {"ind", "Indonesian"},
            {"zho", "Chinese"},
    };

    /** Category pills: label -> lowercase group-title keyword. */
    private static final String[][] CATS = {
            {"News", "news"},
            {"Entertainment", "entertainment"},
            {"Sports", "sports"},
            {"Music", "music"},
            {"Movies", "movies"},
            {"Business", "business"},
            {"Infotainment", "documentary"},
    };

    /** Switchable sources. langs == null means the playlist carries no
     *  language metadata (the language pills hide for it). */
    private static class Source {
        final String label;
        final String[] urls;
        final String[] langs;

        Source(String label, String[] urls, String[] langs) {
            this.label = label;
            this.urls = urls;
            this.langs = langs;
        }
    }

    /** The languages the first source is built from. */
    private static final String DEFAULT_LANGS = "ben,hin";

    /** Built-in sources after the first, which follows the language picker. */
    private static final Source[] BUILT_IN = {
            new Source("India · all languages", new String[]{
                    "https://iptv-org.github.io/iptv/countries/in.m3u"}, null),
            new Source("Free-TV · worldwide", new String[]{
                    "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8"}, null),
            new Source("iptv-org · News worldwide", new String[]{
                    "https://iptv-org.github.io/iptv/categories/news.m3u"}, null),
    };

    private static class Channel {
        String name;
        String logo;
        String url;
        String lang;
        String group;
    }

    private final List<Channel> channels = new ArrayList<>();
    private final List<Channel> shown = new ArrayList<>();
    private final Map<String, Bitmap> logoCache = new HashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private RecyclerView grid;
    private ChannelAdapter adapter;
    private TextView subtitle;
    private LinearLayout langRow;
    private LinearLayout langPillsBox;
    private LinearLayout catRow;
    private LinearLayout clearPill;
    private String langFilter = "all";
    private String catFilter = null;
    private String query = "";
    private int sourceIndex;
    private final List<Source> sources = new ArrayList<>();
    private final List<String> myLangs = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        myLangs.addAll(loadLangs());
        buildSources();
        sourceIndex = getSharedPreferences("puretv", MODE_PRIVATE)
                .getInt("livetv_source", 0);
        if (sourceIndex < 0 || sourceIndex >= sources.size()) sourceIndex = 0;
        // Land on the first language, the way 1.8 landed on Bengali, so the
        // pills have a selection and the grid is already filtered.
        if (source().langs == null) langFilter = "all";
        else langFilter = myLangs.get(0);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF07080C);
        root.setPadding(dp(48), dp(32), dp(48), dp(24));

        // Top row: back and source chips.
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(topRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout backPill = glassChip(R.drawable.ic_back, "Back");
        backPill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        topRow.addView(backPill);

        LinearLayout sourcePill = glassChip(R.drawable.ic_settings, "Source");
        sourcePill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askSource();
            }
        });
        LinearLayout.LayoutParams srclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srclp.setMargins(dp(10), 0, 0, 0);
        sourcePill.setLayoutParams(srclp);
        topRow.addView(sourcePill);

        LinearLayout langChip = glassChip(R.drawable.ic_language, "Languages");
        langChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askLanguages();
            }
        });
        LinearLayout.LayoutParams langlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        langlp.setMargins(dp(10), 0, 0, 0);
        langChip.setLayoutParams(langlp);
        topRow.addView(langChip);

        TextView title = new TextView(this);
        title.setText("Live TV");
        title.setTypeface(Fonts.medium(this));
        title.setTextSize(28);
        title.setTextColor(0xFFFFFFFF);
        title.setPadding(0, dp(18), 0, 0);
        root.addView(title);

        // Line 1: language pills (only for language-tagged sources),
        // then search and clear - all on one line, plenty of room.
        langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        langRow.setGravity(Gravity.CENTER_VERTICAL);
        langRow.setPadding(0, dp(12), 0, dp(6));

        langPillsBox = new LinearLayout(this);
        langPillsBox.setOrientation(LinearLayout.HORIZONTAL);
        langPillsBox.setGravity(Gravity.CENTER_VERTICAL);
        langRow.addView(langPillsBox);

        LinearLayout searchPill = glassChip(R.drawable.ic_search, "Search");
        searchPill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askSearch();
            }
        });
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        splp.setMargins(dp(14), 0, 0, 0);
        searchPill.setLayoutParams(splp);
        langRow.addView(searchPill);

        clearPill = glassChip(R.drawable.ic_close, "Clear");
        clearPill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                query = "";
                applyFilter();
            }
        });
        clearPill.setVisibility(View.GONE);
        LinearLayout.LayoutParams cplp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cplp.setMargins(dp(10), 0, 0, 0);
        clearPill.setLayoutParams(cplp);
        langRow.addView(clearPill);

        root.addView(langRow);
        buildLangRow();
        langPillsBox.setVisibility(source().langs == null ? View.GONE : View.VISIBLE);

        // Line 2: category pills.
        catRow = new LinearLayout(this);
        catRow.setOrientation(LinearLayout.HORIZONTAL);
        catRow.setGravity(Gravity.CENTER_VERTICAL);
        catRow.setPadding(0, dp(6), 0, dp(6));
        TextView allCat = new TextView(this);
        allCat.setText("All");
        allCat.setTypeface(Fonts.regular(this));
        allCat.setTextSize(14);
        allCat.setPadding(dp(14), dp(7), dp(14), dp(7));
        allCat.setFocusable(true);
        allCat.setTag("");
        allCat.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                catFilter = null;
                applyFilter();
            }
        });
        allCat.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                stylePill(v);
            }
        });
        catRow.addView(allCat);
        for (int i = 0; i < CATS.length; i++) {
            String[] c = CATS[i];
            TextView pill = new TextView(this);
            pill.setText(c[0]);
            pill.setTypeface(Fonts.regular(this));
            pill.setTextSize(14);
            pill.setPadding(dp(14), dp(7), dp(14), dp(7));
            pill.setFocusable(true);
            pill.setTag(c[1]);
            pill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String cat = (String) v.getTag();
                    catFilter = cat.equals(catFilter) ? null : cat;
                    applyFilter();
                }
            });
            pill.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    stylePill(v);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(8), 0, 0, 0);
            pill.setLayoutParams(lp);
            catRow.addView(pill);
        }
        root.addView(catRow);

        subtitle = new TextView(this);
        subtitle.setTypeface(Fonts.regular(this));
        subtitle.setTextSize(14);
        subtitle.setTextColor(0x99FFFFFF);
        subtitle.setPadding(0, dp(8), 0, dp(10));
        root.addView(subtitle);

        RecyclerView grid = new RecyclerView(this);
        grid.setId(R.id.livetvGrid);
        grid.setLayoutManager(new GridLayoutManager(this, COLUMNS));
        grid.setHasFixedSize(false);
        adapter = new ChannelAdapter();
        grid.setAdapter(adapter);
        root.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        styleLangPills();
        styleCatPills();
        loadChannels();
    }

    // ------------------------------------------------------------- languages

    /** The iptv-org language files the user picked, in catalog order. */
    private List<String> loadLangs() {
        String raw = getSharedPreferences("puretv", MODE_PRIVATE)
                .getString("livetv_langs", DEFAULT_LANGS);
        List<String> out = new ArrayList<>();
        for (String code : raw.split(",")) {
            code = migrateLang(code.trim());
            if (code.isEmpty() || out.contains(code)) continue;
            if (langName(code).isEmpty()) continue;
            out.add(code);
        }
        if (out.isEmpty()) out.add("hin");
        return out;
    }

    /** 1.8 stored two-letter codes; 1.9 stores iptv-org's three-letter ones. */
    private static String migrateLang(String code) {
        if ("bn".equals(code)) return "ben";
        if ("hi".equals(code)) return "hin";
        if ("en".equals(code)) return "eng";
        if ("all".equalsIgnoreCase(code)) return "";
        return code;
    }

    private void saveLangs() {
        StringBuilder sb = new StringBuilder();
        for (String l : myLangs) {
            if (sb.length() > 0) sb.append(',');
            sb.append(l);
        }
        getSharedPreferences("puretv", MODE_PRIVATE)
                .edit().putString("livetv_langs", sb.toString()).apply();
    }

    private static String langName(String code) {
        for (String[] l : LANG_CATALOG) if (l[0].equals(code)) return l[1];
        return "";
    }

    /** The source list: the language source first, then the built-ins, then
     *  whatever the user added. */
    private void buildSources() {
        sources.clear();
        String[] urls = new String[myLangs.size()];
        String[] langs = new String[myLangs.size()];
        StringBuilder label = new StringBuilder();
        for (int i = 0; i < myLangs.size(); i++) {
            urls[i] = "https://iptv-org.github.io/iptv/languages/" + myLangs.get(i) + ".m3u";
            langs[i] = myLangs.get(i);
            if (label.length() > 0) label.append(" + ");
            label.append(langName(myLangs.get(i)));
        }
        sources.add(new Source(label.toString(), urls, langs));
        for (Source b : BUILT_IN) sources.add(b);
        for (String[] c : customSources()) {
            sources.add(new Source(c[0], new String[]{c[1]}, null));
        }
    }

    private Source source() {
        return sources.get(sourceIndex);
    }

    /** Rebuild the language pills: All, then the languages the user picked. */
    private void buildLangRow() {
        langPillsBox.removeAllViews();
        // Languages first, then All - the order 1.8 shipped.
        List<String> codes = new ArrayList<>(myLangs);
        codes.add("all");
        int built = 0;
        for (int i = 0; i < codes.size(); i++) {
            final String code = codes.get(i);
            TextView pill = new TextView(this);
            pill.setText("all".equals(code) ? "All" : langName(code));
            pill.setTypeface(Fonts.regular(this));
            pill.setTextSize(14);
            pill.setPadding(dp(14), dp(7), dp(14), dp(7));
            pill.setFocusable(true);
            pill.setTag(code);
            pill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    langFilter = (String) v.getTag();
                    applyFilter();
                }
            });
            pill.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    String c = (String) v.getTag();
                    if ("all".equals(c) || myLangs.size() <= 1) return true;
                    myLangs.remove(c);
                    saveLangs();
                    buildSources();
                    if (!myLangs.contains(langFilter)) langFilter = myLangs.get(0);
                    buildLangRow();
                    applyFilter();
                    Toast.makeText(LiveTvActivity.this,
                            langName(c) + " removed · add it back in Languages",
                            Toast.LENGTH_SHORT).show();
                    return true;
                }
            });
            pill.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    stylePill(v);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (built > 0) lp.setMargins(dp(8), 0, 0, 0);
            pill.setLayoutParams(lp);
            langPillsBox.addView(pill);
            built++;
        }
        styleLangPills();
    }

    /** Language picker: any iptv-org language file, several at once. */
    private void askLanguages() {
        final boolean[] checked = new boolean[LANG_CATALOG.length];
        String[] labels = new String[LANG_CATALOG.length];
        for (int i = 0; i < LANG_CATALOG.length; i++) {
            checked[i] = myLangs.contains(LANG_CATALOG[i][0]);
            labels[i] = LANG_CATALOG[i][1];
        }
        PureTVDialog.multiChoice(this, "Languages",
                "Pick as many as you watch.",
                labels, checked, new PureTVDialog.OnAccept() {
                    @Override
                    public void onAccept(PureTVDialog dlg) {
                        boolean[] on = dlg.checked();
                        List<String> picked = new ArrayList<>();
                        for (int i = 0; i < LANG_CATALOG.length; i++) {
                            if (on[i]) picked.add(LANG_CATALOG[i][0]);
                        }
                        if (picked.isEmpty()) {
                            Toast.makeText(LiveTvActivity.this,
                                    "Pick at least one language", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        myLangs.clear();
                        myLangs.addAll(picked);
                        saveLangs();
                        buildSources();
                        // The language source is index 0: switch to it so the
                        // pills appear straight away, and select a language
                        // that is actually in the new set.
                        sourceIndex = 0;
                        getSharedPreferences("puretv", MODE_PRIVATE)
                                .edit().putInt("livetv_source", 0).apply();
                        if (!myLangs.contains(langFilter)) langFilter = myLangs.get(0);
                        langPillsBox.setVisibility(View.VISIBLE);
                        buildLangRow();
                        loadChannels();
                    }
                }).show();
    }

    // ------------------------------------------------------------- playlists

    /** The user's own M3U/M3U8 URLs, as name/url pairs. */
    private List<String[]> customSources() {
        List<String[]> out = new ArrayList<>();
        String raw = getSharedPreferences("puretv", MODE_PRIVATE)
                .getString("livetv_custom", "");
        if (raw.isEmpty()) return out;
        try {
            org.json.JSONArray arr = new org.json.JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("name", "");
                String url = o.optString("url", "");
                if (name.isEmpty() || url.isEmpty()) continue;
                out.add(new String[]{name, url});
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private void saveCustomSources(List<String[]> list) {
        org.json.JSONArray arr = new org.json.JSONArray();
        for (String[] c : list) {
            try {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("name", c[0]);
                o.put("url", c[1]);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        getSharedPreferences("puretv", MODE_PRIVATE)
                .edit().putString("livetv_custom", arr.toString()).apply();
    }

    /** Add a playlist: a name and its M3U/M3U8 URL, typed on the TV keyboard. */
    private void askNewPlaylist() {
        PureTVDialog.twoInput(this, "Add a playlist",
                "A name, and the M3U or M3U8 URL.",
                "Playlist name", "",
                "https://example.com/list.m3u", "",
                "Add", new PureTVDialog.OnAccept() {
                    @Override
                    public void onAccept(PureTVDialog dlg) {
                        String n = dlg.value(0);
                        String u = dlg.value(1);
                        if (!u.startsWith("http")) {
                            Toast.makeText(LiveTvActivity.this,
                                    "That is not a playlist URL", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (n.isEmpty()) n = "My playlist";
                        List<String[]> list = customSources();
                        list.add(new String[]{n, u});
                        saveCustomSources(list);
                        buildSources();
                        sourceIndex = sources.size() - 1;
                        getSharedPreferences("puretv", MODE_PRIVATE)
                                .edit().putInt("livetv_source", sourceIndex).apply();
                        langFilter = "all";
                        langPillsBox.setVisibility(View.GONE);
                        loadChannels();
                    }
                }).show();
    }

    /** Remove one of the playlists the user added. */
    private void askRemovePlaylist() {
        final List<String[]> list = customSources();
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) labels[i] = list.get(i)[0];
        PureTVDialog.singleChoice(this, "Remove a playlist",
                "Pick one to take off the list.", labels, -1,
                new PureTVDialog.OnAccept() {
                    @Override
                    public void onAccept(PureTVDialog dlg) {
                        int which = dlg.selected();
                        if (which < 0 || which >= list.size()) return;
                        list.remove(which);
                        saveCustomSources(list);
                        buildSources();
                        if (sourceIndex >= sources.size()) sourceIndex = 0;
                        getSharedPreferences("puretv", MODE_PRIVATE)
                                .edit().putInt("livetv_source", sourceIndex).apply();
                        langPillsBox.setVisibility(source().langs == null
                                ? View.GONE : View.VISIBLE);
                        loadChannels();
                    }
                }).show();
    }

    /** A white-on-dark single-line input with a hint. */
    private EditText field(String hint, String value) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setText(value);
        e.setHint(hint);
        e.setTextColor(0xFFFFFFFF);
        e.setHintTextColor(0x66FFFFFF);
        return e;
    }

    /** A compact glass chip: icon + label, the settings-pill style. */
    private LinearLayout glassChip(int iconRes, String label) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setBackground(getResources().getDrawable(R.drawable.glass_pill));
        chip.setPadding(dp(14), dp(10), dp(16), dp(10));
        chip.setFocusable(true);

        ImageView icon = new ImageView(this);
        icon.setId(R.id.backIcon);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(18), dp(18)));
        icon.setImageResource(iconRes);
        icon.setColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        chip.addView(icon);

        TextView label2 = new TextView(this);
        label2.setText(label);
        label2.setTextColor(0xFFFFFFFF);
        label2.setTextSize(15);
        label2.setTypeface(Fonts.regular(this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(8), 0, 0, 0);
        label2.setLayoutParams(lp);
        chip.addView(label2);

        chip.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                int color = hasFocus ? 0xFF07080C : 0xFFFFFFFF;
                ImageView i = v.findViewById(R.id.backIcon);
                if (i != null) i.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
                for (int k = 0; k < ((LinearLayout) v).getChildCount(); k++) {
                    View c = ((LinearLayout) v).getChildAt(k);
                    if (c instanceof TextView) ((TextView) c).setTextColor(color);
                }
            }
        });
        return chip;
    }

    /** Source picker: the language source, the built-ins, the user's own
     *  playlists, plus the add and remove rows. */
    private void askSource() {
        final List<String> labels = new ArrayList<>();
        for (Source src : sources) labels.add(src.label);
        final int addAt = labels.size();
        labels.add("+ Add a playlist URL");
        final boolean hasCustom = !customSources().isEmpty();
        if (hasCustom) labels.add("− Remove a playlist");

        PureTVDialog.singleChoice(this, "Channel source",
                "Where the channel list comes from.", labels.toArray(new String[0]),
                sourceIndex, new PureTVDialog.OnAccept() {
                    @Override
                    public void onAccept(PureTVDialog dlg) {
                        int which = dlg.selected();
                        if (which == addAt) {
                            askNewPlaylist();
                            return;
                        }
                        if (hasCustom && which == addAt + 1) {
                            askRemovePlaylist();
                            return;
                        }
                        if (which == sourceIndex) return;
                        sourceIndex = which;
                        getSharedPreferences("puretv", MODE_PRIVATE)
                                .edit().putInt("livetv_source", which).apply();
                        // Language pills only make sense for tagged sources.
                        if (source().langs == null) langFilter = "all";
                        langPillsBox.setVisibility(source().langs == null
                                ? View.GONE : View.VISIBLE);
                        buildLangRow();
                        loadChannels();
                    }
                }).show();
    }

    /** Search dialog: an edit field, entered with the TV keyboard. */
    private void askSearch() {
        PureTVDialog.input(this, "Search channels",
                "Matches on the channel name.",
                "Channel name", query, "Search", new PureTVDialog.OnAccept() {
                    @Override
                    public void onAccept(PureTVDialog dlg) {
                        query = dlg.value(0);
                        applyFilter();
                    }
                }).onNegative("Clear", new PureTVDialog.OnAccept() {
                    @Override
                    public void onAccept(PureTVDialog dlg) {
                        query = "";
                        applyFilter();
                    }
                }).show();
    }

    /** An EditText inside a padded frame (TV AlertDialogs have no
     *  inset-taking setView overload). */
    private FrameLayout padded(EditText input) {
        FrameLayout frame = new FrameLayout(this);
        frame.setPadding(dp(24), dp(8), dp(24), 0);
        frame.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return frame;
    }

    // ------------------------------------------------------------- loading

    /** One cache file per playlist set, named after the URLs, so adding or
     *  removing a source never serves another source's channels. */
    private File cacheFile() {
        Source src = source();
        StringBuilder key = new StringBuilder(src.label);
        for (String u : src.urls) key.append('|').append(u);
        return new File(getFilesDir(), "livetv_" + Math.abs(key.toString().hashCode()) + ".m3u");
    }

    private void loadChannels() {
        File cache = cacheFile();
        if (cache.exists()
                && System.currentTimeMillis() - cache.lastModified() < CACHE_TTL_MS) {
            parse(cache);
            return;
        }
        subtitle.setText("Fetching channels...");
        final Source src = source();
        new Thread(new Runnable() {
            @Override
            public void run() {
                StringBuilder merged = new StringBuilder("#EXTM3U\n");
                for (int i = 0; i < src.urls.length; i++) {
                    String body = httpText(src.urls[i]);
                    if (body == null) continue;
                    String lang = src.langs == null ? "all" : src.langs[i];
                    for (String line : body.split("\n")) {
                        if (line.startsWith("#EXTINF") && src.langs != null) {
                            merged.append("#EXTLANG:").append(lang).append('\n');
                        }
                        merged.append(line.trim()).append('\n');
                    }
                }
                boolean cached = merged.length() > 20;
                if (cached) {
                    try {
                        FileOutputStream out = new FileOutputStream(cacheFile());
                        out.write(merged.toString().getBytes("UTF-8"));
                        out.close();
                    } catch (Exception ignored) {
                    }
                }
                final File source = cached || cacheFile().exists() ? cacheFile() : null;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (source == null) {
                            subtitle.setText("Could not fetch the channel list");
                            return;
                        }
                        parse(source);
                    }
                });
            }
        }).start();
    }

    private void parse(File f) {
        channels.clear();
        try {
            List<String> lines = new ArrayList<>();
            java.util.Scanner sc = new java.util.Scanner(f, "UTF-8");
            while (sc.hasNextLine()) lines.add(sc.nextLine());
            sc.close();

            Channel current = null;
            String pendingLang = "all";
            for (String raw : lines) {
                String line = raw.trim();
                if (line.startsWith("#EXTLANG:")) {
                    pendingLang = line.substring(9).trim();
                } else if (line.startsWith("#EXTINF")) {
                    current = new Channel();
                    current.lang = pendingLang;
                    current.name = line.contains(",")
                            ? line.substring(line.lastIndexOf(',') + 1).trim()
                            : "";
                    current.logo = attr(line, "tvg-logo");
                    current.group = attr(line, "group-title");
                } else if (!line.isEmpty() && !line.startsWith("#") && current != null
                        && line.startsWith("http")) {
                    current.url = line;
                    if (!current.name.isEmpty()) channels.add(current);
                    current = null;
                }
            }
        } catch (Throwable t) {
            subtitle.setText("Could not read the channel list");
        }
        applyFilter();
    }

    /** One attribute out of an #EXTINF line, or "". */
    private static String attr(String line, String name) {
        int i = line.indexOf(name + "=\"");
        if (i < 0) return "";
        int s = i + name.length() + 2;
        int e = line.indexOf('"', s);
        return e > s ? line.substring(s, e) : "";
    }

    private String httpText(String url) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            return new String(out.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------- filter

    private void applyFilter() {
        shown.clear();
        String cat = catFilter == null ? "" : catFilter;
        for (Channel ch : channels) {
            if (!"all".equals(langFilter) && !langFilter.equals(ch.lang)) continue;
            if (!cat.isEmpty()
                    && (ch.group == null
                        || !ch.group.toLowerCase().contains(cat))) continue;
            if (!query.isEmpty()
                    && !ch.name.toLowerCase().contains(query.toLowerCase())) continue;
            shown.add(ch);
        }
        String where = "";
        if (!"all".equals(langFilter)) {
            String name = langName(langFilter);
            if (!name.isEmpty()) where = name + " · ";
        }
        if (catFilter != null) where += catFilter + " · ";
        subtitle.setText(shown.size() + " of " + channels.size() + " channels"
                + (where.isEmpty() ? "" : "  ·  " + where)
                + (query.isEmpty() ? "" : "\"" + query + "\""));
        clearPill.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        styleLangPills();
        styleCatPills();
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void styleLangPills() {
        if (langPillsBox == null) return;
        for (int k = 0; k < langPillsBox.getChildCount(); k++) {
            stylePill(langPillsBox.getChildAt(k));
        }
    }

    private void styleCatPills() {
        if (catRow == null) return;
        for (int k = 0; k < catRow.getChildCount(); k++) {
            stylePill(catRow.getChildAt(k));
        }
    }

    /** Hover and selection both go solid white (like every other button);
     *  a selected pill additionally carries a checkmark. */
    private void stylePill(View pill) {
        String ptag = (String) pill.getTag();
        boolean selected = "".equals(ptag) ? catFilter == null
                : langFilter.equals(ptag)
                  || (catFilter != null && catFilter.equals(ptag));
        boolean focused = pill.hasFocus();
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(21));
        bg.setColor(selected || focused ? 0xFFFFFFFF : 0xE614161C);
        pill.setBackground(bg);
        TextView t = (TextView) pill;
        t.setTextColor(selected || focused ? 0xFF07080C : 0xFFFFFFFF);
        if (selected) {
            android.graphics.drawable.Drawable check = getResources()
                    .getDrawable(R.drawable.ic_check);
            int isz = dp(18);
            check.setBounds(0, 0, isz, isz);
            t.setCompoundDrawables(check, null, null, null);
            t.setCompoundDrawablePadding(dp(6));
            t.setCompoundDrawableTintList(
                    android.content.res.ColorStateList.valueOf(0xFF07080C));
        } else {
            t.setCompoundDrawables(null, null, null, null);
        }
    }

    // ------------------------------------------------------------- playback

    private void play(String url) {
        Intent p = new Intent(Intent.ACTION_VIEW);
        p.setDataAndType(Uri.parse(url), "video/*");
        p.setPackage("org.videolan.vlc");
        try {
            startActivity(p);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        .setDataAndType(Uri.parse(url), "video/*"));
            } catch (Exception e2) {
                Toast.makeText(this, "No video player found", Toast.LENGTH_SHORT).show();
            }
        }
    }

    // ------------------------------------------------------------- logos

    private void loadLogo(final String url, final ImageView view) {
        Bitmap cached = logoCache.get(url);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageBitmap(null);
        view.setTag(url);
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    InputStream in = c.getInputStream();
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 2;
                    bmp = BitmapFactory.decodeStream(in, null, o);
                    in.close();
                } catch (Exception ignored) {
                }
                if (bmp != null) logoCache.put(url, bmp);
                final Bitmap f = bmp;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (f != null && url.equals(view.getTag())) {
                            view.setImageBitmap(f);
                        }
                    }
                });
            }
        }).start();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ------------------------------------------------------------- adapter

    private class ChannelAdapter extends RecyclerView.Adapter<VH> {

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout card = new LinearLayout(LiveTvActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setClickable(true);
            card.setFocusable(true);
            card.setBackgroundResource(R.drawable.card_bg);

            FrameLayout logoFrame = new FrameLayout(LiveTvActivity.this);
            logoFrame.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(74)));
            ImageView logo = new ImageView(LiveTvActivity.this);
            logo.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            logo.setPadding(dp(8), dp(8), dp(8), dp(8));
            logoFrame.addView(logo);
            card.addView(logoFrame);

            TextView name = new TextView(LiveTvActivity.this);
            name.setGravity(Gravity.CENTER);
            name.setTextColor(0xFFFFFFFF);
            name.setTextSize(13);
            name.setTypeface(Fonts.regular(LiveTvActivity.this));
            name.setPadding(dp(4), dp(6), dp(4), dp(8));
            name.setMaxLines(2);
            card.addView(name, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(8), dp(8), dp(8), dp(8));
            card.setLayoutParams(lp);

            card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    GradientDrawable bg = (GradientDrawable) v.getBackground();
                    bg.setColor(hasFocus ? 0x33FFFFFF : 0x1414161C);
                    v.setScaleX(hasFocus ? 1.06f : 1f);
                    v.setScaleY(hasFocus ? 1.06f : 1f);
                }
            });
            return new VH(card, logo, name);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            final Channel ch = shown.get(position);
            holder.name.setText(ch.name);
            if (ch.logo != null && !ch.logo.isEmpty()) {
                loadLogo(ch.logo, holder.logo);
            } else {
                holder.logo.setImageBitmap(null);
                holder.logo.setTag(null);
            }
            holder.card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    play(ch.url);
                }
            });
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }
    }

    static class VH extends RecyclerView.ViewHolder {
        final LinearLayout card;
        final ImageView logo;
        final TextView name;

        VH(@NonNull View itemView, ImageView logo, TextView name) {
            super(itemView);
            card = (LinearLayout) itemView;
            this.logo = logo;
            this.name = name;
        }
    }
}
