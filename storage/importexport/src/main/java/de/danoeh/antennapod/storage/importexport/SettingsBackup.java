package de.danoeh.antennapod.storage.importexport;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

class SettingsBackup {
    private static final String DEFAULT_PREFERENCES = "default";
    private static final List<String> PREFERENCE_FILES = Arrays.asList(
            DEFAULT_PREFERENCES, "MainActivityPrefs", "NavDrawerPrefs", "SwipeActionsPrefs", "SleepTimerDialog",
            "PrefHomeFragment", "PrefNewEpisodesFragment", "PrefAllEpisodesFragment", "QueueFragment",
            "SubscriptionFragment", "StatisticsActivityPrefs", "CountryRegionPrefs", "ShareDialog", "app_version");
    private static final Set<String> KEYS_KEPT_ON_DEVICE = new HashSet<>(Arrays.asList(
            "prefDataFolder", "prefAutomaticExportFolder", "prefAutomaticDatabaseExport",
            "prefProxyType", "prefProxyHost", "prefProxyPort", "prefProxyUser", "prefProxyPassword",
            "prefParentalControlPassword", "prefParentalControlEnabled", "prefParentalControlRequireSubscribe"));
    private static final String PLAYBACK_STATE_PREFIX = "de.danoeh.antennapod.preferences.";

    private static final String JSON_TYPE = "type";
    private static final String JSON_VALUE = "value";
    private static final String TYPE_BOOLEAN = "boolean";
    private static final String TYPE_INT = "int";
    private static final String TYPE_LONG = "long";
    private static final String TYPE_FLOAT = "float";
    private static final String TYPE_STRING = "string";
    private static final String TYPE_STRING_SET = "string_set";

    private final Map<String, Map<String, Object>> files;

    private SettingsBackup(Map<String, Map<String, Object>> files) {
        this.files = files;
    }

    static JSONObject export(Context context) throws JSONException {
        JSONObject result = new JSONObject();
        for (String file : PREFERENCE_FILES) {
            JSONObject entries = new JSONObject();
            for (Map.Entry<String, ?> entry : getPreferences(context, file).getAll().entrySet()) {
                if (isTransferable(file, entry.getKey()) && entry.getValue() != null) {
                    entries.put(entry.getKey(), toJson(entry.getValue()));
                }
            }
            result.put(file, entries);
        }
        return result;
    }

    static SettingsBackup parse(JSONObject json) throws JSONException {
        Map<String, Map<String, Object>> files = new HashMap<>();
        for (String file : PREFERENCE_FILES) {
            JSONObject entries = json.optJSONObject(file);
            if (entries == null) {
                continue;
            }
            Map<String, Object> values = new HashMap<>();
            for (Iterator<String> keys = entries.keys(); keys.hasNext(); ) {
                String key = keys.next();
                if (isTransferable(file, key)) {
                    values.put(key, fromJson(entries.getJSONObject(key)));
                }
            }
            files.put(file, values);
        }
        return new SettingsBackup(files);
    }

    void restore(Context context) throws IOException {
        for (Map.Entry<String, Map<String, Object>> file : files.entrySet()) {
            SharedPreferences preferences = getPreferences(context, file.getKey());
            SharedPreferences.Editor editor = preferences.edit();
            for (String key : preferences.getAll().keySet()) {
                if (!isKeptOnDevice(file.getKey(), key)) {
                    editor.remove(key);
                }
            }
            for (Map.Entry<String, Object> entry : file.getValue().entrySet()) {
                put(editor, entry.getKey(), entry.getValue());
            }
            if (!editor.commit()) {
                throw new IOException("Unable to store settings");
            }
        }
    }

    private static SharedPreferences getPreferences(Context context, String file) {
        String name = DEFAULT_PREFERENCES.equals(file) ? context.getPackageName() + "_preferences" : file;
        return context.getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    private static boolean isTransferable(String file, String key) {
        return !isKeptOnDevice(file, key)
                && !(DEFAULT_PREFERENCES.equals(file) && key.startsWith(PLAYBACK_STATE_PREFIX));
    }

    private static boolean isKeptOnDevice(String file, String key) {
        return DEFAULT_PREFERENCES.equals(file) && KEYS_KEPT_ON_DEVICE.contains(key);
    }

    private static JSONObject toJson(Object value) throws JSONException {
        if (value instanceof Boolean) {
            return typed(TYPE_BOOLEAN, value);
        } else if (value instanceof Integer) {
            return typed(TYPE_INT, value);
        } else if (value instanceof Long) {
            return typed(TYPE_LONG, value);
        } else if (value instanceof Float) {
            return typed(TYPE_FLOAT, value.toString());
        } else if (value instanceof String) {
            return typed(TYPE_STRING, value);
        } else if (value instanceof Set) {
            return typed(TYPE_STRING_SET, new JSONArray((Set<?>) value));
        }
        throw new JSONException("Unsupported setting type " + value.getClass());
    }

    private static JSONObject typed(String type, Object value) throws JSONException {
        return new JSONObject().put(JSON_TYPE, type).put(JSON_VALUE, value);
    }

    private static Object fromJson(JSONObject json) throws JSONException {
        String type = json.getString(JSON_TYPE);
        switch (type) {
            case TYPE_BOOLEAN:
                return json.getBoolean(JSON_VALUE);
            case TYPE_INT:
                return json.getInt(JSON_VALUE);
            case TYPE_LONG:
                return json.getLong(JSON_VALUE);
            case TYPE_FLOAT:
                return (float) json.getDouble(JSON_VALUE);
            case TYPE_STRING:
                return json.getString(JSON_VALUE);
            case TYPE_STRING_SET:
                Set<String> values = new HashSet<>();
                JSONArray array = json.getJSONArray(JSON_VALUE);
                for (int i = 0; i < array.length(); i++) {
                    values.add(array.getString(i));
                }
                return values;
            default:
                throw new JSONException("Unknown setting type " + type);
        }
    }

    @SuppressWarnings("unchecked")
    private static void put(SharedPreferences.Editor editor, String key, Object value) {
        if (value instanceof Boolean) {
            editor.putBoolean(key, (Boolean) value);
        } else if (value instanceof Integer) {
            editor.putInt(key, (Integer) value);
        } else if (value instanceof Long) {
            editor.putLong(key, (Long) value);
        } else if (value instanceof Float) {
            editor.putFloat(key, (Float) value);
        } else if (value instanceof String) {
            editor.putString(key, (String) value);
        } else {
            editor.putStringSet(key, (Set<String>) value);
        }
    }
}
