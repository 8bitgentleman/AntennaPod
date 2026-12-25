package de.danoeh.antennapod.feature.highlight;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

public abstract class WhisperPreferences {
    static final String PREF_MODEL = "pref_whisper_model";
    static final String PREF_LOOKBACK_SEC = "pref_whisper_lookback";
    static final String PREF_CAPTURE_SOUND = "pref_highlight_capture_sound";
    static final String PREF_CAPTURE_VIBRATION = "pref_highlight_capture_vibration";

    public static final String MODEL_TINY = "tiny";
    public static final String MODEL_BASE = "base";
    public static final String MODEL_PARAKEET = "parakeet";

    public static final int DEFAULT_LOOKBACK_SEC = 60;
    public static final int MIN_LOOKBACK_SEC = 15;
    public static final int MAX_LOOKBACK_SEC = 300;

    private static SharedPreferences prefs;

    public static void init(Context context) {
        prefs = PreferenceManager.getDefaultSharedPreferences(context);
        ModelDownloadManager.deleteLegacyModels(context);
    }

    public static String getWhisperModel() {
        return prefs.getString(PREF_MODEL, MODEL_BASE);
    }

    public static boolean isCaptureSoundEnabled() {
        return prefs.getBoolean(PREF_CAPTURE_SOUND, true);
    }

    public static boolean isCaptureVibrationEnabled() {
        return prefs.getBoolean(PREF_CAPTURE_VIBRATION, true);
    }

    public static int getLookbackSec() {
        int lookbackSec = prefs.getInt(PREF_LOOKBACK_SEC, DEFAULT_LOOKBACK_SEC);
        return Math.max(MIN_LOOKBACK_SEC, Math.min(MAX_LOOKBACK_SEC, lookbackSec));
    }
}
