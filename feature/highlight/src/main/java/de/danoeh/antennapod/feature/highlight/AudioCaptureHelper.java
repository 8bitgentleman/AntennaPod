package de.danoeh.antennapod.feature.highlight;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.util.Log;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class AudioCaptureHelper {
    private static final String TAG = "AudioCaptureHelper";
    private static final long TIMEOUT_US = 10000;

    private volatile boolean cancelled = false;

    public void cancel() {
        cancelled = true;
    }

    public AudioClip extractAudioSegment(Context context, String fileUrl, int endPositionMs, int durationMs) {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            if (fileUrl.startsWith("content://")) {
                extractor.setDataSource(context, Uri.parse(fileUrl), null);
            } else {
                extractor.setDataSource(fileUrl);
            }
            int track = selectAudioTrack(extractor);
            if (track < 0) {
                return null;
            }
            extractor.selectTrack(track);
            long startUs = Math.max(0, endPositionMs - durationMs) * 1000L;
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            MediaFormat format = extractor.getTrackFormat(track);
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();
            return decode(extractor, codec, startUs, endPositionMs * 1000L);
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Audio extraction failed", e);
            return null;
        } finally {
            if (codec != null) {
                codec.release();
            }
            extractor.release();
        }
    }

    private int selectAudioTrack(MediaExtractor extractor) {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) {
                return i;
            }
        }
        return -1;
    }

    private AudioClip decode(MediaExtractor extractor, MediaCodec codec, long startUs, long endUs) {
        MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
        PcmCollector collector = new PcmCollector(startUs, endUs);
        boolean inputDone = false;
        while (!cancelled) {
            if (!inputDone) {
                inputDone = feedDecoder(extractor, codec, endUs);
            }
            int outputIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US);
            if (outputIndex < 0) {
                continue;
            }
            ByteBuffer outputBuffer = codec.getOutputBuffer(outputIndex);
            if (outputBuffer != null && bufferInfo.size > 0) {
                MediaFormat format = codec.getOutputFormat();
                if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        && format.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT) {
                    throw new IllegalStateException("Unsupported PCM encoding");
                }
                outputBuffer.position(bufferInfo.offset);
                outputBuffer.limit(bufferInfo.offset + bufferInfo.size);
                collector.add(outputBuffer.order(ByteOrder.LITTLE_ENDIAN), bufferInfo.presentationTimeUs,
                        format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                        format.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
            }
            codec.releaseOutputBuffer(outputIndex, false);
            if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                return collector.toClip();
            }
        }
        return null;
    }

    private boolean feedDecoder(MediaExtractor extractor, MediaCodec codec, long endUs) {
        int inputIndex = codec.dequeueInputBuffer(TIMEOUT_US);
        if (inputIndex < 0) {
            return false;
        }
        int sampleSize = extractor.readSampleData(codec.getInputBuffer(inputIndex), 0);
        if (sampleSize < 0 || extractor.getSampleTime() > endUs) {
            codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            return true;
        }
        codec.queueInputBuffer(inputIndex, 0, sampleSize, extractor.getSampleTime(), 0);
        extractor.advance();
        return false;
    }
}
