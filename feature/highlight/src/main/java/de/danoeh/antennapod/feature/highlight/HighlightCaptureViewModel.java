package de.danoeh.antennapod.feature.highlight;

import android.app.Application;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.model.feed.Transcript;
import de.danoeh.antennapod.model.feed.TranscriptSegment;
import de.danoeh.antennapod.model.feed.TranscriptType;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.ui.transcript.TranscriptUtils;

import java.io.File;
import java.io.InterruptedIOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class HighlightCaptureViewModel extends AndroidViewModel {
    private static final String TAG = "HighlightCaptureVM";

    public enum State { PRE_STEP, TRANSCRIBING, EDITING }

    public enum SaveResult { SAVING, SAVED, FAILED }

    private final MutableLiveData<State> stateLiveData = new MutableLiveData<>(State.PRE_STEP);
    private final MutableLiveData<FeedItem> feedItemLiveData = new MutableLiveData<>();
    private final MutableLiveData<String> transcriptLiveData = new MutableLiveData<>();
    private final MutableLiveData<Integer> problemLiveData = new MutableLiveData<>();
    private final MutableLiveData<SaveResult> saveResultLiveData = new MutableLiveData<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final WhisperTranscriptionService whisperService = new WhisperTranscriptionService();
    private final AudioCaptureHelper audioCaptureHelper = new AudioCaptureHelper();

    private volatile FeedItem feedItem;
    private volatile boolean cancelled = false;
    private boolean initialized = false;
    private int positionMs;
    private int lookbackSec;

    public HighlightCaptureViewModel(@NonNull Application application) {
        super(application);
        lookbackSec = WhisperPreferences.getLookbackSec();
    }

    public LiveData<State> getState() {
        return stateLiveData;
    }

    public LiveData<FeedItem> getFeedItem() {
        return feedItemLiveData;
    }

    public LiveData<String> getTranscript() {
        return transcriptLiveData;
    }

    public LiveData<Integer> getProblem() {
        return problemLiveData;
    }

    public LiveData<SaveResult> getSaveResult() {
        return saveResultLiveData;
    }

    public int getLookbackSec() {
        return lookbackSec;
    }

    public void setLookbackSec(int sec) {
        this.lookbackSec = sec;
    }

    public void init(long feedItemId, int currentPositionMs) {
        if (initialized) {
            return;
        }
        initialized = true;
        positionMs = currentPositionMs;
        executor.execute(() -> {
            feedItem = DBReader.getFeedItem(feedItemId);
            feedItemLiveData.postValue(feedItem);
        });
    }

    public void startTranscription() {
        if (stateLiveData.getValue() != State.PRE_STEP) {
            return;
        }
        stateLiveData.setValue(State.TRANSCRIBING);
        executor.execute(() -> {
            String text = getTranscriptText();
            if (!cancelled) {
                transcriptLiveData.postValue(text);
                stateLiveData.postValue(State.EDITING);
            }
        });
    }

    public void onTranscriptShown() {
        transcriptLiveData.setValue(null);
    }

    public void save(String text, String note, boolean sendToReadwise, boolean sendToRoam) {
        if (saveResultLiveData.getValue() == SaveResult.SAVING) {
            return;
        }
        saveResultLiveData.setValue(SaveResult.SAVING);
        executor.execute(() -> {
            boolean saved = feedItem != null && store(text, note, sendToReadwise, sendToRoam);
            if (saved && (sendToReadwise || sendToRoam)) {
                HighlightSyncWorker.enqueue(getApplication());
            }
            saveResultLiveData.postValue(saved ? SaveResult.SAVED : SaveResult.FAILED);
        });
    }

    private boolean store(String text, String note, boolean sendToReadwise, boolean sendToRoam) {
        FeedMedia media = feedItem.getMedia();
        String podcastName = feedItem.getFeed() != null ? feedItem.getFeed().getTitle() : null;
        String episodeUrl = media != null ? media.getDownloadUrl() : null;
        String imageLocation = feedItem.getImageLocation();
        String coverImageUrl = (imageLocation != null && imageLocation.startsWith("http"))
                ? imageLocation : null;
        int positionSec = positionMs / 1000;

        PodcastHighlight highlight = new PodcastHighlight(
                feedItem.getId(), podcastName, feedItem.getTitle(), episodeUrl,
                coverImageUrl, text, note, positionSec, System.currentTimeMillis());
        highlight.setStartPositionSec(Math.max(0, positionSec - lookbackSec));
        highlight.setSyncedReadwise(sendToReadwise
                ? PodcastHighlight.SYNC_PENDING : PodcastHighlight.SYNC_NOT_REQUESTED);
        highlight.setSyncedRoam(sendToRoam
                ? PodcastHighlight.SYNC_PENDING : PodcastHighlight.SYNC_NOT_REQUESTED);
        try {
            DBWriter.savePodcastHighlight(highlight).get();
            return highlight.getId() > 0;
        } catch (ExecutionException | InterruptedException e) {
            Log.e(TAG, "Saving highlight failed", e);
            return false;
        }
    }

    private String getTranscriptText() {
        if (feedItem == null || feedItem.getMedia() == null) {
            problemLiveData.postValue(R.string.capture_failed_message);
            return "";
        }
        String text = getPublisherTranscriptText(feedItem.getMedia());
        return text.isEmpty() && !cancelled ? recognizeSpeech(feedItem.getMedia()) : text;
    }

    private String getPublisherTranscriptText(FeedMedia media) {
        TranscriptType type = TranscriptType.fromMime(feedItem.getTranscriptType());
        if (type != TranscriptType.JSON && type != TranscriptType.SRT && type != TranscriptType.VTT) {
            return "";
        }
        try {
            Transcript transcript = TranscriptUtils.loadTranscript(media, false);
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

    private String recognizeSpeech(FeedMedia media) {
        if (!media.localFileAvailable()) {
            return reportProblem(R.string.capture_streaming_warning);
        }
        File modelDir = ModelDownloadManager.findInstalledModelDir(getApplication());
        if (modelDir == null) {
            return reportProblem(R.string.capture_model_missing_message);
        }
        AudioClip clip = audioCaptureHelper.extractAudioSegment(getApplication(),
                media.getLocalFileUrl(), positionMs, lookbackSec * 1000);
        if (clip == null) {
            return reportProblem(R.string.capture_failed_message);
        }
        String text = whisperService.transcribe(clip, modelDir);
        if (text == null) {
            return reportProblem(R.string.capture_failed_message);
        } else if (text.isEmpty()) {
            return reportProblem(R.string.capture_no_speech_message);
        }
        return text;
    }

    private String reportProblem(int message) {
        problemLiveData.postValue(message);
        return "";
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        cancelled = true;
        audioCaptureHelper.cancel();
        whisperService.cancel();
        executor.execute(whisperService::release);
        executor.shutdown();
    }
}
