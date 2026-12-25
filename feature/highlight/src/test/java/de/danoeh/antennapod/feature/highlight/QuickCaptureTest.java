package de.danoeh.antennapod.feature.highlight;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Vibrator;
import android.os.VibratorManager;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;
import androidx.work.Configuration;
import androidx.work.WorkManager;

import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.storage.database.PodDBAdapter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
public class QuickCaptureTest {
    private final FakeServer server = new FakeServer();
    private Context context;
    private long mediaId;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        PodDBAdapter.init(context);
        PodDBAdapter.deleteDatabase();
        WhisperPreferences.init(context);
        ReadwisePreferences.init(context);
        RoamPreferences.init(context);
        ReadwisePreferences.setApiToken("token");
        mediaId = storeEpisode();
    }

    @After
    public void tearDown() {
        PodDBAdapter.tearDownTests();
    }

    @Test
    public void testStoresHighlightBeforeTextIsKnown() {
        assertTrue(QuickCapture.store(mediaId, 100000));
        PodcastHighlight highlight = getHighlight();
        assertEquals("", highlight.getText());
        assertEquals("podcast", highlight.getPodcastName());
        assertEquals(40, highlight.getPlaybackPositionSec());
        assertEquals(PodcastHighlight.TEXT_PENDING, highlight.getTextStatus());
        assertEquals(PodcastHighlight.SYNC_PENDING, highlight.getSyncedReadwise());
        assertEquals(PodcastHighlight.SYNC_NOT_REQUESTED, highlight.getSyncedRoam());
    }

    @Test
    public void testUnknownEpisodeIsNotStored() {
        assertFalse(QuickCapture.store(12345, 100000));
        assertTrue(DBReader.getPodcastHighlights().isEmpty());
    }

    @Test
    public void testSyncsOnlyAfterTextIsReady() throws Exception {
        QuickCapture.store(mediaId, 100000);
        sync();
        assertTrue(server.requests.isEmpty());
        assertEquals(PodcastHighlight.SYNC_PENDING, getHighlight().getSyncedReadwise());

        HighlightTranscriptionWorker.transcribePending(new FakeTranscriber(PodcastHighlight.TEXT_READY, "spoken"));
        assertEquals("spoken", getHighlight().getText());
        server.respond(200, "[{\"id\": 1, \"modified_highlights\": [1337]}]");
        sync();
        assertEquals(1, server.requests.size());
        assertTrue(server.bodies.get(0).contains("spoken"));
        assertEquals(PodcastHighlight.SYNC_SYNCED, getHighlight().getSyncedReadwise());
    }

    @Test
    public void testTranscribesCapturedPassage() throws Exception {
        QuickCapture.store(mediaId, 100000);
        FakeTranscriber transcriber = new FakeTranscriber(PodcastHighlight.TEXT_READY, "spoken");
        HighlightTranscriptionWorker.transcribePending(transcriber);
        HighlightTranscriptionWorker.transcribePending(transcriber);
        assertEquals(1, transcriber.calls);
        assertEquals(100000, transcriber.positionMs);
        assertEquals(60, transcriber.lookbackSec);
        assertEquals(42, getHighlight().getDisplayPositionSec());
        assertEquals(97, getHighlight().getPositionSec());
        assertFalse(getHighlight().isTextEdited());
    }

    @Test
    public void testFailureKeepsHighlightAndCanBeRetried() throws Exception {
        QuickCapture.store(mediaId, 100000);
        HighlightTranscriptionWorker.transcribePending(new HighlightTranscriber(context));
        assertEquals(PodcastHighlight.TEXT_NOT_DOWNLOADED, getHighlight().getTextStatus());
        assertEquals(40, getHighlight().getDisplayPositionSec());
        assertEquals(100, getHighlight().getPositionSec());
        DBWriter.updatePodcastHighlightTextStatus(getHighlight().getId(),
                PodcastHighlight.TEXT_NOT_DOWNLOADED, PodcastHighlight.TEXT_PENDING).get();
        HighlightTranscriptionWorker.transcribePending(new FakeTranscriber(PodcastHighlight.TEXT_READY, "spoken"));
        assertEquals("spoken", getHighlight().getText());
    }

    @Test
    public void testTextTypedMeanwhileIsKept() throws Exception {
        QuickCapture.store(mediaId, 100000);
        HighlightTranscriptionWorker.transcribePending(new FakeTranscriber(PodcastHighlight.TEXT_READY, "spoken") {
            @Override
            Result transcribe(FeedItem feedItem, int positionMs, int lookbackSec) {
                try {
                    DBWriter.updatePodcastHighlightTextAndNote(getHighlight().getId(), "typed", "").get();
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                return super.transcribe(feedItem, positionMs, lookbackSec);
            }
        });
        assertEquals("typed", getHighlight().getText());
        assertEquals(PodcastHighlight.TEXT_READY, getHighlight().getTextStatus());
    }

    @Test
    public void testCrashDuringTranscriptionIsNotRepeated() throws Exception {
        QuickCapture.store(mediaId, 100000);
        DBWriter.updatePodcastHighlightTextStatus(getHighlight().getId(),
                PodcastHighlight.TEXT_PENDING, PodcastHighlight.TEXT_IN_PROGRESS).get();
        FakeTranscriber transcriber = new FakeTranscriber(PodcastHighlight.TEXT_READY, "spoken");
        HighlightTranscriptionWorker.transcribePending(transcriber);
        assertEquals(0, transcriber.calls);
        assertEquals(PodcastHighlight.TEXT_FAILED, getHighlight().getTextStatus());
    }

    @Test
    public void testStoppedWorkContinuesLater() throws Exception {
        QuickCapture.store(mediaId, 100000);
        HighlightTranscriptionWorker.transcribePending(new FakeTranscriber(PodcastHighlight.TEXT_FAILED, "") {
            @Override
            Result transcribe(FeedItem feedItem, int positionMs, int lookbackSec) {
                cancel();
                return super.transcribe(feedItem, positionMs, lookbackSec);
            }
        });
        assertEquals(PodcastHighlight.TEXT_PENDING, getHighlight().getTextStatus());
    }

    @Test
    public void testVibratesOnlyWhenSavedAndEnabled() {
        WorkManager.initialize(context, new Configuration.Builder()
                .setExecutor(command -> { }).setTaskExecutor(command -> { }).build());
        Vibrator vibrator = ((VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE))
                .getDefaultVibrator();
        QuickCapture quickCapture = new QuickCapture(context);
        SharedPreferences.Editor prefs = PreferenceManager.getDefaultSharedPreferences(context).edit();
        prefs.putBoolean(WhisperPreferences.PREF_CAPTURE_SOUND, false).commit();

        quickCapture.onStored(false);
        assertFalse(shadowOf(vibrator).isVibrating());

        prefs.putBoolean(WhisperPreferences.PREF_CAPTURE_VIBRATION, false).commit();
        quickCapture.onStored(true);
        assertFalse(shadowOf(vibrator).isVibrating());

        prefs.remove(WhisperPreferences.PREF_CAPTURE_VIBRATION).commit();
        shadowOf(vibrator).setHasVibrator(false);
        quickCapture.onStored(true);
        assertFalse(shadowOf(vibrator).isVibrating());

        shadowOf(vibrator).setHasVibrator(true);
        quickCapture.onStored(true);
        assertTrue(shadowOf(vibrator).isVibrating());
    }

    private void sync() throws Exception {
        new HighlightSyncer(new ReadwiseSyncService("token", server.client()), null).syncPending();
    }

    private static PodcastHighlight getHighlight() {
        assertEquals(1, DBReader.getPodcastHighlights().size());
        return DBReader.getPodcastHighlights().get(0);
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
        return item.getMedia().getId();
    }

    private class FakeTranscriber extends HighlightTranscriber {
        private final Result result;
        int calls;
        int positionMs;
        int lookbackSec;

        FakeTranscriber(int status, String text) {
            super(context);
            result = new Result(status, text, 42, 97);
        }

        @Override
        Result transcribe(FeedItem feedItem, int positionMs, int lookbackSec) {
            calls++;
            this.positionMs = positionMs;
            this.lookbackSec = lookbackSec;
            return result;
        }
    }
}
