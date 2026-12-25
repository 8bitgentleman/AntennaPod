package de.danoeh.antennapod.feature.highlight;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.storage.database.PodDBAdapter;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.util.Collections;

import okhttp3.HttpUrl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class RoamGraphServiceTest {
    private static final String EMPTY = "{\"result\": []}";
    private static final String EXISTING = "{\"result\": [[\"abcdefghi\", \"text\"]]}";

    private final FakeServer server = new FakeServer();

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        PodDBAdapter.init(context);
        PodDBAdapter.deleteDatabase();
        RoamPreferences.init(context);
        RoamPreferences.connect("matt", "token", true);
    }

    @After
    public void tearDown() {
        PodDBAdapter.tearDownTests();
    }

    @Test
    public void testAccessCheck() throws Exception {
        server.respond(200, EMPTY);
        createApi().checkAccess();
        assertEquals("POST https://api.roamresearch.com/api/graph/matt/q", server.requests.get(0));
        assertAccessResult(SyncResult.ACCESS_DENIED, 401, "");
        assertAccessResult(SyncResult.ACCESS_DENIED, 400, "{\"message\": \"Token could not be verified\"}");
        assertAccessResult(SyncResult.REJECTED, 400, "{\"message\": \"Encrypted graphs are not supported\"}");
        assertAccessResult(SyncResult.RETRY, 429, "");
        RoamException e = assertThrows(RoamException.class,
                () -> new RoamApi("to\nken", "matt", server.client()).checkAccess());
        assertEquals(SyncResult.ACCESS_DENIED, e.getResult());
    }

    @Test
    public void testRefusedTokenKeepsHighlightsPending() throws Exception {
        long id = store("text", "");
        server.respond(401, "");
        HighlightSyncer syncer = sync();
        assertFalse(syncer.isRetryNeeded());
        assertEquals(Collections.singleton(R.string.roam_token_invalid_dialog), syncer.getFailureMessages());
        assertEquals(PodcastHighlight.SYNC_PENDING, DBReader.getPodcastHighlight(id).getSyncedRoam());
    }

    @Test
    public void testDisconnectForgetsToken() {
        assertTrue(RoamPreferences.isConfigured());
        assertTrue(RoamPreferences.canUpdate("matt/abcdefghi"));
        assertFalse(RoamPreferences.canUpdate("other/abcdefghi"));
        assertFalse(RoamPreferences.canUpdate(null));
        RoamPreferences.disconnect();
        assertFalse(RoamPreferences.isConfigured());
        assertFalse(RoamPreferences.canUpdate("matt/abcdefghi"));
        assertNull(RoamPreferences.getApiToken());
    }

    @Test
    public void testSessionOfRemovedSignInIsDeleted() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File session = new File(context.getNoBackupFilesDir(), "roam_session");
        assertTrue(session.createNewFile());
        RoamPreferences.init(context);
        assertFalse(session.exists());
        assertTrue(RoamPreferences.isConfigured());
    }

    @Test
    public void testHighlightCreatesPageAndBlocks() throws Exception {
        long id = store("text", "my note");
        server.respond(200, EMPTY).respond(200, EMPTY).respond(200, "");
        sync();
        assertEquals("POST https://api.roamresearch.com/api/graph/matt/write", server.requests.get(2));
        JSONArray actions = getActions(2);
        assertEquals("Podcast/podcast", actions.getJSONObject(0).getJSONObject("location").getString("page-title"));
        assertEquals("quotes::", getString(actions, 4));
        assertEquals("text", getString(actions, 5));
        assertEquals("Note:: my note", getString(actions, 9));
        String quotesUid = getUid(actions, 4);
        assertEquals(quotesUid, actions.getJSONObject(5).getJSONObject("location").getString("parent-uid"));
        assertEquals("matt/" + getUid(actions, 5), DBReader.getPodcastHighlight(id).getRoamBlock());
        for (int i = 6; i <= 9; i++) {
            assertEquals(9, getUid(actions, i).length());
            assertEquals(getUid(actions, 5),
                    actions.getJSONObject(i).getJSONObject("location").getString("parent-uid"));
        }
        assertEquals(PodcastHighlight.SYNC_SYNCED, DBReader.getPodcastHighlight(id).getSyncedRoam());
    }

    @Test
    public void testExistingPageIsReused() throws Exception {
        store("text", "");
        server.respond(200, EMPTY).respond(200, "{\"result\": [[\"abc\", \"other\"], [\"quotes123\", \"quotes::\"]]}")
                .respond(200, "");
        sync();
        JSONArray actions = getActions(2);
        assertEquals(4, actions.length());
        assertEquals("quotes123", actions.getJSONObject(0).getJSONObject("location").getString("parent-uid"));
    }

    @Test
    public void testLostConnectionDoesNotDuplicate() throws Exception {
        long id = store("text", "");
        server.respond(200, EMPTY).respond(200, EMPTY);
        assertTrue(sync().isRetryNeeded());
        assertEquals(PodcastHighlight.SYNC_PENDING, DBReader.getPodcastHighlight(id).getSyncedRoam());
        JSONArray sent = getActions(2);
        String existing = existing(sent, 5, 6, 7, 8);
        server.respond(200, existing);
        assertFalse(sync().isRetryNeeded());
        assertEquals(4, server.requests.size());
        assertEquals(PodcastHighlight.SYNC_SYNCED, DBReader.getPodcastHighlight(id).getSyncedRoam());
    }

    @Test
    public void testEditUpdatesBlocks() throws Exception {
        long id = store("text", "my note");
        server.respond(200, EMPTY).respond(200, EMPTY).respond(200, "");
        sync();
        JSONArray sent = getActions(2);
        DBWriter.updatePodcastHighlightTextAndNote(id, "edited", "").get();
        server.respond(200, existing(sent, 5, 6, 7, 8, 9)).respond(200, "");
        sync();
        assertEquals("POST https://api.roamresearch.com/api/graph/matt/write", server.requests.get(4));
        JSONArray actions = getActions(4);
        assertEquals(2, actions.length());
        assertEquals("update-block", actions.getJSONObject(0).getString("action"));
        assertEquals("edited", getString(actions, 0));
        assertEquals(getUid(sent, 5), getUid(actions, 0));
        assertEquals("delete-block", actions.getJSONObject(1).getString("action"));
        assertEquals(getUid(sent, 9), getUid(actions, 1));
        assertEquals(PodcastHighlight.SYNC_SYNCED, DBReader.getPodcastHighlight(id).getSyncedRoam());
    }

    @Test
    public void testNewStartOnlyUpdatesTimestampBlock() throws Exception {
        long id = store("text", "");
        server.respond(200, EMPTY).respond(200, EMPTY).respond(200, "");
        sync();
        JSONArray sent = getActions(2);
        DBWriter.updatePodcastHighlightPassage(id, 3725, 3750, "text").get();
        String existing = existing(sent, 5, 6, 7, 8).replace("Episode:: episode", "Episode:: my own title");
        server.respond(200, existing).respond(200, "");
        sync();
        JSONArray actions = getActions(4);
        assertEquals(1, actions.length());
        assertEquals("update-block", actions.getJSONObject(0).getString("action"));
        assertEquals("Timestamp:: Time 1:02:05", getString(actions, 0));
        assertEquals(getUid(sent, 7), getUid(actions, 0));
        assertEquals(PodcastHighlight.SYNC_SYNCED, DBReader.getPodcastHighlight(id).getSyncedRoam());
    }

    @Test
    public void testRequestedDeletionReachesRoam() throws Exception {
        long id = storeSynced("matt/abcdefghi");
        DBWriter.requestPodcastHighlightDeletion(id, false, true).get();
        server.respond(200, EXISTING).respond(200, "");
        HighlightSyncer syncer = sync();
        assertFalse(syncer.isRetryNeeded());
        assertTrue(syncer.getFailureMessages().isEmpty());
        assertEquals("abcdefghi",
                new JSONObject(server.bodies.get(0)).getJSONArray("args").getJSONArray(0).getString(0));
        assertEquals("POST https://api.roamresearch.com/api/graph/matt/write", server.requests.get(1));
        JSONArray actions = getActions(1);
        assertEquals(1, actions.length());
        assertEquals("delete-block", actions.getJSONObject(0).getString("action"));
        assertEquals("abcdefghi", getUid(actions, 0));
        assertNull(DBReader.getPodcastHighlight(id));
    }

    @Test
    public void testLostDeletionAnswerIsRetried() throws Exception {
        long id = storeSynced("matt/abcdefghi");
        DBWriter.requestPodcastHighlightDeletion(id, false, true).get();
        server.respond(200, EXISTING);
        assertTrue(sync().isRetryNeeded());
        assertEquals(1, DBReader.getPodcastHighlightsToDelete().size());
        server.respond(200, EMPTY);
        assertFalse(sync().isRetryNeeded());
        assertEquals(3, server.requests.size());
        assertNull(DBReader.getPodcastHighlight(id));
    }

    @Test
    public void testRefusedTokenKeepsDeletionWaiting() throws Exception {
        long id = storeSynced("matt/abcdefghi");
        DBWriter.requestPodcastHighlightDeletion(id, false, true).get();
        server.respond(401, "");
        HighlightSyncer syncer = sync();
        assertFalse(syncer.isRetryNeeded());
        assertEquals(Collections.singleton(R.string.roam_token_invalid_dialog), syncer.getFailureMessages());
        assertEquals(1, DBReader.getPodcastHighlightsToDelete().size());
    }

    @Test
    public void testRejectedDeletionIsReported() throws Exception {
        long id = storeSynced("matt/abcdefghi");
        DBWriter.requestPodcastHighlightDeletion(id, false, true).get();
        server.respond(200, EXISTING).respond(400, "");
        assertEquals(Collections.singleton(R.string.highlight_delete_roam_failed_toast),
                sync().getFailureMessages());
        assertNull(DBReader.getPodcastHighlight(id));
    }

    @Test
    public void testDeletionWaitsForItsOwnGraphAndEditToken() throws Exception {
        long id = storeSynced("other/abcdefghi");
        DBWriter.requestPodcastHighlightDeletion(id, false, true).get();
        assertTrue(sync().getFailureMessages().isEmpty());
        new HighlightSyncer(null, null).deleteRequested();
        new HighlightSyncer(null, new RoamSyncService("token", "other", server.client())).deleteRequested();
        assertTrue(server.requests.isEmpty());
        assertEquals(PodcastHighlight.SYNC_SYNCED, DBReader.getPodcastHighlight(id).getSyncedRoam());
        assertEquals(1, DBReader.getPodcastHighlightsToDelete().size());
    }

    @Test
    public void testDeletionContinuesWithRemainingService() throws Exception {
        long id = storeSynced("matt/abcdefghi");
        DBWriter.requestPodcastHighlightDeletion(id, true, true).get();
        server.respond(204, "");
        assertTrue(syncBoth().isRetryNeeded());
        assertEquals("DELETE https://readwise.io/api/v2/highlights/1337/", server.requests.get(0));
        assertEquals(PodcastHighlight.SYNC_NOT_REQUESTED, DBReader.getPodcastHighlight(id).getSyncedReadwise());
        server.respond(200, EXISTING).respond(200, "");
        assertFalse(syncBoth().isRetryNeeded());
        assertEquals(4, server.requests.size());
        assertNull(DBReader.getPodcastHighlight(id));
    }

    @Test
    public void testOtherServiceIsNeverAskedToDelete() throws Exception {
        long id = storeSynced("matt/abcdefghi");
        DBWriter.requestPodcastHighlightDeletion(id, true, false).get();
        server.respond(204, "");
        syncBoth();
        assertEquals(Collections.singletonList("DELETE https://readwise.io/api/v2/highlights/1337/"),
                server.requests);
        assertNull(DBReader.getPodcastHighlight(id));

        DBWriter.requestPodcastHighlightDeletion(storeSynced("matt/abcdefghi"), false, true).get();
        server.respond(200, EXISTING).respond(200, "");
        syncBoth();
        assertEquals(3, server.requests.size());
        assertTrue(server.requests.get(2).startsWith("POST https://api.roamresearch.com/"));

        DBWriter.deletePodcastHighlight(storeSynced("matt/abcdefghi")).get();
        syncBoth();
        assertEquals(3, server.requests.size());
    }

    @Test
    public void testAppendOnlyTokenDoesNotDuplicateHighlights() throws Exception {
        long id = store("text", "");
        DBWriter.setPodcastHighlightRoamBlock(id, "matt/abcdefghi").get();
        new HighlightSyncer(null, new RoamSyncService("token", "matt", server.client())).syncPending();
        assertTrue(server.requests.isEmpty());
        assertEquals(PodcastHighlight.SYNC_PENDING, DBReader.getPodcastHighlight(id).getSyncedRoam());
    }

    @Test
    public void testHighlightWaitsForItsOwnGraph() throws Exception {
        long id = store("text", "");
        DBWriter.setPodcastHighlightRoamBlock(id, "other/abcdefghi").get();
        long newId = store("new", "");
        server.respond(200, EMPTY).respond(200, EMPTY).respond(200, "");
        assertTrue(sync().getFailureMessages().isEmpty());
        assertEquals(3, server.requests.size());
        assertEquals(PodcastHighlight.SYNC_PENDING, DBReader.getPodcastHighlight(id).getSyncedRoam());
        assertEquals(PodcastHighlight.SYNC_SYNCED, DBReader.getPodcastHighlight(newId).getSyncedRoam());
    }

    @Test
    public void testTokenIsOnlySentToRoam() {
        assertTrue(RoamApi.isAllowedRedirect(HttpUrl.get("https://peer-1.api.roamresearch.com:3001/api")));
        assertFalse(RoamApi.isAllowedRedirect(HttpUrl.get("http://api.roamresearch.com/api")));
        assertFalse(RoamApi.isAllowedRedirect(HttpUrl.get("https://evilroamresearch.com/api")));
    }

    private RoamApi createApi() {
        return new RoamApi(RoamPreferences.getApiToken(), RoamPreferences.getGraphName(), server.client());
    }

    private void assertAccessResult(SyncResult expected, int code, String body) {
        server.respond(code, body);
        assertEquals(expected, assertThrows(RoamException.class, () -> createApi().checkAccess()).getResult());
    }

    private HighlightSyncer sync() throws Exception {
        return sync(new HighlightSyncer(null, new RoamGraphService(createApi())));
    }

    private HighlightSyncer syncBoth() throws Exception {
        return sync(new HighlightSyncer(
                new ReadwiseSyncService("token", server.client()), new RoamGraphService(createApi())));
    }

    private static HighlightSyncer sync(HighlightSyncer syncer) throws Exception {
        syncer.syncPending();
        syncer.deleteRequested();
        return syncer;
    }

    private static long storeSynced(String roamBlock) throws Exception {
        PodcastHighlight highlight = new PodcastHighlight(1, "podcast", "episode",
                "https://example.com/a.mp3", null, "text", "", 100, 5);
        highlight.setReadwiseId(1337);
        highlight.setRoamBlock(roamBlock);
        highlight.setSyncedReadwise(PodcastHighlight.SYNC_SYNCED);
        highlight.setSyncedRoam(PodcastHighlight.SYNC_SYNCED);
        DBWriter.savePodcastHighlight(highlight).get();
        return highlight.getId();
    }

    private static long store(String text, String note) throws Exception {
        PodcastHighlight highlight = new PodcastHighlight(1, "podcast", "episode",
                "https://example.com/a.mp3", null, text, note, 100, 5);
        highlight.setSyncedRoam(PodcastHighlight.SYNC_PENDING);
        DBWriter.savePodcastHighlight(highlight).get();
        return highlight.getId();
    }

    private JSONArray getActions(int request) throws JSONException {
        JSONObject body = new JSONObject(server.bodies.get(request));
        assertEquals("batch-actions", body.getString("action"));
        return body.getJSONArray("actions");
    }

    private static String existing(JSONArray actions, int... indices) throws JSONException {
        JSONArray rows = new JSONArray();
        for (int index : indices) {
            rows.put(new JSONArray().put(getUid(actions, index)).put(getString(actions, index)));
        }
        return new JSONObject().put("result", rows).toString();
    }

    private static String getUid(JSONArray actions, int index) throws JSONException {
        return actions.getJSONObject(index).getJSONObject("block").getString("uid");
    }

    private static String getString(JSONArray actions, int index) throws JSONException {
        return actions.getJSONObject(index).getJSONObject("block").getString("string");
    }
}
