package de.danoeh.antennapod.feature.highlight;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;

import java.io.File;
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
    private static final String PREF_CAN_EDIT = "de.danoeh.antennapod.feature.highlight.roam_can_edit";
    private static final String PREF_LEGACY_ACCOUNT = "de.danoeh.antennapod.feature.highlight.roam_account";
    private static final String PREF_LEGACY_SESSION_EXPIRED =
            "de.danoeh.antennapod.feature.highlight.roam_session_expired";
    private static final String LEGACY_SESSION_FILE = "roam_session";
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
        deleteLegacySession(context);
    }

    private static void deleteLegacySession(Context context) {
        prefs.edit().remove(PREF_LEGACY_ACCOUNT).remove(PREF_LEGACY_SESSION_EXPIRED).apply();
        new AtomicFile(new File(context.getNoBackupFilesDir(), LEGACY_SESSION_FILE)).delete();
    }

    public static String getApiToken() {
        return prefs.getString(PREF_API_TOKEN, null);
    }

    public static String getGraphName() {
        return prefs.getString(PREF_GRAPH_NAME, null);
    }

    public static boolean isConfigured() {
        String token = getApiToken();
        String graph = getGraphName();
        return token != null && !token.isEmpty() && graph != null && !graph.isEmpty();
    }

    public static boolean canEdit() {
        return prefs.getBoolean(PREF_CAN_EDIT, false);
    }

    static boolean canUpdate(String roamBlock) {
        return isConfigured() && canEdit() && roamBlock != null && roamBlock.startsWith(getGraphName() + "/");
    }

    static void connect(String graphName, String apiToken, boolean canEdit) {
        prefs.edit()
                .putString(PREF_GRAPH_NAME, normalizeGraphName(graphName))
                .putString(PREF_API_TOKEN, apiToken)
                .putBoolean(PREF_CAN_EDIT, canEdit)
                .apply();
    }

    static void disconnect() {
        prefs.edit().remove(PREF_GRAPH_NAME).remove(PREF_API_TOKEN).remove(PREF_CAN_EDIT).apply();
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
