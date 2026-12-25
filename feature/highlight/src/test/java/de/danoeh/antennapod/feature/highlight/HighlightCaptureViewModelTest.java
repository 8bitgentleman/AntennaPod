package de.danoeh.antennapod.feature.highlight;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;

import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.PodDBAdapter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class HighlightCaptureViewModelTest {
    private HighlightCaptureViewModel viewModel;
    private long feedItemId;

    @Before
    public void setUp() {
        Application application = ApplicationProvider.getApplicationContext();
        PodDBAdapter.init(application);
        PodDBAdapter.deleteDatabase();
        WhisperPreferences.init(application);
        viewModel = new HighlightCaptureViewModel(application);
        feedItemId = storeEpisode();
    }

    @After
    public void tearDown() {
        PodDBAdapter.tearDownTests();
    }

    @Test
    public void testSaveStoresPassageStart() throws Exception {
        viewModel.init(feedItemId, 100000);
        viewModel.setLookbackSec(30);
        viewModel.save("text", "note", false, false);
        waitFor(() -> viewModel.getSaveResult().getValue() == HighlightCaptureViewModel.SaveResult.SAVED);
        List<PodcastHighlight> highlights = DBReader.getPodcastHighlights();
        assertEquals(1, highlights.size());
        assertEquals("text", highlights.get(0).getText());
        assertEquals("podcast", highlights.get(0).getPodcastName());
        assertEquals(70, highlights.get(0).getPlaybackPositionSec());
        assertEquals(PodcastHighlight.SYNC_NOT_REQUESTED, highlights.get(0).getSyncedReadwise());
        assertEquals(PodcastHighlight.SYNC_NOT_REQUESTED, highlights.get(0).getSyncedRoam());
    }

    @Test
    public void testDoubleTapSavesOnce() throws Exception {
        viewModel.init(feedItemId, 100000);
        viewModel.save("text", "", false, false);
        viewModel.save("text", "", false, false);
        waitFor(() -> viewModel.getSaveResult().getValue() == HighlightCaptureViewModel.SaveResult.SAVED);
        assertEquals(1, DBReader.getPodcastHighlights().size());
    }

    @Test
    public void testStreamedEpisodeExplainsWhyTextIsEmpty() throws Exception {
        viewModel.init(feedItemId, 100000);
        viewModel.startTranscription();
        waitFor(() -> viewModel.getState().getValue() == HighlightCaptureViewModel.State.EDITING);
        assertEquals(Integer.valueOf(R.string.capture_streaming_warning), viewModel.getProblem().getValue());
        assertEquals("", viewModel.getTranscript().getValue());
    }

    @Test
    public void testMissingEpisodeReportsFailure() throws Exception {
        viewModel.init(12345, 100000);
        viewModel.save("text", "", false, false);
        waitFor(() -> viewModel.getSaveResult().getValue() == HighlightCaptureViewModel.SaveResult.FAILED);
        assertTrue(DBReader.getPodcastHighlights().isEmpty());
    }

    private static void waitFor(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 500 && !condition.getAsBoolean(); i++) {
            Thread.sleep(10);
            ShadowLooper.idleMainLooper();
        }
        assertTrue(condition.getAsBoolean());
    }

    private static long storeEpisode() {
        Feed feed = new Feed("https://example.com/feed", null, "podcast");
        FeedItem item = new FeedItem(0, "episode", "id", "link", new Date(), FeedItem.PLAYED, feed);
        item.setMedia(new FeedMedia(item, "https://example.com/a.mp3", 1, "audio/mpeg"));
        feed.setItems(new ArrayList<>(Collections.singletonList(item)));
        PodDBAdapter adapter = PodDBAdapter.getInstance();
        adapter.open();
        adapter.setCompleteFeed(feed);
        adapter.close();
        return item.getId();
    }
}
