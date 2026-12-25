package de.danoeh.antennapod.feature.highlight;

import java.util.ArrayList;
import java.util.List;

abstract class SpeechChunker {
    static final int MAX_CHUNK_SEC = 28;
    private static final int SEARCH_WINDOW_SEC = 10;
    private static final int MIN_REMAINDER_SEC = 5;
    private static final int FRAMES_PER_SEC = 10;

    static List<Integer> findChunkEnds(short[] samples, int sampleRate) {
        List<Integer> ends = new ArrayList<>();
        int start = 0;
        while (samples.length - start > MAX_CHUNK_SEC * sampleRate) {
            int searchEnd = Math.min(start + MAX_CHUNK_SEC * sampleRate,
                    samples.length - MIN_REMAINDER_SEC * sampleRate);
            start = findQuietestPosition(samples, searchEnd - SEARCH_WINDOW_SEC * sampleRate, searchEnd,
                    sampleRate / FRAMES_PER_SEC);
            ends.add(start);
        }
        ends.add(samples.length);
        return ends;
    }

    private static int findQuietestPosition(short[] samples, int from, int to, int frameSize) {
        int quietestPosition = to;
        long quietestEnergy = Long.MAX_VALUE;
        for (int frame = from; frame + frameSize <= to; frame += frameSize) {
            long energy = 0;
            for (int i = frame; i < frame + frameSize; i++) {
                energy += Math.abs((int) samples[i]);
            }
            if (energy <= quietestEnergy) {
                quietestEnergy = energy;
                quietestPosition = frame + frameSize / 2;
            }
        }
        return quietestPosition;
    }
}
