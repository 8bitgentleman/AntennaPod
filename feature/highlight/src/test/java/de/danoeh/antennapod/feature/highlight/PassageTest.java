package de.danoeh.antennapod.feature.highlight;

import de.danoeh.antennapod.model.feed.Transcript;
import de.danoeh.antennapod.model.feed.TranscriptSegment;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PassageTest {
    private static final int SHIFT = 5000;

    @Test
    public void testPassageStartsAndEndsWithSentences() {
        List<TimedWord> words = words("so we go. One two three. Four five six! And then we");
        assertEquals("One two three. Four five six!", passage(words, 2000, 10000));
        assertEquals("One two three. Four five six!", passage(words, 4000, 8000));
    }

    @Test
    public void testPauseIsUsedWithoutPunctuation() {
        List<TimedWord> words = TimedWord.spread("a b c", 0, 5000);
        words.addAll(TimedWord.spread("d e f", 6000, 11000));
        words.addAll(TimedWord.spread("g h i", 12000, 17000));
        assertEquals("d e f", passage(words, 4000, 12500));
    }

    @Test
    public void testNearestWordIsUsedWithoutPause() {
        assertEquals("c d e", passage(words("a b c d e f g h"), 2000, 5000));
    }

    @Test
    public void testDistantSentencesAreIgnored() {
        List<TimedWord> words = words("a. b c d e f g h i j k l m n o. p");
        assertEquals("i j", passage(words, 8000, 9500));
    }

    @Test
    public void testPassageAtStartOfEpisodeKeepsFirstWord() {
        assertEquals("a b. c d.", passage(words("a b. c d. e"), 0, 3500));
    }

    @Test
    public void testSentenceLongerThanPassageIsNotTurnedAround() {
        assertEquals("c", passage(words("a b c d e. F g"), 2500, 3000));
    }

    @Test
    public void testAbbreviatedQuotesEndSentences() {
        assertEquals("He said \"go.\"", passage(words("Ok. He said \"go.\" And we went"), 1000, 4500));
    }

    @Test
    public void testEveryPassageIsValid() {
        List<TimedWord> words = words("One. two three. Four five six seven? Eight nine");
        for (int start = 0; start < 12000; start += 500) {
            for (int end = start; end < 12000; end += 500) {
                Passage passage = Passage.atSentences(words, start, end, SHIFT);
                assertTrue(passage.getStart() <= passage.getEnd());
                assertTrue(passage.getStartSec() <= passage.getEndSec());
                assertFalse(passage.getText().isEmpty());
            }
        }
    }

    @Test
    public void testTextIsFoundNearestToItsPosition() {
        List<TimedWord> words = words("yes no yes no yes no");
        assertEquals(2, Passage.ofText(words, " yes  no ", 2400).getStart());
        assertEquals(4, Passage.ofText(words, "yes no", 9000).getStart());
        assertNull(Passage.ofText(words, "yes maybe", 0));
        assertNull(Passage.ofText(words, "", 0));
    }

    @Test
    public void testTappedWordMovesNearestEdge() {
        Passage passage = Passage.ofText(words("a b c d e f g h"), "c d e f", 0);
        passage.moveEdgeTo(0);
        assertEquals("a b c d e f", passage.getText());
        passage.moveEdgeTo(7);
        assertEquals("a b c d e f g h", passage.getText());
        passage.moveEdgeTo(1);
        passage.moveEdgeTo(6);
        assertEquals("b c d e f g", passage.getText());
        passage.moveStart(-5);
        passage.moveEnd(-20);
        assertEquals("a", passage.getText());
        passage.moveEnd(100);
        passage.moveStart(100);
        assertEquals("h", passage.getText());
    }

    @Test
    public void testTranscriptWordsAroundPassage() {
        Transcript transcript = new Transcript();
        transcript.addSegment(new TranscriptSegment(0, 10000, "before", null));
        transcript.addSegment(new TranscriptSegment(10000, 30000, "aaaa bbbb", null));
        transcript.addSegment(new TranscriptSegment(30000, 40000, " inside ", null));
        transcript.addSegment(new TranscriptSegment(50000, 60000, "after", null));
        List<TimedWord> words = HighlightTranscriber.extractWords(transcript, 20000, 50000);
        assertEquals(2, words.size());
        assertEquals("bbbb", words.get(0).text);
        assertEquals("inside", words.get(1).text);
        assertTrue(Passage.isSpokenBetween(words, 25000, 26000));
        assertFalse(Passage.isSpokenBetween(words, 40000, 50000));
    }

    private static String passage(List<TimedWord> words, long startMs, long endMs) {
        return Passage.atSentences(words, startMs, endMs, SHIFT).getText();
    }

    private static List<TimedWord> words(String text) {
        List<TimedWord> words = new ArrayList<>();
        String[] parts = text.split(" ");
        for (int i = 0; i < parts.length; i++) {
            words.add(new TimedWord(parts[i], i * 1000L, i * 1000L + 900, false));
        }
        return words;
    }
}
