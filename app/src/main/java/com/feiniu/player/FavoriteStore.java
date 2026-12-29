package com.feiniu.player;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * Legacy local favorite storage from app version 1.0.0.
 *
 * <p>Favorites now live on the NAS account (see {@link ApiClient#getFavorites()} and
 * {@link ApiClient#addFavorite(String)}). On the first launch after upgrading, any favorites left
 * in this legacy store are uploaded to the account once and then cleared, so existing users do not
 * lose the items they had starred locally.</p>
 */
public final class FavoriteStore {
    private static final String PREFS = "feiniu_favorites";
    private static final String KEY_ITEMS = "items";

    private FavoriteStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized List<FavoriteItem> getAll(Context context) {
        List<FavoriteItem> result = new ArrayList<>();
        String raw = prefs(context).getString(KEY_ITEMS, "[]");
        try {
            JSONArray array = new JSONArray(raw == null ? "[]" : raw);
            for (int i = 0; i < array.length(); i++) {
                FavoriteItem item = FavoriteItem.fromJson(array.optJSONObject(i));
                if (item != null) {
                    result.add(item);
                }
            }
        } catch (Exception ignored) {
            // Corrupt legacy data should never crash the app.
        }
        return result;
    }

    public static synchronized boolean hasLegacyFavorites(Context context) {
        return !getAll(context).isEmpty();
    }

    public static synchronized void clear(Context context) {
        prefs(context).edit().remove(KEY_ITEMS).commit();
    }

    /**
     * Uploads legacy local favorites to the server account. Returns true when there was something
     * to migrate and it completed (the local store is then cleared). On an ordinary network error
     * the legacy data is kept for a later retry; an expired session is propagated to the caller.
     */
    public static synchronized boolean migrateLegacyToServer(Context context, ApiClient api)
            throws ApiException {
        List<FavoriteItem> legacy = getAll(context);
        if (legacy.isEmpty()) {
            return false;
        }
        for (FavoriteItem item : legacy) {
            if (item.guid == null || item.guid.isEmpty()) {
                continue;
            }
            try {
                // PUT is idempotent, so partially completed migrations can be retried safely.
                api.addFavorite(item.guid);
            } catch (ApiException e) {
                if (e.isSessionExpired()) {
                    throw e;
                }
                return false;
            }
        }
        clear(context);
        return true;
    }
}
