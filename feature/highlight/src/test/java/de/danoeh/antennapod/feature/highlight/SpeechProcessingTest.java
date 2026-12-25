package de.danoeh.antennapod.feature.highlight;

import de.danoeh.antennapod.model.feed.Transcript;
import de.danoeh.antennapod.model.feed.TranscriptSegment;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SpeechProcessingTest {
    private static final int RATE = 1000;

    @Test
    public void testNormalSpeechIsNotCollapsed() {
        for (String text : new String[]{"no no no that is very very very good", "bye bye bye bye",
                "on and on and on and on", "I think that I think that is right", ""}) {
            assertEquals(text, RepetitionFilter.collapse(text));
        }
    }

    @Test
    public void testDecoderLoopsAreCollapsed() {
        assertEquals("so the end", RepetitionFilter.collapse("so" + repeat(" the", 20) + " end"));
        assertEquals("hello thank you", RepetitionFilter.collapse("hello" + repeat(" thank you", 12)));
        assertEquals("a b c d", RepetitionFilter.collapse("a b c d a b c d a b c d a b c d"));
    }

    @Test
    public void testShortClipIsOneChunk() {
        assertEquals(Collections.singletonList(28 * RATE),
                SpeechChunker.findChunkEnds(new short[28 * RATE], RATE));
    }

    @Test
    public void testClipIsSplitAtPause() {
        short[] samples = new short[60 * RATE];
        Arrays.fill(samples, (short) 1000);
        Arrays.fill(samples, 22 * RATE, 22 * RATE + RATE / 2, (short) 0);
        int firstEnd = SpeechChunker.findChunkEnds(samples, RATE).get(0);
        assertTrue(firstEnd >= 22 * RATE && firstEnd <= 22 * RATE + RATE / 2);
    }

    @Test
    public void testChunksCoverEveryClipLength() {
        for (int seconds = 1; seconds <= 300; seconds++) {
            List<Integer> ends = SpeechChunker.findChunkEnds(new short[seconds * RATE], RATE);
            int start = 0;
            for (int end : ends) {
                assertTrue(end > start && end - start <= SpeechChunker.MAX_CHUNK_SEC * RATE);
                start = end;
            }
            assertEquals(seconds * RATE, start);
        }
    }

    @Test
    public void testPcmIsTrimmedAndMixedDown() {
        PcmCollector collector = new PcmCollector(2000, 5000);
        collector.add(pcm(0, 0, 10, 20, 100, 200, 300, 500), 0, RATE, 2);
        collector.add(pcm(7, 9, 50, 50), 4000, RATE, 2);
        AudioClip clip = collector.toClip();
        assertEquals(RATE, clip.sampleRate);
        assertArrayEquals(new short[]{150, 400, 8}, clip.samples);
        assertNull(new PcmCollector(0, 1000).toClip());
    }

    @Test
    public void testTranscriptIncludesPartiallyOverlappingSegments() {
        Transcript transcript = new Transcript();
        transcript.addSegment(new TranscriptSegment(0, 10000, "before", null));
        transcript.addSegment(new TranscriptSegment(10000, 30000, "long", null));
        transcript.addSegment(new TranscriptSegment(30000, 40000, "inside", null));
        transcript.addSegment(new TranscriptSegment(50000, 60000, "after", null));
        assertEquals("long inside", HighlightCaptureViewModel.extractFromTranscript(transcript, 50000, 30));
    }

    private static ByteBuffer pcm(int... samples) {
        ByteBuffer buffer = ByteBuffer.allocate(samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int sample : samples) {
            buffer.putShort((short) sample);
        }
        buffer.flip();
        return buffer;
    }

    private static String repeat(String text, int count) {
        return String.join("", Collections.nCopies(count, text));
    }
}
