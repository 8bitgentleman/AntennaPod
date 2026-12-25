package de.danoeh.antennapod.feature.highlight;

public class AudioClip {
    final short[] samples;
    final int sampleRate;

    AudioClip(short[] samples, int sampleRate) {
        this.samples = samples;
        this.sampleRate = sampleRate;
    }
}
