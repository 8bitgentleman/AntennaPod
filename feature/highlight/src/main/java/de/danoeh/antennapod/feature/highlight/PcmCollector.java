package de.danoeh.antennapod.feature.highlight;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.Arrays;

class PcmCollector {
    private final long startUs;
    private final long endUs;
    private short[] samples = new short[0];
    private int size = 0;
    private int sampleRate = 0;

    PcmCollector(long startUs, long endUs) {
        this.startUs = startUs;
        this.endUs = endUs;
    }

    void add(ByteBuffer buffer, long presentationTimeUs, int bufferSampleRate, int channelCount) {
        if (sampleRate == 0) {
            sampleRate = bufferSampleRate;
            samples = new short[(int) ((endUs - startUs) * sampleRate / 1000000) + 1];
        } else if (sampleRate != bufferSampleRate) {
            throw new IllegalStateException("Sample rate changed during decoding");
        }
        ShortBuffer pcm = buffer.asShortBuffer();
        int frames = pcm.remaining() / channelCount;
        long firstFrame = Math.max(0, (startUs - presentationTimeUs) * sampleRate / 1000000);
        long lastFrame = Math.min(frames, (endUs - presentationTimeUs) * sampleRate / 1000000);
        for (int frame = (int) Math.min(frames, firstFrame); frame < lastFrame; frame++) {
            int sum = 0;
            for (int channel = 0; channel < channelCount; channel++) {
                sum += pcm.get(frame * channelCount + channel);
            }
            if (size == samples.length) {
                samples = Arrays.copyOf(samples, size + sampleRate);
            }
            samples[size++] = (short) (sum / channelCount);
        }
    }

    AudioClip toClip() {
        return size == 0 ? null : new AudioClip(Arrays.copyOf(samples, size), sampleRate);
    }
}
