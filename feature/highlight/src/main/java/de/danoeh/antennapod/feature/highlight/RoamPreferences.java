package de.danoeh.antennapod.feature.highlight;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public abstract class RoamPreferences {
    private static final String PREF_NAME = "roam";
    private static final String PREF_API_TOKEN = "de.danoeh.antennapod.feature.highlight.roam_token";
    private static final String PREF_GRAPH_NAME = "de.danoeh.antennapod.feature.highlight.roam_graph";
    private static final String PREF_INITIALIZED_PAGES =
            "de.danoeh.antennapod.feature.highlight.roam_initialized_pages";
    private static final String PREF_INITIALIZED_GRAPH_PAGES =
            "de.danoeh.antennapod.feature.highlight.roam_initialized_graph_pages";
    private static final String PREF_ACCOUNT = "de.danoeh.antennapod.feature.highlight.roam_account";
    private static final String PREF_SESSION_EXPIRED = "de.danoeh.antennapod.feature.highlight.roam_session_expired";
    private static final Pattern GRAPH_URL = Pattern.compile("#/(?:app|offline)/([^/?]+)");

    private static SharedPreferences prefs;

    public static void init(Context context) {
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        Set<String> legacyPages = prefs.getStringSet(PREF_INITIALIZED_PAGES, null);
        if (legacyPages != null && getGraphName() != null) {
            for (String podcastName : legacyPages) {
                markPageInitialized(getGraphName(), podcastName);
            }
            prefs.edit().remove(PREF_INITIALIZED_PAGES).apply();
        }
    }

    public static String getApiToken() {
        return prefs.getString(PREF_API_TOKEN, null);
    }

    public static void setApiToken(String token) {
        prefs.edit().putString(PREF_API_TOKEN, token).apply();
    }

    public static String getGraphName() {
        return prefs.getString(PREF_GRAPH_NAME, null);
    }

    public static void setGraphName(String graphName) {
        prefs.edit().putString(PREF_GRAPH_NAME, normalizeGraphName(graphName)).apply();
    }

    public static boolean isConfigured() {
        String token = getApiToken();
        String graph = getGraphName();
        return (getAccount() != null || (token != null && !token.isEmpty())) && graph != null && !graph.isEmpty();
    }

    public static String getAccount() {
        return prefs.getString(PREF_ACCOUNT, null);
    }

    static void setAccount(String email) {
        prefs.edit().putString(PREF_ACCOUNT, email).remove(PREF_SESSION_EXPIRED).apply();
    }

    public static boolean isSessionExpired() {
        return prefs.getBoolean(PREF_SESSION_EXPIRED, false);
    }

    static void setSessionExpired() {
        prefs.edit().putBoolean(PREF_SESSION_EXPIRED, true).apply();
    }

    static String normalizeGraphName(String input) {
        Matcher matcher = GRAPH_URL.matcher(input);
        return matcher.find() ? matcher.group(1) : input.trim();
    }

    static boolean isPageInitialized(String graphName, String podcastName) {
        return prefs.getStringSet(PREF_INITIALIZED_GRAPH_PAGES, new HashSet<>())
                .contains(graphName + "/" + podcastName);
    }

    static void markPageInitialized(String graphName, String podcastName) {
        Set<String> pages = new HashSet<>(prefs.getStringSet(PREF_INITIALIZED_GRAPH_PAGES, new HashSet<>()));
        pages.add(graphName + "/" + podcastName);
        prefs.edit().putStringSet(PREF_INITIALIZED_GRAPH_PAGES, pages).apply();
    }
}
