package de.danoeh.antennapod.feature.highlight;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

abstract class RepetitionFilter {
    private static final int MAX_PHRASE_WORDS = 6;

    static String collapse(String text) {
        List<String> words = new ArrayList<>(Arrays.asList(text.trim().split("\\s+")));
        for (int length = 1; length <= MAX_PHRASE_WORDS; length++) {
            for (int start = 0; start + length <= words.size(); start++) {
                int repetitions = countRepetitions(words, start, length);
                if (repetitions >= getSuspiciousRepetitions(length)) {
                    words.subList(start + length, start + length * repetitions).clear();
                }
            }
        }
        return String.join(" ", words);
    }

    private static int getSuspiciousRepetitions(int phraseLength) {
        return phraseLength == 1 ? 6 : phraseLength == 2 ? 5 : 4;
    }

    private static int countRepetitions(List<String> words, int start, int length) {
        int repetitions = 1;
        while (matches(words, start, start + repetitions * length, length)) {
            repetitions++;
        }
        return repetitions;
    }

    private static boolean matches(List<String> words, int first, int second, int length) {
        if (second + length > words.size()) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            if (!words.get(first + i).equalsIgnoreCase(words.get(second + i))) {
                return false;
            }
        }
        return true;
    }
}
