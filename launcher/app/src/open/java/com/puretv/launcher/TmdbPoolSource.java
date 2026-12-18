package com.puretv.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The open edition's pool: built on the TV from TMDB discover, one language
 * at a time, with the user's own API key.
 *
 * <p>Each language contributes at most {@code perLang} titles - TV first,
 * films only when a language has fewer series - and the rolling one-year rule
 * is applied by the query. An optional OMDb pass fills in the IMDb score for
 * titles TMDB does not carry one for.
 */
final class TmdbPoolSource extends PoolSource {

    @Override
    void fill(Draw d) {
        try {
            String key = d.prefs().getString("tmdb_key", "");
            if (key.isEmpty()) {
                d.result.error = "Add your TMDB API key in PureTV Settings";
                return;
            }
            List<String> langs = d.store.poolLanguages();
            int perLang = d.store.perLanguage();
            Map<Integer, String> kindById = new HashMap<>();
            JSONArray pool = discoverPool(d, key, langs, perLang, kindById);
            d.result.updated = new java.text.SimpleDateFormat(
                    "yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                    .format(java.util.Calendar.getInstance(
                            java.util.TimeZone.getTimeZone("UTC")).getTime());
            drawPerLanguage(d, pool, langs, perLang);
            addImdbScores(d, key, kindById);
        } catch (Exception e) {
            d.result.error = e.getMessage() != null ? e.getMessage() : e.toString();
        }
    }

    @Override
    String aboutLine() {
        return "PureTV · the pool is built on the TV from TMDB with your own "
                + "key · twelve stills at most";
    }

    @Override
    boolean wantsUserKeys() {
        return true;
    }

    private JSONArray discoverPool(Draw d, String key, List<String> langs,
            int perLang, Map<Integer, String> kindById) throws Exception {
        String gte = (Calendar.getInstance().get(Calendar.YEAR) - 1) + "-01-01";
        JSONArray pool = new JSONArray();
        Set<Integer> seen = new HashSet<>();
        for (String lang : langs) {
            JSONArray series = new JSONArray();
            JSONArray films = new JSONArray();
            takeFromDiscover(d.store, key, "tv", lang, perLang, gte, series, seen, kindById);
            takeFromDiscover(d.store, key, "movie", lang, perLang, gte, films, seen, kindById);
            // Series and films alternate, so a language contributes a mix
            // instead of a wall of one kind; films carry the slots when a
            // language has nothing scripted in the window.
            for (int i = 0; i < perLang; i++) {
                if (i < series.length()) pool.put(series.get(i));
                if (i < films.length()) pool.put(films.get(i));
            }
        }
        return pool;
    }

    /** One discover page for one kind and language; returns how many titles
     *  it added to the pool. */
    private int takeFromDiscover(BackdropStore store, String key, String kind,
            String lang, int want, String gte, JSONArray pool, Set<Integer> seen,
            Map<Integer, String> kindById) throws Exception {
        if (want <= 0) return 0;
        String dateParam = kind.equals("tv")
                ? "first_air_date.gte" : "primary_release_date.gte";
        // Serials stay out of the pool: no soaps, reality, talk or news, and
        // only miniseries and scripted. Those filters are never dropped - a
        // bare query is what used to let daily soaps in whenever a language
        // had little scripted content in the window. All that relaxes is the
        // popularity bar.
        boolean tv = kind.equals("tv");
        String keepOut = tv ? "&without_genres=10763,10764,10766,10767&with_type=2%7C4" : "";
        String strict = keepOut + (tv ? "&vote_count.gte=25&vote_average.gte=6" : "");
        String base = BackdropStore.TMDB + "/discover/" + kind
                + "?api_key=" + key
                + "&with_original_language=" + lang
                + "&sort_by=popularity.desc"
                + "&" + dateParam + "=" + gte
                + "&include_adult=false";
        JSONArray results = discover(store, base + strict);
        if ((results == null || results.length() == 0) && !strict.equals(keepOut)) {
            results = discover(store, base + keepOut);
        }
        if (results == null) return 0;
        int got = 0;
        for (int i = 0; i < results.length() && got < want; i++) {
            JSONObject e = results.optJSONObject(i);
            if (e == null) continue;
            int id = e.optInt("id", 0);
            String path = e.optString("backdrop_path", "");
            if (id == 0 || path.isEmpty() || seen.contains(id)) continue;
            seen.add(id);
            String date = kind.equals("tv")
                    ? e.optString("first_air_date", "")
                    : e.optString("release_date", "");
            int y = 0;
            try { y = Integer.parseInt(date.substring(0, 4)); } catch (Exception ignored) {}
            JSONObject o = new JSONObject();
            o.put("title", kind.equals("tv")
                    ? e.optString("name", "") : e.optString("title", ""));
            o.put("tmdb_id", id);
            o.put("kind", kind);
            o.put("language", lang);
            o.put("year", y);
            o.put("backdrop", "https://image.tmdb.org/t/p/w1280" + path);
            o.put("tmdb_score", e.optDouble("vote_average", 0));
            // No "service": TMDB is not a streaming service, and the caption
            // should not advertise the language code.
            pool.put(o);
            kindById.put(id, kind);
            got++;
        }
        return got;
    }

    /**
     * Fill the gallery from the TMDB pool, round robin over the chosen
     * languages so the mix stays even, each language contributing at most
     * {@code perLang} titles, twelve in total.
     */
    private void drawPerLanguage(Draw d, JSONArray pool, List<String> langs, int perLang) {
        Map<String, List<JSONObject>> byLang = new LinkedHashMap<>();
        for (String lang : langs) byLang.put(lang, new ArrayList<JSONObject>());
        int minYear = Calendar.getInstance().get(Calendar.YEAR) - 1;
        Set<String> drawnTitles = new HashSet<>();
        for (BackdropStore.Item it : d.items) drawnTitles.add(it.title);
        for (int i = 0; i < pool.length(); i++) {
            JSONObject o = pool.optJSONObject(i);
            if (o == null || o.optInt("year", 0) < minYear) continue;
            List<JSONObject> q = byLang.get(o.optString("language", ""));
            if (q != null) q.add(o);
        }

        int[] next = new int[langs.size()];
        for (int round = 0; round < perLang
                && d.items.size() < BackdropStore.POOL_TARGET; round++) {
            for (int li = 0; li < langs.size()
                    && d.items.size() < BackdropStore.POOL_TARGET; li++) {
                List<JSONObject> q = byLang.get(langs.get(li));
                if (q == null) continue;
                while (next[li] < q.size()) {
                    JSONObject o = q.get(next[li]++);
                    if (drawnTitles.contains(o.optString("title", ""))) continue;
                    if (d.drawItem(o)) {
                        drawnTitles.add(o.optString("title", ""));
                        break;
                    }
                }
            }
        }
    }

    private JSONArray discover(BackdropStore store, String url) {
        try {
            return new JSONObject(store.httpGet(url + "&page=1")).optJSONArray("results");
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * The optional OMDb pass. The IMDb id and the rating are cached per
     * title, so a refresh only asks TMDB and OMDb about titles it has never
     * seen.
     */
    private void addImdbScores(Draw d, String tmdbKey, Map<Integer, String> kindById) {
        String omdbKey = d.prefs().getString("omdb_key", "");
        if (omdbKey.isEmpty()) return;
        for (BackdropStore.Item it : d.items) {
            if (it.tmdbId == 0 || !it.imdb.isEmpty()) continue;
            try {
                String imdbId = d.prefs().getString("imdb_id_" + it.tmdbId, "");
                if (imdbId.isEmpty()) {
                    String kind = kindById.containsKey(it.tmdbId)
                            ? kindById.get(it.tmdbId) : "tv";
                    JSONObject ids = new JSONObject(d.store.httpGet(
                            BackdropStore.TMDB + "/" + kind
                                    + "/" + it.tmdbId + "/external_ids?api_key="
                                    + tmdbKey));
                    imdbId = ids.optString("imdb_id", "");
                    if (imdbId.isEmpty()) continue;
                    d.prefs().edit().putString("imdb_id_" + it.tmdbId, imdbId).apply();
                }
                String cached = d.prefs().getString("imdb_score_" + imdbId, "");
                if (!cached.isEmpty()) {
                    it.imdb = cached;
                    continue;
                }
                JSONObject om = new JSONObject(d.store.httpGet(
                        BackdropStore.OMDB + "?i=" + imdbId + "&apikey=" + omdbKey));
                double v = om.optDouble("imdb_Rating", 0);
                if (v > 0) {
                    it.imdb = BackdropStore.score1(v);
                    d.prefs().edit()
                            .putString("imdb_score_" + imdbId, it.imdb).apply();
                }
            } catch (Exception ignored) {
            }
        }
    }
}
