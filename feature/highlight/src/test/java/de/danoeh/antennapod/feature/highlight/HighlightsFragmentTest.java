package de.danoeh.antennapod.feature.highlight;

import de.danoeh.antennapod.model.feed.PodcastHighlight;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class HighlightsFragmentTest {
    private final PodcastHighlight sleep = create("Sleep repairs the BRAIN", "ask Anna", true);
    private final PodcastHighlight coffee = create("Coffee blocks adenosine", null, false);
    private final PodcastHighlight untranscribed = create(null, "Brain", false);
    private final List<PodcastHighlight> all = Arrays.asList(sleep, coffee, untranscribed);

    @Test
    public void testEmptyFilterKeepsEverythingInOrder() {
        assertEquals(all, HighlightsFragment.filterHighlights(all, "", false));
        assertEquals(all, HighlightsFragment.filterHighlights(all, " \n ", false));
    }

    @Test
    public void testSearchIgnoresCaseAndLooksInTextAndNote() {
        assertEquals(Arrays.asList(sleep, untranscribed), HighlightsFragment.filterHighlights(all, "brain", false));
        assertEquals(Collections.singletonList(coffee), HighlightsFragment.filterHighlights(all, "ADENO", false));
        assertEquals(Collections.emptyList(), HighlightsFragment.filterHighlights(all, "null", false));
        assertEquals(Collections.emptyList(), HighlightsFragment.filterHighlights(all, "podcast", false));
    }

    @Test
    public void testEveryTermMustOccurInEitherField() {
        assertEquals(Collections.singletonList(sleep),
                HighlightsFragment.filterHighlights(all, " anna   repairs ", false));
        assertEquals(Collections.emptyList(), HighlightsFragment.filterHighlights(all, "anna coffee", false));
    }

    @Test
    public void testStarredIsCombinedWithSearch() {
        assertEquals(Collections.singletonList(sleep), HighlightsFragment.filterHighlights(all, "", true));
        assertEquals(Collections.singletonList(sleep), HighlightsFragment.filterHighlights(all, "brain", true));
        assertEquals(Collections.emptyList(), HighlightsFragment.filterHighlights(all, "coffee", true));
    }

    private static PodcastHighlight create(String text, String note, boolean starred) {
        PodcastHighlight highlight = new PodcastHighlight(1, "podcast", "episode", null, null, text, note, 100, 5);
        highlight.setStarred(starred);
        return highlight;
    }
}
