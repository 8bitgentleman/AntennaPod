package de.danoeh.antennapod.feature.highlight;

import android.util.Log;

import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;

import java.io.File;

public class WhisperTranscriptionService {
    private static final String TAG = "WhisperTranscriptionSvc";

    private volatile boolean cancelled = false;
    private OfflineRecognizer recognizer;

    public void cancel() {
        cancelled = true;
    }

    public synchronized String transcribe(AudioClip clip, File modelDir) {
        try {
            if (recognizer == null) {
                recognizer = buildRecognizer(modelDir.getAbsolutePath());
            }
            StringBuilder text = new StringBuilder();
            int start = 0;
            for (int end : SpeechChunker.findChunkEnds(clip.samples, clip.sampleRate)) {
                if (cancelled) {
                    return "";
                }
                String chunkText = RepetitionFilter.collapse(decode(clip, start, end));
                if (text.length() > 0 && !chunkText.isEmpty()) {
                    text.append(' ');
                }
                text.append(chunkText);
                start = end;
            }
            return text.toString();
        } catch (RuntimeException | LinkageError e) {
            Log.e(TAG, "Transcription failed", e);
            return null;
        }
    }

    public synchronized void release() {
        if (recognizer != null) {
            recognizer.release();
            recognizer = null;
        }
    }

    private String decode(AudioClip clip, int start, int end) {
        float[] samples = new float[end - start];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = clip.samples[start + i] / 32768.0f;
        }
        OfflineStream stream = recognizer.createStream();
        try {
            stream.acceptWaveform(samples, clip.sampleRate);
            recognizer.decode(stream);
            String text = recognizer.getResult(stream).getText();
            return text == null ? "" : text;
        } finally {
            stream.release();
        }
    }

    private OfflineRecognizer buildRecognizer(String modelDirPath) {
        OfflineMoonshineModelConfig moonshine = new OfflineMoonshineModelConfig();
        moonshine.setPreprocessor(modelDirPath + "/preprocess.onnx");
        moonshine.setEncoder(modelDirPath + "/encode.int8.onnx");
        moonshine.setUncachedDecoder(modelDirPath + "/uncached_decode.int8.onnx");
        moonshine.setCachedDecoder(modelDirPath + "/cached_decode.int8.onnx");

        OfflineModelConfig modelConfig = new OfflineModelConfig();
        modelConfig.setMoonshine(moonshine);
        modelConfig.setTokens(modelDirPath + "/tokens.txt");
        modelConfig.setNumThreads(4);

        OfflineRecognizerConfig config = new OfflineRecognizerConfig();
        config.setModelConfig(modelConfig);
        return new OfflineRecognizer(null, config);
    }
}
