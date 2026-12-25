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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

class HighlightTranscriber {
    private static final String TAG = "HighlightTranscriber";
    private static final int MAX_SHIFT_MS = 10000;
    private static final int MAX_SHIFT_FRACTION = 3;

    private final Context context;
    private final WhisperTranscriptionService whisperService = new WhisperTranscriptionService();
    private final AudioCaptureHelper audioCaptureHelper = new AudioCaptureHelper();
    private volatile boolean cancelled = false;

    static class Result {
        final int status;
        final String text;
        final int startSec;
        final int endSec;

        Result(int status, String text, int startSec, int endSec) {
            this.status = status;
            this.text = text;
            this.startSec = startSec;
            this.endSec = endSec;
        }
    }

    static class Words {
        final int status;
        final List<TimedWord> list;

        Words(int status, List<TimedWord> list) {
            this.status = status;
            this.list = list;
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
        int startMs = Math.max(0, positionMs - lookbackSec * 1000);
        int maxShiftMs = Math.min(MAX_SHIFT_MS, (positionMs - startMs) / MAX_SHIFT_FRACTION);
        Words words = loadWords(feedItem, startMs, positionMs, maxShiftMs);
        if (words.status != PodcastHighlight.TEXT_READY) {
            return new Result(words.status, "", startMs / 1000, positionMs / 1000);
        }
        Passage passage = Passage.atSentences(words.list, startMs, positionMs, maxShiftMs);
        return new Result(PodcastHighlight.TEXT_READY, passage.getText(), passage.getStartSec(), passage.getEndSec());
    }

    Words loadWords(FeedItem feedItem, int startMs, int endMs, int marginMs) {
        if (feedItem == null || feedItem.getMedia() == null) {
            return failure(PodcastHighlight.TEXT_FAILED);
        }
        int fromMs = Math.max(0, startMs - marginMs);
        int toMs = endMs + marginMs;
        List<TimedWord> words = getPublisherTranscriptWords(feedItem, fromMs, toMs);
        if (Passage.isSpokenBetween(words, startMs, endMs)) {
            return new Words(PodcastHighlight.TEXT_READY, words);
        } else if (cancelled) {
            return failure(PodcastHighlight.TEXT_FAILED);
        }
        Words recognized = recognizeSpeech(feedItem.getMedia(), fromMs, toMs);
        return recognized.status != PodcastHighlight.TEXT_READY
                || Passage.isSpokenBetween(recognized.list, startMs, endMs)
                ? recognized : failure(PodcastHighlight.TEXT_NO_SPEECH);
    }

    private List<TimedWord> getPublisherTranscriptWords(FeedItem feedItem, int fromMs, int toMs) {
        TranscriptType type = TranscriptType.fromMime(feedItem.getTranscriptType());
        if (type != TranscriptType.JSON && type != TranscriptType.SRT && type != TranscriptType.VTT) {
            return Collections.emptyList();
        }
        try {
            Transcript transcript = TranscriptUtils.loadTranscript(feedItem.getMedia(), false);
            return transcript == null ? Collections.emptyList() : extractWords(transcript, fromMs, toMs);
        } catch (InterruptedIOException | RuntimeException e) {
            Log.e(TAG, "Loading transcript failed", e);
            return Collections.emptyList();
        }
    }

    @VisibleForTesting
    static List<TimedWord> extractWords(Transcript transcript, int fromMs, int toMs) {
        List<TimedWord> words = new ArrayList<>();
        for (int i = 0; i < transcript.getSegmentCount(); i++) {
            TranscriptSegment segment = transcript.getSegmentAt(i);
            for (TimedWord word : TimedWord.spread(segment.getWords(), segment.getStartTime(), segment.getEndTime())) {
                if (word.startMs < toMs && word.endMs > fromMs) {
                    words.add(word);
                }
            }
        }
        return words;
    }

    private Words recognizeSpeech(FeedMedia media, int fromMs, int toMs) {
        if (!media.localFileAvailable()) {
            return failure(PodcastHighlight.TEXT_NOT_DOWNLOADED);
        }
        File modelDir = ModelDownloadManager.findInstalledModelDir(context);
        if (modelDir == null) {
            return failure(PodcastHighlight.TEXT_NO_MODEL);
        }
        AudioClip clip = audioCaptureHelper.extractAudioSegment(context,
                media.getLocalFileUrl(), toMs, toMs - fromMs);
        List<TimedWord> words = clip == null ? null : whisperService.transcribe(clip, modelDir, fromMs);
        return words == null ? failure(PodcastHighlight.TEXT_FAILED) : new Words(PodcastHighlight.TEXT_READY, words);
    }

    private static Words failure(int status) {
        return new Words(status, Collections.emptyList());
    }
}
