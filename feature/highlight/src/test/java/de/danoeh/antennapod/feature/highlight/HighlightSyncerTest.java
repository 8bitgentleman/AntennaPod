package de.danoeh.antennapod.feature.highlight;

import android.content.Context;

import androidx.test.platform.app.InstrumentationRegistry;

import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.storage.database.PodDBAdapter;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Collections;

import okhttp3.OkHttpClient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class HighlightSyncerTest {
    private static final String CREATED = "[{\"id\": 1, \"modified_highlights\": [1337]}]";
    private static final int NONE = PodcastHighlight.SYNC_NOT_REQUESTED;
    private static final int PENDING = PodcastHighlight.SYNC_PENDING;
    private static final int SYNCED = PodcastHighlight.SYNC_SYNCED;
    private static final int ERROR = PodcastHighlight.SYNC_ERROR;

    private final FakeServer server = new FakeServer();

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        PodDBAdapter.init(context);
        PodDBAdapter.deleteDatabase();
        RoamPreferences.init(context);
        ReadwisePreferences.init(context);
    }

    @After
    public void tearDown() {
        PodDBAdapter.tearDownTests();
    }

    @Test
    public void testReadwiseCreateStoresId() throws Exception {
        long id = store(PENDING, NONE);
        server.respond(200, CREATED);
        assertFalse(sync(server.client(), null).isRetryNeeded());
        assertStatus(id, SYNCED, NONE);
        assertEquals(1337, DBReader.getPodcastHighlight(id).getReadwiseId());
        JSONObject sent = new JSONObject(server.bodies.get(0)).getJSONArray("highlights").getJSONObject(0);
        assertEquals("time_offset", sent.getString("location_type"));
        assertEquals(40, sent.getInt("location"));
        assertEquals("https://example.com/a.mp3#t=40&highlight=5", sent.getString("highlight_url"));
    }

    @Test
    public void testEditUpdatesExistingReadwiseHighlight() throws Exception {
        long id = store(PENDING, NONE);
        server.respond(200, CREATED).respond(200, "{}");
        sync(server.client(), null);
        DBWriter.updatePodcastHighlightTextAndNote(id, "edited", "new note").get();
        sync(server.client(), null);
        assertStatus(id, SYNCED, NONE);
        assertEquals("PATCH https://readwise.io/api/v2/highlights/1337/", server.requests.get(1));
        JSONObject sent = new JSONObject(server.bodies.get(1));
        assertEquals("edited", sent.getString("text"));
        assertEquals("new note", sent.getString("note"));
        assertEquals(40, sent.getInt("location"));
    }

    @Test
    public void testNewPassageUpdatesReadwiseLocation() throws Exception {
        long id = storeSynced(1337);
        DBWriter.updatePodcastHighlightPassage(id, 35, 90, "longer").get();
        server.respond(200, "{}");
        sync(server.client(), null);
        assertStatus(id, SYNCED, NONE);
        assertEquals(35, new JSONObject(server.bodies.get(0)).getInt("location"));
    }

    @Test
    public void testRequestedDeletionReachesReadwise() throws Exception {
        long id = storeSynced(1337);
        long keptId = storeSynced(42);
        sync(server.client(), null);
        assertTrue(server.requests.isEmpty());
        DBWriter.requestPodcastHighlightDeletion(id, true, false).get();
        server.respond(204, "");
        HighlightSyncer syncer = sync(server.client(), null);
        assertFalse(syncer.isRetryNeeded());
        assertTrue(syncer.getFailureMessages().isEmpty());
        assertEquals(Collections.singletonList("DELETE https://readwise.io/api/v2/highlights/1337/"),
                server.requests);
        assertNull(DBReader.getPodcastHighlight(id));
        assertStatus(keptId, SYNCED, NONE);
    }

    @Test
    public void testHighlightAlreadyDeletedOnReadwise() throws Exception {
        long id = storeSynced(1337);
        DBWriter.requestPodcastHighlightDeletion(id, true, false).get();
        server.respond(404, "");
        assertTrue(sync(server.client(), null).getFailureMessages().isEmpty());
        assertNull(DBReader.getPodcastHighlight(id));
    }

    @Test
    public void testDeletionIsRetriedWhenOffline() throws Exception {
        long id = storeSynced(1337);
        long otherId = storeSynced(42);
        DBWriter.requestPodcastHighlightDeletion(id, true, false).get();
        DBWriter.requestPodcastHighlightDeletion(otherId, true, false).get();
        assertTrue(sync(server.client(), null).isRetryNeeded());
        assertEquals(1, server.requests.size());
        assertEquals(2, DBReader.getPodcastHighlightsToDelete().size());
        server.respond(204, "").respond(204, "");
        assertFalse(sync(server.client(), null).isRetryNeeded());
        assertEquals(3, server.requests.size());
        assertTrue(DBReader.getPodcastHighlightsToDelete().isEmpty());
    }

    @Test
    public void testDeletionWaitsForValidToken() throws Exception {
        long id = storeSynced(1337);
        DBWriter.requestPodcastHighlightDeletion(id, true, false).get();
        server.respond(401, "");
        HighlightSyncer syncer = sync(server.client(), null);
        assertFalse(syncer.isRetryNeeded());
        assertEquals(Collections.singleton(R.string.readwise_token_invalid_dialog), syncer.getFailureMessages());
        assertFalse(sync(null, null).isRetryNeeded());
        assertStatus(id, SYNCED, NONE);
        server.respond(204, "");
        sync(server.client(), null);
        assertNull(DBReader.getPodcastHighlight(id));
    }

    @Test
    public void testRejectedDeletionIsReportedOnce() throws Exception {
        long id = storeSynced(1337);
        DBWriter.requestPodcastHighlightDeletion(id, true, false).get();
        server.respond(400, "");
        assertEquals(Collections.singleton(R.string.highlight_delete_readwise_failed_toast),
                sync(server.client(), null).getFailureMessages());
        assertNull(DBReader.getPodcastHighlight(id));
    }

    @Test
    public void testHighlightDeletedBeforeItWasSent() throws Exception {
        long id = store(PENDING, PENDING);
        DBWriter.requestPodcastHighlightDeletion(id, true, true).get();
        sync(server.client(), server.client());
        assertTrue(server.requests.isEmpty());
        assertNull(DBReader.getPodcastHighlight(id));
    }

    @Test
    public void testDeletionIsOnlyOfferedForExistingCopies() {
        PodcastHighlight highlight = create(PENDING, PENDING);
        ReadwisePreferences.setApiToken(null);
        assertFalse(HighlightEditBottomSheet.canDeleteFromReadwise(highlight));
        assertFalse(HighlightEditBottomSheet.canDeleteFromRoam(highlight));
        ReadwisePreferences.setApiToken("token");
        RoamPreferences.connect("matt", "token", true);
        assertTrue(HighlightEditBottomSheet.canDeleteFromReadwise(highlight));
        assertTrue(HighlightEditBottomSheet.canDeleteFromRoam(highlight));
        highlight.setSyncedReadwise(ERROR);
        highlight.setSyncedRoam(SYNCED);
        assertFalse(HighlightEditBottomSheet.canDeleteFromReadwise(highlight));
        assertFalse(HighlightEditBottomSheet.canDeleteFromRoam(highlight));
        highlight.setReadwiseId(1337);
        highlight.setRoamBlock("matt/abcdefghi");
        assertTrue(HighlightEditBottomSheet.canDeleteFromReadwise(highlight));
        assertTrue(HighlightEditBottomSheet.canDeleteFromRoam(highlight));
        RoamPreferences.connect("matt", "token", false);
        assertFalse(HighlightEditBottomSheet.canDeleteFromRoam(highlight));
        RoamPreferences.connect("other", "token", true);
        assertFalse(HighlightEditBottomSheet.canDeleteFromRoam(highlight));
        RoamPreferences.connect("matt", "token", true);
        highlight.setSyncedReadwise(NONE);
        highlight.setSyncedRoam(NONE);
        assertFalse(HighlightEditBottomSheet.canDeleteFromReadwise(highlight));
        assertFalse(HighlightEditBottomSheet.canDeleteFromRoam(highlight));
    }

    @Test
    public void testHighlightDeletedOnReadwiseIsCreatedAgain() throws Exception {
        long id = store(PENDING, NONE);
        server.respond(200, CREATED).respond(404, "").respond(200, CREATED.replace("1337", "42"));
        sync(server.client(), null);
        DBWriter.updatePodcastHighlightTextAndNote(id, "edited", "").get();
        sync(server.client(), null);
        assertEquals(3, server.requests.size());
        assertEquals(42, DBReader.getPodcastHighlight(id).getReadwiseId());
    }

    @Test
    public void testReadwiseRetriesTemporaryFailures() throws Exception {
        long id = store(PENDING, NONE);
        assertTrue(sync(server.client(), null).isRetryNeeded());
        server.respond(429, "").respond(503, "");
        assertTrue(sync(server.client(), null).isRetryNeeded());
        assertTrue(sync(server.client(), null).isRetryNeeded());
        assertStatus(id, PENDING, NONE);
    }

    @Test
    public void testInvalidTokenKeepsHighlightPending() throws Exception {
        long id = store(PENDING, NONE);
        store(PENDING, NONE);
        server.respond(401, "");
        HighlightSyncer syncer = sync(server.client(), null);
        assertFalse(syncer.isRetryNeeded());
        assertEquals(Collections.singleton(R.string.readwise_token_invalid_dialog), syncer.getFailureMessages());
        assertEquals(1, server.requests.size());
        assertStatus(id, PENDING, NONE);
    }

    @Test
    public void testRejectedHighlightDoesNotBlockOthers() throws Exception {
        store(PENDING, NONE);
        store(PENDING, NONE);
        server.respond(400, "").respond(200, CREATED);
        assertFalse(sync(server.client(), null).isRetryNeeded());
        assertEquals(1, DBReader.getPodcastHighlights().stream()
                .filter(h -> h.getSyncedReadwise() == ERROR).count());
        assertEquals(1, DBReader.getPodcastHighlights().stream()
                .filter(h -> h.getSyncedReadwise() == SYNCED).count());
    }

    @Test
    public void testOnlyRequestedServicesAreUsed() throws Exception {
        long id = store(NONE, PENDING);
        server.respond(200, "").respond(200, "");
        sync(server.client(), server.client());
        assertStatus(id, NONE, SYNCED);
        assertEquals("POST https://append-api.roamresearch.com/api/graph/my%20graph/append-blocks",
                server.requests.get(0));
        assertEquals(2, server.requests.size());
        assertTrue(server.bodies.get(1).contains("nest-under"));
    }

    @Test
    public void testRoamPageIsInitializedOncePerGraph() throws Exception {
        store(NONE, PENDING);
        store(NONE, PENDING);
        server.respond(200, "").respond(200, "").respond(200, "");
        sync(null, server.client());
        assertEquals(3, server.requests.size());
        assertTrue(RoamPreferences.isPageInitialized("my graph", "podcast"));
        assertFalse(RoamPreferences.isPageInitialized("other", "podcast"));
    }

    @Test
    public void testRoamRetriesWhenNothingWasSent() throws Exception {
        long id = store(NONE, PENDING);
        assertTrue(sync(null, server.client()).isRetryNeeded());
        server.respond(429, "");
        assertTrue(sync(null, server.client()).isRetryNeeded());
        assertStatus(id, NONE, PENDING);
    }

    @Test
    public void testRoamDoesNotResendWhenResultIsUnknown() throws Exception {
        RoamPreferences.markPageInitialized("my graph", "podcast");
        long id = store(NONE, PENDING);
        server.respond(500, "");
        HighlightSyncer syncer = sync(null, server.client());
        assertFalse(syncer.isRetryNeeded());
        assertEquals(Collections.singleton(R.string.roam_result_unknown_toast), syncer.getFailureMessages());
        assertStatus(id, NONE, ERROR);
        sync(null, server.client());
        assertEquals(1, server.requests.size());
    }

    @Test
    public void testRoamConnectionLostAfterSendingIsUnknown() throws Exception {
        RoamPreferences.markPageInitialized("my graph", "podcast");
        try (ServerSocket socket = new ServerSocket(0)) {
            Thread thread = new Thread(() -> dropConnection(socket));
            thread.start();
            OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> chain.proceed(
                    chain.request().newBuilder().url("http://localhost:" + socket.getLocalPort()).build())).build();
            RoamSyncService service = new RoamSyncService("token", "my graph", client);
            assertEquals(SyncResult.UNKNOWN, service.syncHighlight(create(NONE, PENDING)));
            thread.join();
        }
    }

    @Test
    public void testTokenWithIllegalCharactersIsDenied() {
        assertEquals(SyncResult.ACCESS_DENIED,
                new ReadwiseSyncService("to\nken", server.client()).syncHighlight(create(PENDING, NONE)));
        assertEquals(SyncResult.ACCESS_DENIED,
                new RoamSyncService("to\nken", "graph", server.client()).syncHighlight(create(NONE, PENDING)));
    }

    @Test
    public void testNormalizeGraphName() {
        assertEquals("matt", RoamPreferences.normalizeGraphName(" matt "));
        assertEquals("matt", RoamPreferences.normalizeGraphName("https://roamresearch.com/#/app/matt/page/abc"));
    }

    private static void dropConnection(ServerSocket serverSocket) {
        try (Socket socket = serverSocket.accept()) {
            socket.getInputStream().read();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private HighlightSyncer sync(OkHttpClient readwise, OkHttpClient roam) throws Exception {
        HighlightSyncer syncer = new HighlightSyncer(
                readwise == null ? null : new ReadwiseSyncService("token", readwise),
                roam == null ? null : new RoamSyncService("token", "my graph", roam));
        syncer.syncPending();
        syncer.deleteRequested();
        return syncer;
    }

    private PodcastHighlight create(int readwise, int roam) {
        PodcastHighlight highlight = new PodcastHighlight(1, "podcast", "episode",
                "https://example.com/a.mp3", null, "text", "", 100, 5);
        highlight.setStartPositionSec(40);
        highlight.setSyncedReadwise(readwise);
        highlight.setSyncedRoam(roam);
        return highlight;
    }

    private long store(int readwise, int roam) throws Exception {
        PodcastHighlight highlight = create(readwise, roam);
        DBWriter.savePodcastHighlight(highlight).get();
        return highlight.getId();
    }

    private long storeSynced(long readwiseId) throws Exception {
        PodcastHighlight highlight = create(SYNCED, NONE);
        highlight.setReadwiseId(readwiseId);
        DBWriter.savePodcastHighlight(highlight).get();
        return highlight.getId();
    }

    private void assertStatus(long id, int readwise, int roam) {
        PodcastHighlight highlight = DBReader.getPodcastHighlight(id);
        assertEquals(readwise, highlight.getSyncedReadwise());
        assertEquals(roam, highlight.getSyncedRoam());
    }
}
