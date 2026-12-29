package com.feiniu.player;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/** Persists the server, username and session token. The password is never stored. */
public final class SessionManager {
    private static final String PREFS = "feiniu_session";
    private static final String KEY_SERVER = "server";
    private static final String KEY_USERNAME = "username";
    private static final String KEY_TOKEN = "token";

    private SessionManager() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String getServer(Context context) {
        String value = prefs(context).getString(KEY_SERVER, "");
        return value == null || value.isEmpty() ? ApiClient.DEFAULT_SERVER : value;
    }

    public static String getUsername(Context context) {
        String value = prefs(context).getString(KEY_USERNAME, "");
        return value == null || value.isEmpty() ? ApiClient.DEFAULT_USERNAME : value;
    }

    public static String getToken(Context context) {
        String value = prefs(context).getString(KEY_TOKEN, "");
        return value == null ? "" : value;
    }

    public static boolean isLoggedIn(Context context) {
        return !getToken(context).isEmpty();
    }

    public static void saveLogin(Context context, String server, String username, String token) {
        prefs(context).edit()
                .putString(KEY_SERVER, ApiClient.normalizeServer(server))
                .putString(KEY_USERNAME, username == null ? "" : username.trim())
                .putString(KEY_TOKEN, token == null ? "" : token)
                .commit();
    }

    /** Keeps server + username so the login form can be prefilled next time. */
    public static void clearToken(Context context) {
        prefs(context).edit().remove(KEY_TOKEN).commit();
    }

    public static ApiClient api(Context context) {
        return new ApiClient(getServer(context), getToken(context));
    }

    /** Clears an invalid session and sends the user back to the login screen. */
    public static void expire(Context context, String message) {
        clearToken(context);
        Intent intent = new Intent(context, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        intent.putExtra(LoginActivity.EXTRA_MESSAGE, message);
        context.startActivity(intent);
        if (context instanceof Activity) {
            ((Activity) context).finish();
        }
    }
}
