package de.danoeh.antennapod.ui.screen.playback.audio;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;

import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.storage.database.PodDBAdapter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class AudioPlayerFragmentTest {
    private FeedMedia media;

    @Before
    public void setUp() throws Exception {
        PodDBAdapter.init(ApplicationProvider.getApplicationContext());
        PodDBAdapter.deleteDatabase();
        FeedItem item = new FeedItem();
        item.setId(7);
        media = new FeedMedia(item, "https://example.com/a.mp3", 1, "audio/mpeg");
        save(7, 50);
        save(7, 101);
        save(8, 20);
    }

    @After
    public void tearDown() {
        PodDBAdapter.tearDownTests();
    }

    @Test
    public void testHighlightPositionsOfEpisode() {
        media.setDuration(100000);
        List<Float> positions = AudioPlayerFragment.getHighlightPositions(media);
        assertEquals(Collections.singletonList(0.5f), positions);
    }

    @Test
    public void testNoHighlightPositionsWithoutDuration() {
        media.setDuration(0);
        assertEquals(Collections.emptyList(), AudioPlayerFragment.getHighlightPositions(media));
    }

    private static void save(long feedItemId, int positionSec) throws Exception {
        DBWriter.savePodcastHighlight(new PodcastHighlight(feedItemId, "podcast", "episode", "link", null,
                "text", "", positionSec, 0)).get();
    }
}
