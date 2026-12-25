package de.danoeh.antennapod.feature.highlight;

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;
import androidx.work.Configuration;
import androidx.work.WorkManager;

import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.storage.database.PodDBAdapter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

import java.util.Collections;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class HighlightPassageViewModelTest {
    private static final String WORDS = "So we wait. The brain cleans up at night. Then we wake up.";
    private Application application;

    @Before
    public void setUp() {
        application = ApplicationProvider.getApplicationContext();
        PodDBAdapter.init(application);
        PodDBAdapter.deleteDatabase();
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(application, new Configuration.Builder().build());
        }
    }

    @After
    public void tearDown() {
        PodDBAdapter.tearDownTests();
    }

    @Test
    public void testSavesSelectedWordsAndTimes() throws Exception {
        long id = store("The brain cleans up at night.");
        HighlightPassageViewModel viewModel = load(id, PodcastHighlight.TEXT_READY);
        assertEquals("The brain cleans up at night.", viewModel.getPassage().getValue().getText());
        assertFalse(viewModel.isChanged());
        viewModel.moveEdgeTo(12);
        viewModel.moveStart(1);
        assertTrue(viewModel.isChanged());
        viewModel.save();
        waitFor(() -> viewModel.getSaved().getValue() != null);
        PodcastHighlight highlight = DBReader.getPodcastHighlight(id);
        assertEquals("brain cleans up at night. Then we wake up.", highlight.getText());
        assertEquals("note", highlight.getNote());
        assertEquals(PodcastHighlight.SYNC_PENDING, highlight.getSyncedReadwise());
        assertTrue(highlight.getDisplayPositionSec() < highlight.getPositionSec());
    }

    @Test
    public void testHighlightWithoutTextCanBeSavedUnchanged() throws Exception {
        assertTrue(load(store(""), PodcastHighlight.TEXT_READY).isChanged());
    }

    @Test
    public void testExplainsMissingAudio() throws Exception {
        HighlightPassageViewModel viewModel = load(store("text"), PodcastHighlight.TEXT_NOT_DOWNLOADED);
        assertEquals(Integer.valueOf(R.string.capture_streaming_warning), viewModel.getProblem().getValue());
        assertFalse(viewModel.isChanged());
    }

    private HighlightPassageViewModel load(long id, int status) throws Exception {
        HighlightPassageViewModel viewModel = new HighlightPassageViewModel(application,
                new HighlightTranscriber(application) {
                    @Override
                    Words loadWords(FeedItem feedItem, int startMs, int endMs, int marginMs) {
                        return new Words(status, status == PodcastHighlight.TEXT_READY
                                ? TimedWord.spread(WORDS, 60000, 80000) : Collections.emptyList());
                    }
                });
        viewModel.init(id);
        waitFor(() -> viewModel.getPassage().getValue() != null || viewModel.getProblem().getValue() != null);
        return viewModel;
    }

    private static long store(String text) throws Exception {
        PodcastHighlight highlight = new PodcastHighlight(
                1, "podcast", "episode", "url", null, text, "note", 75, 1);
        highlight.setStartPositionSec(63);
        highlight.setSyncedReadwise(PodcastHighlight.SYNC_SYNCED);
        DBWriter.savePodcastHighlight(highlight).get();
        return highlight.getId();
    }

    private static void waitFor(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 500 && !condition.getAsBoolean(); i++) {
            Thread.sleep(10);
            ShadowLooper.idleMainLooper();
        }
        assertTrue(condition.getAsBoolean());
    }
}
