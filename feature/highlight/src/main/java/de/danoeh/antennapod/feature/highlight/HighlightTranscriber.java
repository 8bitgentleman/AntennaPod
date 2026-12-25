package de.danoeh.antennapod.feature.highlight;

import android.content.Context;
import android.util.Log;

import androidx.annotation.VisibleForTesting;

import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.model.feed.Transcript;
import de.danoeh.antennapod.model.feed.TranscriptSegment;
import de.danoeh.antennapod.model.feed.TranscriptType;
import de.danoeh.antennapod.ui.transcript.TranscriptUtils;

import java.io.File;
import java.io.InterruptedIOException;

class HighlightTranscriber {
    private static final String TAG = "HighlightTranscriber";

    private final Context context;
    private final WhisperTranscriptionService whisperService = new WhisperTranscriptionService();
    private final AudioCaptureHelper audioCaptureHelper = new AudioCaptureHelper();
    private volatile boolean cancelled = false;

    static class Result {
        final int status;
        final String text;

        Result(int status, String text) {
            this.status = status;
            this.text = text;
        }
    }

    HighlightTranscriber(Context context) {
        this.context = context;
    }

    static int getMessage(int textStatus) {
        switch (textStatus) {
            case PodcastHighlight.TEXT_NO_MODEL:
                return R.string.capture_model_missing_message;
            case PodcastHighlight.TEXT_NOT_DOWNLOADED:
                return R.string.capture_streaming_warning;
            case PodcastHighlight.TEXT_NO_SPEECH:
                return R.string.capture_no_speech_message;
            default:
                return R.string.capture_failed_message;
        }
    }

    void cancel() {
        cancelled = true;
        audioCaptureHelper.cancel();
        whisperService.cancel();
    }

    boolean isCancelled() {
        return cancelled;
    }

    void release() {
        whisperService.release();
    }

    Result transcribe(FeedItem feedItem, int positionMs, int lookbackSec) {
        if (feedItem == null || feedItem.getMedia() == null) {
            return failure(PodcastHighlight.TEXT_FAILED);
        }
        String text = getPublisherTranscriptText(feedItem, positionMs, lookbackSec);
        if (!text.isEmpty()) {
            return new Result(PodcastHighlight.TEXT_READY, text);
        }
        return cancelled ? failure(PodcastHighlight.TEXT_FAILED)
                : recognizeSpeech(feedItem.getMedia(), positionMs, lookbackSec);
    }

    private String getPublisherTranscriptText(FeedItem feedItem, int positionMs, int lookbackSec) {
        TranscriptType type = TranscriptType.fromMime(feedItem.getTranscriptType());
        if (type != TranscriptType.JSON && type != TranscriptType.SRT && type != TranscriptType.VTT) {
            return "";
        }
        try {
            Transcript transcript = TranscriptUtils.loadTranscript(feedItem.getMedia(), false);
            return transcript == null ? "" : extractFromTranscript(transcript, positionMs, lookbackSec);
        } catch (InterruptedIOException | RuntimeException e) {
            Log.e(TAG, "Loading transcript failed", e);
            return "";
        }
    }

    @VisibleForTesting
    static String extractFromTranscript(Transcript transcript, int positionMs, int lookbackSec) {
        long startMs = positionMs - lookbackSec * 1000L;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < transcript.getSegmentCount(); i++) {
            TranscriptSegment segment = transcript.getSegmentAt(i);
            if (segment.getStartTime() < positionMs && segment.getEndTime() > startMs) {
                if (sb.length() > 0) {
                    sb.append(' ');
                }
                sb.append(segment.getWords().trim());
            }
        }
        return sb.toString();
    }

    private Result recognizeSpeech(FeedMedia media, int positionMs, int lookbackSec) {
        if (!media.localFileAvailable()) {
            return failure(PodcastHighlight.TEXT_NOT_DOWNLOADED);
        }
        File modelDir = ModelDownloadManager.findInstalledModelDir(context);
        if (modelDir == null) {
            return failure(PodcastHighlight.TEXT_NO_MODEL);
        }
        AudioClip clip = audioCaptureHelper.extractAudioSegment(context,
                media.getLocalFileUrl(), positionMs, lookbackSec * 1000);
        String text = clip == null ? null : whisperService.transcribe(clip, modelDir);
        if (text == null) {
            return failure(PodcastHighlight.TEXT_FAILED);
        } else if (text.isEmpty()) {
            return failure(PodcastHighlight.TEXT_NO_SPEECH);
        }
        return new Result(PodcastHighlight.TEXT_READY, text);
    }

    private static Result failure(int status) {
        return new Result(status, "");
    }
}
