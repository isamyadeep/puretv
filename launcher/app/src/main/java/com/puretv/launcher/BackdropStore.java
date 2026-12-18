package com.puretv.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * The recommendation wallpaper.
 *
 * <p>The pool itself comes from the edition's {@link PoolSource}: every
 * edition draws the same number of stills in the same shape, and only the
 * place the titles come from differs. This class owns everything around that
 * - the gallery on disk, the still downloads, and the likes and dislikes
 * that decide what may be shown again.
 *
 * <p>Titles the user liked are pinned and survive every refresh. Titles the
 * user disliked are never shown again; the gaps they leave are backfilled,
 * so the gallery stays full.
 */
public class BackdropStore {

    private static final String TAG = "PureTV";

    private static final String PREFS = "puretv";
    private static final String KEY_CAPTION = "backdrop_caption";
    private static final String KEY_DISLIKED = "backdrop_disliked";
    private static final String KEY_LIKED = "backdrop_liked";

    private static final String CACHE_DIR = "backdrops";
    static final String TMDB = "https://api.themoviedb.org/3";
    static final String OMDB = "https://www.omdbapi.com/";
    private static final String GALLERY_FILE = "gallery.json";

    /** Twelve stills at most, whichever languages the user picked. */
    /**
     * How many stills the pool holds, shared out across the chosen languages.
     * A cap rather than a target: one title per language per round, as far as
     * twelve. Seven languages means five of them get two and two get one.
     */
    public static final int POOL_TARGET = 12;

    /** Indian regional languages the pool can draw from, in the
     *  order the picker shows them. */
    public static final String[][] LANGUAGES = {
            {"bn", "Bengali"},
            {"hi", "Hindi"},
            {"ta", "Tamil"},
            {"te", "Telugu"},
            {"ml", "Malayalam"},
            {"kn", "Kannada"},
            {"mr", "Marathi"},
            {"gu", "Gujarati"},
            {"pa", "Punjabi"},
            {"ur", "Urdu"},
            {"as", "Assamese"},
            {"or", "Odia"},
    };

    private static final String KEY_LANGS = "wp_langs";
    private static final String KEY_PER_LANG = "wp_per_lang";
    private static final String DEFAULT_LANGS = "bn,hi";
    private static final int DEFAULT_PER_LANG = 6;

    /** The languages the public pool draws from, in the picker's order. */
    public List<String> poolLanguages() {
        List<String> out = splitCsv(prefs.getString(KEY_LANGS, DEFAULT_LANGS));
        List<String> known = new ArrayList<>();
        for (String[] l : LANGUAGES) {
            if (out.contains(l[0])) known.add(l[0]);
        }
        if (known.isEmpty()) known.add("bn");
        return known;
    }

    public void setPoolLanguages(List<String> langs) {
        Set<String> chosen = new HashSet<>();
        StringBuilder sb = new StringBuilder();
        for (String[] l : LANGUAGES) {
            if (!langs.contains(l[0]) || !chosen.add(l[0])) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(l[0]);
        }
        prefs.edit().putString(KEY_LANGS,
                sb.length() == 0 ? "bn" : sb.toString()).apply();
    }

    /** How many stills each chosen language may contribute. */
    public int perLanguage() {
        int n = prefs.getInt(KEY_PER_LANG, DEFAULT_PER_LANG);
        return n < 1 ? 1 : Math.min(n, POOL_TARGET);
    }

    public void setPerLanguage(int n) {
        prefs.edit().putInt(KEY_PER_LANG, n < 1 ? 1 : Math.min(n, POOL_TARGET)).apply();
    }

    /** "Bengali + Hindi" for a settings row. */
    public String poolLanguagesLabel() {
        StringBuilder sb = new StringBuilder();
        for (String code : poolLanguages()) {
            for (String[] l : LANGUAGES) {
                if (!l[0].equals(code)) continue;
                if (sb.length() > 0) sb.append(" + ");
                sb.append(l[1]);
            }
        }
        return sb.toString();
    }

    /** One recommendation still. */
    public static class Item {
        public String file;
        public String title;
        public String imdb = "";
        public String tmdb = "";
        public String provider = "";
        public int tmdbId;
        public int year;

        /**
         * The caption. One rating is shown: the IMDb one when there is one,
         * otherwise the TMDB one.
         */
        public String caption() {
            StringBuilder sb = new StringBuilder(title);
            if (year > 0) sb.append(" (").append(year).append(")");
            if (!imdb.isEmpty()) {
                sb.append("  ·  IMDb ").append(imdb);
            } else if (!tmdb.isEmpty()) {
                sb.append("  ·  TMDB ").append(tmdb);
            }
            if (!provider.isEmpty() && !provider.startsWith("TMDB ")) {
                sb.append("  ·  ").append(provider);
            }
            return sb.toString();
        }
    }

    private final Context ctx;
    final SharedPreferences prefs;

    public BackdropStore(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = this.ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** One line describing where this edition's pool comes from. */
    public String aboutLine() {
        return PoolSourceFactory.create().aboutLine();
    }

    /** The caption of the still that is on screen right now. */
    public String currentCaption() {
        Item it = currentItem();
        if (it != null) return it.caption();
        return caption();
    }

    public String caption() {
        return prefs.getString(KEY_CAPTION, "");
    }

    public void setCaption(String c) {
        prefs.edit().putString(KEY_CAPTION, c).apply();
    }

    // ------------------------------------------------------------- likes

    /** Titles the user liked. They are pinned and survive every refresh. */
    public String getLiked() {
        return prefs.getString(KEY_LIKED, "");
    }

    /** Pin a title, so it keeps its place in the pool across refreshes. */
    public void addLiked(String title) {
        if (title == null || title.isEmpty()) return;
        Set<String> set = new HashSet<>(splitCsv(getLiked()));
        set.add(title);
        prefs.edit().putString(KEY_LIKED, joinCsv(set)).apply();
    }

    public void clearLiked() {
        prefs.edit().putString(KEY_LIKED, "").apply();
    }

    /** Undo every dismissal, so those titles can be offered again. */
    public void clearDisliked() {
        prefs.edit().putString(KEY_DISLIKED, "").apply();
    }

    /** Titles the user dismissed. They are never offered again. */
    public String getDisliked() {
        return prefs.getString(KEY_DISLIKED, "");
    }

    public void addDisliked(String title) {
        if (title == null || title.isEmpty()) return;
        Set<String> set = new HashSet<>(splitCsv(getDisliked()));
        set.add(title);
        prefs.edit().putString(KEY_DISLIKED, joinCsv(set)).apply();
    }

    private static List<String> splitCsv(String csv) {
        List<String> out = new ArrayList<>();
        if (csv == null) return out;
        for (String s : csv.split(",")) {
            s = s.trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private static String joinCsv(Set<String> set) {
        StringBuilder sb = new StringBuilder();
        for (String s : set) {
            if (sb.length() > 0) sb.append(',');
            sb.append(s);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------- gallery

    public File cacheDir() {
        File d = new File(ctx.getFilesDir(), CACHE_DIR);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public File galleryFile() {
        return new File(cacheDir(), GALLERY_FILE);
    }

    private JSONObject gallery() {
        File f = galleryFile();
        if (!f.exists()) return null;
        try {
            return new JSONObject(new String(readFile(f), "UTF-8"));
        } catch (Throwable t) {
            Log.w(TAG, "gallery unreadable", t);
            return null;
        }
    }

    private void saveGallery(int current, List<Item> items) {
        try {
            JSONArray arr = new JSONArray();
            for (Item it : items) {
                JSONObject o = new JSONObject();
                o.put("file", it.file);
                o.put("title", it.title);
                o.put("imdb", it.imdb);
                o.put("tmdb", it.tmdb);
                o.put("provider", it.provider);
                o.put("tmdbId", it.tmdbId);
                o.put("year", it.year);
                arr.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("current", current);
            root.put("items", arr);
            writeFile(galleryFile(), root.toString().getBytes("UTF-8"));
        } catch (Throwable t) {
            Log.w(TAG, "gallery write failed", t);
        }
    }

    private List<Item> itemsOf(JSONObject g) {
        List<Item> out = new ArrayList<>();
        if (g == null) return out;
        JSONArray arr = g.optJSONArray("items");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Item it = new Item();
            it.file = o.optString("file", "");
            it.title = o.optString("title", "");
            it.imdb = o.optString("imdb", "");
            it.tmdb = o.optString("tmdb", "");
            it.provider = o.optString("provider", "");
            it.tmdbId = o.optInt("tmdbId", 0);
            it.year = o.optInt("year", 0);
            if (!it.file.isEmpty()) out.add(it);
        }
        return out;
    }

    private int currentOf(JSONObject g) {
        return g == null ? 0 : g.optInt("current", 0);
    }

    /** The still that is on screen right now. */
    public Item currentItem() {
        JSONObject g = gallery();
        List<Item> items = itemsOf(g);
        if (items.isEmpty()) return null;
        int c = currentOf(g);
        if (c < 0 || c >= items.size()) c = 0;
        return items.get(c);
    }

    public Bitmap loadCurrentBitmap() {
        Item it = currentItem();
        if (it == null) return null;
        return decode(new File(cacheDir(), it.file));
    }

    public int poolSize() {
        return itemsOf(gallery()).size();
    }

    /** Step to the next still in the pool. */
    public Bitmap advance() {
        JSONObject g = gallery();
        List<Item> items = itemsOf(g);
        if (items.size() < 2) return null;
        int c = currentOf(g);
        int next = (c + 1) % items.size();
        Item it = items.get(next);
        Bitmap bmp = decode(new File(cacheDir(), it.file));
        if (bmp == null) return null;
        saveGallery(next, items);
        setCaption(it.caption());
        return bmp;
    }

    /**
     * Remove the still that is on screen and move on to the next one.
     */
    public Bitmap removeCurrent() {
        JSONObject g = gallery();
        List<Item> items = itemsOf(g);
        if (items.isEmpty()) return null;

        int c = currentOf(g);
        if (c < 0 || c >= items.size()) c = 0;
        Item gone = items.remove(c);

        addDisliked(gone.title);

        File f = new File(cacheDir(), gone.file);
        if (f.exists()) f.delete();

        if (items.isEmpty()) {
            saveGallery(0, items);
            return null;
        }

        int next = (c >= items.size()) ? 0 : c;
        saveGallery(next, items);
        setCaption(items.get(next).caption());
        return decode(new File(cacheDir(), items.get(next).file));
    }

    /** Delete every cached still except the one on screen. */
    public int pruneOld() {
        JSONObject g = gallery();
        List<Item> items = itemsOf(g);
        if (items.isEmpty()) return 0;

        int c = currentOf(g);
        if (c < 0 || c >= items.size()) c = 0;
        Item keep = items.get(c);

        int deleted = 0;
        for (Item it : items) {
            if (it.file.equals(keep.file)) continue;
            File f = new File(cacheDir(), it.file);
            if (f.exists() && f.delete()) deleted++;
        }

        List<Item> remaining = new ArrayList<>();
        remaining.add(keep);
        saveGallery(0, remaining);
        return deleted;
    }

    // ------------------------------------------------------------- network

    /** Result of a fetch. */
    public static class Result {
        public boolean ok;
        public String error;
        public int downloaded;
        public String updated = "";
    }

    /**
     * Fetch a fresh pool from the feed. Runs on a worker thread.
     *
     * <p>The feed publishes more than one TV needs (12+8+4). Each TV draws
     * its own random 6+4+2 from it - dislikes are never drawn - and the
     * feed's candidates backfill whatever a dislike or a thin bucket leaves
     * open, so the gallery always shows twelve. Liked titles are pinned
     * first and keep their images; a title shown before reuses its image.
     */
    public Result fetchPool() {
        Result r = new Result();
        try {
            Set<String> liked = new HashSet<>(splitCsv(getLiked()));
            Set<String> disliked = new HashSet<>(splitCsv(getDisliked()));

            Map<Integer, String> kindById = new HashMap<>();
            List<Item> items = new ArrayList<>();
            Set<String> usedFiles = new HashSet<>();
            Set<Integer> usedIds = new HashSet<>();
            Map<String, Item> oldByTitle = new LinkedHashMap<>();
            for (Item it : itemsOf(gallery())) {
                oldByTitle.put(it.title, it);
                if (it.tmdbId > 0) usedIds.add(it.tmdbId);
            }

            // Pinned titles keep their images and come first.
            for (Item it : itemsOf(gallery())) {
                if (liked.contains(it.title) && !items.contains(it)) {
                    items.add(it);
                    usedFiles.add(it.file);
                    if (it.tmdbId > 0) usedIds.add(it.tmdbId);
                }
            }

            PoolSourceFactory.create().fill(new PoolSource.Draw(
                    this, r, items, usedFiles, usedIds, oldByTitle, disliked));

            if (items.isEmpty()) {
                r.error = "No images downloaded";
                return r;
            }

            for (Item it : itemsOf(gallery())) {
                if (usedFiles.contains(it.file)) continue;
                File f = new File(cacheDir(), it.file);
                if (f.exists()) f.delete();
            }

            saveGallery(0, items);
            setCaption(items.get(0).caption());
            r.ok = true;
            return r;

        } catch (Throwable t) {
            Log.e(TAG, "backdrop fetch failed", t);
            r.error = t.getMessage() != null ? t.getMessage() : t.toString();
            return r;
        }
    }

    /**
     * Draw one title into the gallery: skip dislikes and titles already in,
     * reuse the cached image when the title was shown before, download the
     * backdrop otherwise. Returns false when the title cannot be drawn.
     */
    boolean drawFeedItem(JSONObject o, List<Item> items, Set<String> usedFiles,
            Map<String, Item> oldByTitle, Set<String> disliked, Set<Integer> usedIds, Result r) {
        String title = o.optString("title", "");
        String backdrop = o.optString("backdrop", "");
        if (title.isEmpty() || !backdrop.startsWith("http")) return false;
        if (disliked.contains(title)) return false;
        int id = o.optInt("tmdb_id", 0);

        Item existing = oldByTitle.get(title);
        if (existing != null && existing.file != null
                && new File(cacheDir(), existing.file).exists()
                && !usedFiles.contains(existing.file)) {
            // Same title as before, so it keeps its image.
            existing.imdb = score1(o.optDouble("imdb_score", 0));
            existing.tmdb = score1(o.optDouble("tmdb_score", 0));
            existing.provider = o.optString("service", existing.provider);
            existing.year = o.optInt("year", existing.year);
            items.add(existing);
            usedFiles.add(existing.file);
            if (id > 0) usedIds.add(id);
            return true;
        }

        // A fresh download must not duplicate a tmdb id already in the
        // gallery (reuses above are the same title coming back, so they
        // are exempt from this check).
        if (id > 0 && usedIds.contains(id)) return false;

        String name = "img_" + System.currentTimeMillis() + "_" + items.size() + ".jpg";
        byte[] img;
        try {
            img = httpGetBytes(backdrop);
            if (img == null || img.length == 0) return false;
            writeFile(new File(cacheDir(), name), img);
        } catch (Exception e) {
            Log.w(TAG, "backdrop download failed: " + title, e);
            return false;
        }

        Item it = new Item();
        it.file = name;
        it.title = title;
        it.imdb = score1(o.optDouble("imdb_score", 0));
        it.tmdb = score1(o.optDouble("tmdb_score", 0));
        it.provider = o.optString("service", "");
        it.tmdbId = id;
        it.year = o.optInt("year", 0);
        items.add(it);
        usedFiles.add(name);
        if (id > 0) usedIds.add(id);
        r.downloaded++;
        return true;
    }

    /** A score as a one-decimal string, or "" when the feed has none. */
    static String score1(double v) {
        if (v <= 0) return "";
        return String.format(Locale.US, "%.1f", v);
    }

    // ------------------------------------------------------------- files

    private Bitmap decode(File f) {
        if (!f.exists() || f.length() == 0) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;   // half the RAM, no alpha needed
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        } catch (Throwable t) {
            Log.w(TAG, "bitmap decode failed", t);
            return null;
        }
    }

    private static byte[] readFile(File f) throws Exception {
        InputStream in = new BufferedInputStream(new java.io.FileInputStream(f));
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toByteArray();
    }

    private static void writeFile(File f, byte[] data) throws Exception {
        FileOutputStream fos = new FileOutputStream(f);
        try {
            fos.write(data);
            fos.flush();
        } finally {
            fos.close();
        }
    }

    String httpGet(String url) throws Exception {
        byte[] b = httpGetBytes(url);
        if (b == null) return "{}";
        return new String(b, "UTF-8");
    }

    byte[] httpGetBytes(String urlStr) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("Accept", "application/json,image/*");
            conn.setRequestProperty("User-Agent", "PureTV/1.1");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                Log.w(TAG, "http " + code + " for " + urlStr);
                return null;
            }
            InputStream in = new BufferedInputStream(conn.getInputStream());
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return bos.toByteArray();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
