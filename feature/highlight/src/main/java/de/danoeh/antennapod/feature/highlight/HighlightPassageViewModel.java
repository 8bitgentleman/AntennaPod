package de.danoeh.antennapod.feature.highlight;

import android.app.Application;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class HighlightPassageViewModel extends AndroidViewModel {
    private static final String TAG = "HighlightPassageVm";
    private static final int MARGIN_MS = 30000;
    private static final int ROUNDING_MS = 1500;

    private final MutableLiveData<Passage> passageLiveData = new MutableLiveData<>();
    private final MutableLiveData<Integer> problemLiveData = new MutableLiveData<>();
    private final MutableLiveData<Boolean> savedLiveData = new MutableLiveData<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final HighlightTranscriber transcriber;

    private boolean initialized = false;
    private long highlightId;
    private int originalStart;
    private int originalEnd;

    public HighlightPassageViewModel(@NonNull Application application) {
        this(application, new HighlightTranscriber(application));
    }

    @VisibleForTesting
    HighlightPassageViewModel(Application application, HighlightTranscriber transcriber) {
        super(application);
        this.transcriber = transcriber;
    }

    LiveData<Passage> getPassage() {
        return passageLiveData;
    }

    LiveData<Integer> getProblem() {
        return problemLiveData;
    }

    LiveData<Boolean> getSaved() {
        return savedLiveData;
    }

    void init(long highlightId) {
        if (initialized) {
            return;
        }
        initialized = true;
        this.highlightId = highlightId;
        executor.execute(this::load);
    }

    private void load() {
        PodcastHighlight highlight = DBReader.getPodcastHighlight(highlightId);
        if (highlight == null) {
            problemLiveData.postValue(R.string.highlight_episode_missing_toast);
            return;
        }
        int startMs = highlight.getPlaybackPositionSec() * 1000;
        int endMs = highlight.getPositionSec() * 1000;
        HighlightTranscriber.Words words = transcriber.loadWords(
                DBReader.getFeedItem(highlight.getFeedItemId()), startMs, endMs, MARGIN_MS);
        if (transcriber.isCancelled()) {
            return;
        } else if (words.status != PodcastHighlight.TEXT_READY) {
            problemLiveData.postValue(HighlightTranscriber.getMessage(words.status));
            return;
        }
        Passage passage = Passage.ofText(words.list, highlight.getText(), startMs);
        if (passage == null) {
            passage = Passage.atSentences(words.list, startMs, endMs, ROUNDING_MS);
        }
        originalStart = highlight.getText().isEmpty() ? -1 : passage.getStart();
        originalEnd = passage.getEnd();
        passageLiveData.postValue(passage);
    }

    boolean isChanged() {
        Passage passage = passageLiveData.getValue();
        return passage != null && (passage.getStart() != originalStart || passage.getEnd() != originalEnd);
    }

    void moveEdgeTo(int index) {
        passageLiveData.getValue().moveEdgeTo(index);
        passageLiveData.setValue(passageLiveData.getValue());
    }

    void moveStart(int offset) {
        passageLiveData.getValue().moveStart(offset);
        passageLiveData.setValue(passageLiveData.getValue());
    }

    void moveEnd(int offset) {
        passageLiveData.getValue().moveEnd(offset);
        passageLiveData.setValue(passageLiveData.getValue());
    }

    void save() {
        Passage passage = passageLiveData.getValue();
        int startSec = passage.getStartSec();
        int endSec = passage.getEndSec();
        String text = passage.getText();
        executor.execute(() -> {
            try {
                DBWriter.updatePodcastHighlightPassage(highlightId, startSec, endSec, text).get();
                HighlightSyncWorker.enqueue(getApplication());
                savedLiveData.postValue(true);
            } catch (ExecutionException | InterruptedException e) {
                Log.e(TAG, "Storing passage failed", e);
                savedLiveData.postValue(false);
            }
        });
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        transcriber.cancel();
        executor.execute(transcriber::release);
        executor.shutdown();
    }
}
