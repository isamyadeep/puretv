package com.puretv.launcher;

import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where an edition's recommendation pool comes from.
 *
 * <p>Each flavor compiles one implementation from its own source set
 * ({@code src/open}, {@code src/full}), so an edition only ever contains the
 * code it actually runs. Everything the two share - the gallery, likes and
 * dislikes, the image cache - stays in {@link BackdropStore}.
 */
abstract class PoolSource {

    /** What a source draws into, and the shared drawing helper it needs. */
    static final class Draw {
        final BackdropStore store;
        final BackdropStore.Result result;
        final List<BackdropStore.Item> items;
        final Set<String> usedFiles;
        final Set<Integer> usedIds;
        final Map<String, BackdropStore.Item> oldByTitle;
        final Set<String> disliked;

        Draw(BackdropStore store, BackdropStore.Result result,
                List<BackdropStore.Item> items, Set<String> usedFiles,
                Set<Integer> usedIds, Map<String, BackdropStore.Item> oldByTitle,
                Set<String> disliked) {
            this.store = store;
            this.result = result;
            this.items = items;
            this.usedFiles = usedFiles;
            this.usedIds = usedIds;
            this.oldByTitle = oldByTitle;
            this.disliked = disliked;
        }

        SharedPreferences prefs() {
            return store.prefs;
        }

        /** Draw one title into the gallery, downloading its still if needed. */
        boolean drawItem(JSONObject o) {
            return store.drawFeedItem(o, items, usedFiles, oldByTitle, disliked,
                    usedIds, result);
        }
    }

    /** Fill {@code draw.items}. Sets {@code draw.result.error} on failure. */
    abstract void fill(Draw draw);

    /** One line for the Settings about row. */
    abstract String aboutLine();

    /** Whether Settings shows the API key and language rows. */
    boolean wantsUserKeys() {
        return false;
    }
}
