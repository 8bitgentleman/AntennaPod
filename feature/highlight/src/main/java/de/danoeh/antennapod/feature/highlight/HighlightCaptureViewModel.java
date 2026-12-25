package de.danoeh.antennapod.feature.highlight;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBReader;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class HighlightCaptureViewModel extends AndroidViewModel {
    public enum State { PRE_STEP, TRANSCRIBING, EDITING }

    public enum SaveResult { SAVING, SAVED, FAILED }

    private final MutableLiveData<State> stateLiveData = new MutableLiveData<>(State.PRE_STEP);
    private final MutableLiveData<FeedItem> feedItemLiveData = new MutableLiveData<>();
    private final MutableLiveData<String> transcriptLiveData = new MutableLiveData<>();
    private final MutableLiveData<Integer> problemLiveData = new MutableLiveData<>();
    private final MutableLiveData<SaveResult> saveResultLiveData = new MutableLiveData<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final HighlightTranscriber transcriber;

    private volatile FeedItem feedItem;
    private volatile HighlightTranscriber.Result transcription;
    private boolean initialized = false;
    private int positionMs;
    private int lookbackSec;

    public HighlightCaptureViewModel(@NonNull Application application) {
        super(application);
        transcriber = new HighlightTranscriber(application);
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
            HighlightTranscriber.Result result = transcriber.transcribe(feedItem, positionMs, lookbackSec);
            if (!transcriber.isCancelled()) {
                transcription = result;
                if (result.status != PodcastHighlight.TEXT_READY) {
                    problemLiveData.postValue(HighlightTranscriber.getMessage(result.status));
                }
                transcriptLiveData.postValue(result.text);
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
        int positionSec = positionMs / 1000;
        PodcastHighlight highlight = transcription == null
                ? HighlightStorage.create(feedItem, text, note, Math.max(0, positionSec - lookbackSec), positionSec)
                : HighlightStorage.create(feedItem, text, note, transcription.startSec, transcription.endSec);
        highlight.setTextEdited(transcription == null || !text.equals(transcription.text));
        HighlightStorage.requestSync(highlight, sendToReadwise, sendToRoam);
        return HighlightStorage.save(highlight);
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        transcriber.cancel();
        executor.execute(transcriber::release);
        executor.shutdown();
    }
}
