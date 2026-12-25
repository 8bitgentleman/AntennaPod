package de.danoeh.antennapod.feature.highlight;

import java.util.ArrayList;
import java.util.List;

class TimedWord {
    final String text;
    final long startMs;
    final long endMs;
    final boolean beforePause;

    TimedWord(String text, long startMs, long endMs, boolean beforePause) {
        this.text = text;
        this.startMs = startMs;
        this.endMs = endMs;
        this.beforePause = beforePause;
    }

    static List<TimedWord> spread(String text, long startMs, long endMs) {
        List<TimedWord> words = new ArrayList<>();
        String normalized = text.trim().replaceAll("\\s+", " ");
        if (normalized.isEmpty()) {
            return words;
        }
        double msPerCharacter = (endMs - startMs) / (double) normalized.length();
        int position = 0;
        for (String word : normalized.split(" ")) {
            int end = position + word.length();
            words.add(new TimedWord(word, startMs + (long) (position * msPerCharacter),
                    startMs + (long) (end * msPerCharacter), end == normalized.length()));
            position = end + 1;
        }
        return words;
    }
}
