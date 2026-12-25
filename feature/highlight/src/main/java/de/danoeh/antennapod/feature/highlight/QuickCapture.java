package de.danoeh.antennapod.feature.highlight;

import android.content.Context;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.VisibleForTesting;

import de.danoeh.antennapod.event.playback.HighlightRequestEvent;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBReader;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;

public class QuickCapture {
    private static final String TAG = "QuickCapture";
    private static final int DOUBLE_TAP_MS = 1500;
    private static final int TONE_VOLUME = 60;
    private static final int TONE_DURATION_MS = 150;

    private final Context context;
    private long lastMediaId = -1;
    private long lastCaptureTime;

    private QuickCapture(Context context) {
        this.context = context;
    }

    public static void init(Context context) {
        EventBus.getDefault().register(new QuickCapture(context.getApplicationContext()));
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onHighlightRequested(HighlightRequestEvent event) {
        long now = SystemClock.elapsedRealtime();
        if (event.mediaId == lastMediaId && now - lastCaptureTime < DOUBLE_TAP_MS) {
            return;
        }
        lastMediaId = event.mediaId;
        lastCaptureTime = now;
        Single.fromCallable(() -> store(event.mediaId, event.positionMs))
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(this::onStored, throwable -> {
                    Log.e(TAG, "Capturing highlight failed", throwable);
                    onStored(false);
                });
    }

    private void onStored(boolean saved) {
        if (saved) {
            HighlightTranscriptionWorker.enqueue(context);
            if (WhisperPreferences.isCaptureSoundEnabled()) {
                playSound();
            }
        }
        Toast.makeText(context, saved ? R.string.capture_quick_saved_toast : R.string.highlight_save_failed_toast,
                Toast.LENGTH_SHORT).show();
    }

    private static void playSound() {
        try {
            ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_MUSIC, TONE_VOLUME);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, TONE_DURATION_MS);
            new Handler(Looper.getMainLooper()).postDelayed(tone::release, 2L * TONE_DURATION_MS);
        } catch (RuntimeException e) {
            Log.e(TAG, "Playing sound failed", e);
        }
    }

    @VisibleForTesting
    static boolean store(long mediaId, int positionMs) {
        FeedMedia media = DBReader.getFeedMedia(mediaId);
        FeedItem feedItem = media != null && media.getItem() != null
                ? DBReader.getFeedItem(media.getItem().getId()) : null;
        if (feedItem == null) {
            return false;
        }
        int positionSec = positionMs / 1000;
        PodcastHighlight highlight = HighlightStorage.create(
                feedItem, "", "", Math.max(0, positionSec - WhisperPreferences.getLookbackSec()), positionSec);
        highlight.setTextStatus(PodcastHighlight.TEXT_PENDING);
        HighlightStorage.requestSync(highlight, ReadwisePreferences.hasApiToken(), RoamPreferences.isConfigured());
        return HighlightStorage.save(highlight);
    }
}
