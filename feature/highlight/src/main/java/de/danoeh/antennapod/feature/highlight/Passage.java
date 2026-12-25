package de.danoeh.antennapod.feature.highlight;

import java.util.List;

class Passage {
    private final List<TimedWord> words;
    private int start;
    private int end;

    private Passage(List<TimedWord> words, int start, int end) {
        this.words = words;
        this.start = start;
        this.end = Math.max(start, end);
    }

    static Passage atSentences(List<TimedWord> words, long startMs, long endMs, long maxShiftMs) {
        int start = findStart(words, startMs, maxShiftMs);
        int end = findEnd(words, endMs, maxShiftMs);
        return end >= start ? new Passage(words, start, end)
                : new Passage(words, findStart(words, startMs, 0), findEnd(words, endMs, 0));
    }

    static Passage ofText(List<TimedWord> words, String text, long startMs) {
        String[] parts = text.trim().split("\\s+");
        int match = -1;
        for (int start = 0; start + parts.length <= words.size(); start++) {
            int matching = 0;
            while (matching < parts.length && words.get(start + matching).text.equals(parts[matching])) {
                matching++;
            }
            if (matching == parts.length) {
                match = getNearerStart(words, match, start, startMs);
            }
        }
        return match == -1 ? null : new Passage(words, match, match + parts.length - 1);
    }

    static boolean isSpokenBetween(List<TimedWord> words, long startMs, long endMs) {
        for (TimedWord word : words) {
            if (word.startMs < endMs && word.endMs > startMs) {
                return true;
            }
        }
        return false;
    }

    private static int findStart(List<TimedWord> words, long targetMs, long maxShiftMs) {
        int sentence = -1;
        int pause = -1;
        int nearest = 0;
        for (int i = 0; i < words.size(); i++) {
            nearest = getNearerStart(words, nearest, i, targetMs);
            if (i > 0 && Math.abs(words.get(i).startMs - targetMs) <= maxShiftMs) {
                if (endsSentence(words.get(i - 1).text)) {
                    sentence = getNearerStart(words, sentence, i, targetMs);
                } else if (words.get(i - 1).beforePause) {
                    pause = getNearerStart(words, pause, i, targetMs);
                }
            }
        }
        return targetMs <= 0 ? 0 : sentence != -1 ? sentence : pause != -1 ? pause : nearest;
    }

    private static int findEnd(List<TimedWord> words, long targetMs, long maxShiftMs) {
        int sentence = -1;
        int pause = -1;
        int nearest = 0;
        for (int i = 0; i < words.size(); i++) {
            nearest = getNearerEnd(words, nearest, i, targetMs);
            if (i < words.size() - 1 && Math.abs(words.get(i).endMs - targetMs) <= maxShiftMs) {
                if (endsSentence(words.get(i).text)) {
                    sentence = getNearerEnd(words, sentence, i, targetMs);
                } else if (words.get(i).beforePause) {
                    pause = getNearerEnd(words, pause, i, targetMs);
                }
            }
        }
        return sentence != -1 ? sentence : pause != -1 ? pause : nearest;
    }

    private static int getNearerStart(List<TimedWord> words, int current, int candidate, long targetMs) {
        return current == -1 || Math.abs(words.get(candidate).startMs - targetMs)
                < Math.abs(words.get(current).startMs - targetMs) ? candidate : current;
    }

    private static int getNearerEnd(List<TimedWord> words, int current, int candidate, long targetMs) {
        return current == -1 || Math.abs(words.get(candidate).endMs - targetMs)
                < Math.abs(words.get(current).endMs - targetMs) ? candidate : current;
    }

    private static boolean endsSentence(String word) {
        return word.matches(".*[.!?…。！？][\"'”’»)\\]]*");
    }

    void moveEdgeTo(int index) {
        if (index < start || (index <= end && index - start < end - index)) {
            start = index;
        } else {
            end = index;
        }
    }

    void moveStart(int offset) {
        start = Math.max(0, Math.min(end, start + offset));
    }

    void moveEnd(int offset) {
        end = Math.max(start, Math.min(words.size() - 1, end + offset));
    }

    List<TimedWord> getWords() {
        return words;
    }

    int getStart() {
        return start;
    }

    int getEnd() {
        return end;
    }

    int getStartSec() {
        return (int) (words.get(start).startMs / 1000);
    }

    int getEndSec() {
        return (int) ((words.get(end).endMs + 999) / 1000);
    }

    String getText() {
        StringBuilder text = new StringBuilder();
        for (TimedWord word : words.subList(start, end + 1)) {
            text.append(text.length() == 0 ? "" : " ").append(word.text);
        }
        return text.toString();
    }
}
