package de.danoeh.antennapod.feature.highlight;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

public class HighlightSyncWorker extends Worker {
    static final String WORK_NAME = "highlight_sync";
    private static final String TAG = "HighlightSyncWorker";

    public HighlightSyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    public static void enqueue(Context context) {
        enqueue(context, ExistingWorkPolicy.APPEND_OR_REPLACE);
    }

    public static void enqueueIfIdle(Context context) {
        enqueue(context, ExistingWorkPolicy.KEEP);
    }

    private static void enqueue(Context context, ExistingWorkPolicy policy) {
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy,
                new OneTimeWorkRequest.Builder(HighlightSyncWorker.class)
                        .setConstraints(new Constraints.Builder()
                                .setRequiredNetworkType(NetworkType.CONNECTED)
                                .build())
                        .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES)
                        .build());
    }

    private RoamService createRoamService() {
        String token = RoamPreferences.getApiToken();
        String graphName = RoamPreferences.getGraphName();
        return RoamPreferences.canEdit()
                ? new RoamGraphService(new RoamApi(token, graphName)) : new RoamSyncService(token, graphName);
    }

    @NonNull
    @Override
    public Result doWork() {
        HighlightSyncer syncer = new HighlightSyncer(
                ReadwisePreferences.hasApiToken()
                        ? new ReadwiseSyncService(ReadwisePreferences.getApiToken()) : null,
                RoamPreferences.isConfigured() ? createRoamService() : null);
        try {
            syncer.syncPending();
            syncer.deleteRequested();
        } catch (ExecutionException e) {
            Log.e(TAG, "Storing sync status failed", e);
            return Result.retry();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.retry();
        }
        for (int message : syncer.getFailureMessages()) {
            new Handler(Looper.getMainLooper()).post(() ->
                    Toast.makeText(getApplicationContext(), message, Toast.LENGTH_LONG).show());
        }
        return syncer.isRetryNeeded() ? Result.retry() : Result.success();
    }
}
