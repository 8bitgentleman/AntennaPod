package de.danoeh.antennapod.feature.highlight;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;

import java.util.concurrent.ExecutionException;

public class HighlightTranscriptionWorker extends Worker {
    static final String WORK_NAME = "highlight_transcription";
    private static final String TAG = "HighlightTranscription";

    private final HighlightTranscriber transcriber;

    public HighlightTranscriptionWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
        transcriber = new HighlightTranscriber(context);
    }

    public static void enqueue(Context context) {
        enqueue(context, ExistingWorkPolicy.APPEND_OR_REPLACE);
    }

    public static void enqueueIfIdle(Context context) {
        enqueue(context, ExistingWorkPolicy.KEEP);
    }

    private static void enqueue(Context context, ExistingWorkPolicy policy) {
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy,
                new OneTimeWorkRequest.Builder(HighlightTranscriptionWorker.class).build());
    }

    static void retry(Context context, long id, int textStatus) throws ExecutionException, InterruptedException {
        DBWriter.updatePodcastHighlightTextStatus(id, textStatus, PodcastHighlight.TEXT_PENDING).get();
        enqueue(context);
    }

    static void retryAfterModelDownload(Context context) throws ExecutionException, InterruptedException {
        for (PodcastHighlight highlight : DBReader.getPodcastHighlights()) {
            if (highlight.getTextStatus() == PodcastHighlight.TEXT_NO_MODEL) {
                retry(context, highlight.getId(), highlight.getTextStatus());
            }
        }
    }

    @NonNull
    @Override
    public Result doWork() {
        try {
            transcribePending(transcriber);
        } catch (ExecutionException e) {
            Log.e(TAG, "Storing text failed", e);
            return Result.retry();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.retry();
        } finally {
            transcriber.release();
        }
        if (transcriber.isCancelled()) {
            return Result.retry();
        }
        HighlightSyncWorker.enqueue(getApplicationContext());
        return Result.success();
    }

    @Override
    public void onStopped() {
        super.onStopped();
        transcriber.cancel();
    }

    @VisibleForTesting
    static void transcribePending(HighlightTranscriber transcriber) throws ExecutionException, InterruptedException {
        for (PodcastHighlight highlight : DBReader.getPodcastHighlights()) {
            if (highlight.getTextStatus() == PodcastHighlight.TEXT_IN_PROGRESS) {
                DBWriter.setPodcastHighlightTranscription(
                        highlight.getId(), PodcastHighlight.TEXT_FAILED, "",
                        highlight.getStartPositionSec(), highlight.getPositionSec()).get();
            }
        }
        for (PodcastHighlight highlight : DBReader.getPodcastHighlights()) {
            if (transcriber.isCancelled()) {
                return;
            } else if (highlight.getTextStatus() == PodcastHighlight.TEXT_PENDING) {
                transcribe(transcriber, highlight);
            }
        }
    }

    private static void transcribe(HighlightTranscriber transcriber, PodcastHighlight highlight)
            throws ExecutionException, InterruptedException {
        DBWriter.updatePodcastHighlightTextStatus(highlight.getId(),
                PodcastHighlight.TEXT_PENDING, PodcastHighlight.TEXT_IN_PROGRESS).get();
        HighlightTranscriber.Result result = transcriber.transcribe(
                DBReader.getFeedItem(highlight.getFeedItemId()), highlight.getPositionSec() * 1000,
                highlight.getPositionSec() - highlight.getDisplayPositionSec());
        DBWriter.setPodcastHighlightTranscription(highlight.getId(),
                transcriber.isCancelled() ? PodcastHighlight.TEXT_PENDING : result.status, result.text,
                highlight.getStartPositionSec(), highlight.getPositionSec()).get();
    }
}
