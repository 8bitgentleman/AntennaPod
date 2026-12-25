package de.danoeh.antennapod.feature.highlight;

import android.content.Context;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.ForegroundInfo;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutionException;

import de.danoeh.antennapod.ui.notifications.NotificationUtils;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class ModelDownloadManager {
    private static final String TAG = "ModelDownloadManager";
    private static final int MAX_RETRIES = 3;
    public static final String MODEL_DIR = "moonshine_models";

    // HuggingFace repos for Sherpa-ONNX int8 models
    private static final String TINY_BASE_URL =
            "https://huggingface.co/csukuangfj/sherpa-onnx-moonshine-tiny-en-int8/resolve/main/";
    private static final String BASE_BASE_URL =
            "https://huggingface.co/csukuangfj/sherpa-onnx-moonshine-base-en-int8/resolve/main/";
    private static final String PARAKEET_BASE_URL =
            "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8/resolve/main/";

    private static final String[] MODELS = {
            WhisperPreferences.MODEL_PARAKEET,
            WhisperPreferences.MODEL_BASE,
            WhisperPreferences.MODEL_TINY
    };

    private static final String[] MOONSHINE_FILES = {
            "preprocess.onnx",
            "encode.int8.onnx",
            "uncached_decode.int8.onnx",
            "cached_decode.int8.onnx",
            "tokens.txt"
    };

    private static final String[] PARAKEET_FILES = {
            "encoder.int8.onnx",
            "decoder.int8.onnx",
            "joiner.int8.onnx",
            "tokens.txt"
    };

    private static final String KEY_MODEL = "model";
    private static final String KEY_BASE_URL = "base_url";
    private static final String WORK_TAG = "moonshine_model_download";

    /** One-time migration: deletes the old whisper.cpp ggml model directory. */
    public static void deleteLegacyModels(Context context) {
        File legacyDir = new File(context.getFilesDir(), "whisper_models");
        if (legacyDir.isDirectory()) {
            for (File f : legacyDir.listFiles()) {
                f.delete();
            }
            legacyDir.delete();
        }
    }

    private static String[] getModelFiles(String model) {
        return WhisperPreferences.MODEL_PARAKEET.equals(model) ? PARAKEET_FILES : MOONSHINE_FILES;
    }

    private static String getBaseUrl(String model) {
        switch (model) {
            case WhisperPreferences.MODEL_PARAKEET:
                return PARAKEET_BASE_URL;
            case WhisperPreferences.MODEL_TINY:
                return TINY_BASE_URL;
            default:
                return BASE_BASE_URL;
        }
    }

    public static File getModelDir(Context context, String model) {
        return new File(new File(context.getFilesDir(), MODEL_DIR), model);
    }

    public static boolean isModelDownloaded(Context context, String model) {
        File dir = getModelDir(context, model);
        if (!dir.isDirectory()) {
            return false;
        }
        for (String filename : getModelFiles(model)) {
            File f = new File(dir, filename);
            if (!f.exists()) {
                return false;
            }
        }
        return true;
    }

    static File findInstalledModelDir(Context context) {
        String selected = WhisperPreferences.getWhisperModel();
        if (isModelDownloaded(context, selected)) {
            return getModelDir(context, selected);
        }
        for (String model : MODELS) {
            if (isModelDownloaded(context, model)) {
                return getModelDir(context, model);
            }
        }
        return null;
    }

    public static void downloadModel(Context context, String model) {
        Data inputData = new Data.Builder()
                .putString(KEY_MODEL, model)
                .putString(KEY_BASE_URL, getBaseUrl(model))
                .build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(ModelDownloadWorker.class)
                .addTag(WORK_TAG)
                .setInputData(inputData)
                .setConstraints(new Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build())
                .build();
        WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_TAG + "_" + model, ExistingWorkPolicy.KEEP, request);
    }

    public static void deleteModel(Context context, String model) {
        deleteDirectory(getModelDir(context, model));
    }

    private static void deleteDirectory(File dir) {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                f.delete();
            }
        }
        dir.delete();
    }

    public static class ModelDownloadWorker extends Worker {
        public ModelDownloadWorker(@NonNull Context context, @NonNull WorkerParameters params) {
            super(context, params);
        }

        @NonNull
        @Override
        public ListenableFuture<ForegroundInfo> getForegroundInfoAsync() {
            return Futures.immediateFuture(buildForegroundInfo());
        }

        private ForegroundInfo buildForegroundInfo() {
            NotificationCompat.Builder builder = new NotificationCompat.Builder(
                    getApplicationContext(), NotificationUtils.CHANNEL_ID_DOWNLOADING)
                    .setContentTitle(getApplicationContext().getString(
                            R.string.whisper_download_notification_title))
                    .setSmallIcon(de.danoeh.antennapod.ui.notifications.R.drawable.ic_notification_sync)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return new ForegroundInfo(R.id.notification_whisper_download, builder.build(),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            }
            return new ForegroundInfo(R.id.notification_whisper_download, builder.build());
        }

        @NonNull
        @Override
        public Result doWork() {
            String model = getInputData().getString(KEY_MODEL);
            String baseUrl = getInputData().getString(KEY_BASE_URL);
            if (model == null || baseUrl == null) {
                return Result.failure();
            }
            setForegroundAsync(buildForegroundInfo());

            if (isModelDownloaded(getApplicationContext(), model)) {
                showToast(R.string.whisper_model_ready_toast);
                return Result.success();
            }
            File dir = getModelDir(getApplicationContext(), model);
            File partialDir = new File(dir.getParentFile(), model + ".partial");
            deleteDirectory(partialDir);
            try {
                if (!partialDir.mkdirs()) {
                    throw new IOException("Unable to create " + partialDir);
                }
                OkHttpClient client = new OkHttpClient();
                for (String filename : getModelFiles(model)) {
                    download(client, baseUrl + filename, new File(partialDir, filename));
                }
                deleteDirectory(dir);
                if (!partialDir.renameTo(dir)) {
                    throw new IOException("Unable to move " + partialDir);
                }
                showToast(R.string.whisper_model_ready_toast);
                HighlightTranscriptionWorker.retryAfterModelDownload(getApplicationContext());
                return Result.success();
            } catch (ExecutionException | InterruptedException e) {
                Log.e(TAG, "Retrying transcriptions failed", e);
                return Result.success();
            } catch (IOException e) {
                Log.e(TAG, "Model download failed", e);
                deleteDirectory(partialDir);
                if (getRunAttemptCount() < MAX_RETRIES) {
                    return Result.retry();
                }
                showToast(R.string.whisper_model_download_failed_toast);
                return Result.failure();
            }
        }

        private void download(OkHttpClient client, String url, File outputFile) throws IOException {
            try (Response response = client.newCall(new Request.Builder().url(url).build()).execute()) {
                if (!response.isSuccessful()) {
                    throw new IOException("HTTP " + response.code() + " for " + url);
                }
                try (InputStream in = response.body().byteStream();
                        FileOutputStream out = new FileOutputStream(outputFile)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        if (isStopped()) {
                            throw new IOException("Download stopped");
                        }
                        out.write(buffer, 0, read);
                    }
                }
            }
        }

        private void showToast(int message) {
            new Handler(Looper.getMainLooper()).post(() ->
                    Toast.makeText(getApplicationContext(), message, Toast.LENGTH_LONG).show());
        }
    }
}
