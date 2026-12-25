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

import java.util.Arrays;
import java.util.Collections;

import okhttp3.HttpUrl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class RoamAccountTest {
    private static final String SESSION = "{\"idToken\": \"id1\", \"refreshToken\": \"refresh1\","
            + " \"localId\": \"user\", \"expiresIn\": \"3600\"}";
    private static final String REFRESHED = "{\"id_token\": \"id2\", \"refresh_token\": \"refresh1\","
            + " \"user_id\": \"user\", \"expires_in\": \"3600\"}";
    private static final String EMPTY = "{\"result\": []}";

    private final FakeServer server = new FakeServer();
    private FakeTokenStore tokenStore;
    private RoamAccount account;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        PodDBAdapter.init(context);
        PodDBAdapter.deleteDatabase();
        RoamPreferences.init(context);
        RoamPreferences.setAccount(null);
        tokenStore = new FakeTokenStore(context);
        account = new RoamAccount(tokenStore, server.client());
    }

    @After
    public void tearDown() {
        PodDBAdapter.tearDownTests();
    }

    @Test
    public void testSignInListsGraphs() throws Exception {
        server.respond(200, SESSION).respond(200, "{\"work\": true, \"Matt\": true}");
        account.signIn("me@example.com", "secret");
        assertEquals("refresh1", tokenStore.token);
        assertEquals("me@example.com", RoamPreferences.getAccount());
        assertEquals(Arrays.asList("Matt", "work"), account.listGraphs());
        assertEquals("GET https://firescript-577a2.firebaseio.com/v10/users/user/permissions.json"
                + "?shallow=true&auth=id1", server.requests.get(1));
        account.signOut();
        assertNull(tokenStore.token);
        assertNull(RoamPreferences.getAccount());
    }

    @Test
    public void testWrongPassword() {
        server.respond(400, "{\"error\": {\"message\": \"INVALID_LOGIN_CREDENTIALS\"}}");
        RoamException e = assertThrows(RoamException.class, () -> account.signIn("me@example.com", "secret"));
        assertEquals(R.string.roam_wrong_password_message, e.getUserMessage());
        assertNull(tokenStore.token);
        assertNull(RoamPreferences.getAccount());
    }

    @Test
    public void testAccountWithoutGraphs() throws Exception {
        signIn();
        server.respond(200, "null");
        assertEquals(Collections.emptyList(), account.listGraphs());
    }

    @Test
    public void testExpiredTokenIsRefreshedOnce() throws Exception {
        signIn();
        server.respond(401, "").respond(200, REFRESHED).respond(200, EMPTY);
        assertTrue(account.isGraphUsable("matt"));
        assertEquals("POST https://securetoken.googleapis.com", server.requests.get(2).substring(0, 39));
        server.respond(403, "").respond(200, REFRESHED).respond(403, "");
        RoamException e = assertThrows(RoamException.class, () -> account.isGraphUsable("matt"));
        assertEquals(SyncResult.ACCESS_DENIED, e.getResult());
    }

    @Test
    public void testEncryptedGraphIsNotUsable() throws Exception {
        signIn();
        server.respond(400, "{\"message\": \"encrypted\"}");
        assertFalse(account.isGraphUsable("matt"));
    }

    @Test
    public void testRevokedSessionKeepsHighlightsPending() throws Exception {
        RoamPreferences.setAccount("me@example.com");
        RoamPreferences.setGraphName("matt");
        tokenStore.token = "refresh1";
        long id = store("text", "");
        server.respond(400, "{\"error\": {\"message\": \"TOKEN_EXPIRED\"}}");
        HighlightSyncer syncer = sync();
        assertFalse(syncer.isRetryNeeded());
        assertEquals(Collections.singleton(R.string.roam_signed_out_message), syncer.getFailureMessages());
        assertEquals(PodcastHighlight.SYNC_PENDING, DBReader.getPodcastHighlight(id).getSyncedRoam());
        assertNull(tokenStore.token);
        assertTrue(RoamPreferences.isSessionExpired());
        assertTrue(RoamPreferences.isConfigured());
    }

    @Test
    public void testHighlightCreatesPageAndBlocks() throws Exception {
        signIn();
        long id = store("text", "my note");
        server.respond(200, EMPTY).respond(200, EMPTY).respond(200, "");
        sync();
        assertEquals("POST https://api.roamresearch.com/api/graph/matt/write", server.requests.get(3));
        JSONArray actions = getActions(3);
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
        signIn();
        store("text", "");
        server.respond(200, EMPTY).respond(200, "{\"result\": [[\"abc\", \"other\"], [\"quotes123\", \"quotes::\"]]}")
                .respond(200, "");
        sync();
        JSONArray actions = getActions(3);
        assertEquals(4, actions.length());
        assertEquals("quotes123", actions.getJSONObject(0).getJSONObject("location").getString("parent-uid"));
    }

    @Test
    public void testLostConnectionDoesNotDuplicate() throws Exception {
        signIn();
        long id = store("text", "");
        server.respond(200, EMPTY).respond(200, EMPTY);
        assertTrue(sync().isRetryNeeded());
        assertEquals(PodcastHighlight.SYNC_PENDING, DBReader.getPodcastHighlight(id).getSyncedRoam());
        JSONArray sent = getActions(3);
        String existing = existing(sent, 5, 6, 7, 8);
        server.respond(200, existing);
        assertFalse(sync().isRetryNeeded());
        assertEquals(5, server.requests.size());
        assertEquals(PodcastHighlight.SYNC_SYNCED, DBReader.getPodcastHighlight(id).getSyncedRoam());
    }

    @Test
    public void testEditUpdatesBlocks() throws Exception {
        signIn();
        long id = store("text", "my note");
        server.respond(200, EMPTY).respond(200, EMPTY).respond(200, "");
        sync();
        JSONArray sent = getActions(3);
        DBWriter.updatePodcastHighlightTextAndNote(id, "edited", "").get();
        RoamPreferences.setGraphName("other");
        server.respond(200, existing(sent, 5, 6, 7, 8, 9)).respond(200, "");
        sync();
        assertEquals("POST https://api.roamresearch.com/api/graph/matt/write", server.requests.get(5));
        JSONArray actions = getActions(5);
        assertEquals(2, actions.length());
        assertEquals("update-block", actions.getJSONObject(0).getString("action"));
        assertEquals("edited", getString(actions, 0));
        assertEquals(getUid(sent, 5), getUid(actions, 0));
        assertEquals("delete-block", actions.getJSONObject(1).getString("action"));
        assertEquals(getUid(sent, 9), getUid(actions, 1));
        assertEquals(PodcastHighlight.SYNC_SYNCED, DBReader.getPodcastHighlight(id).getSyncedRoam());
    }

    @Test
    public void testTokenServiceDoesNotDuplicateAccountHighlights() throws Exception {
        long id = store("text", "");
        DBWriter.setPodcastHighlightRoamBlock(id, "matt/abcdefghi").get();
        new HighlightSyncer(null, new RoamSyncService("token", "matt", server.client())).syncPending();
        assertTrue(server.requests.isEmpty());
        assertEquals(PodcastHighlight.SYNC_PENDING, DBReader.getPodcastHighlight(id).getSyncedRoam());
    }

    @Test
    public void testTokenIsOnlySentToRoam() {
        HttpUrl api = HttpUrl.get("https://api.roamresearch.com/api");
        assertTrue(RoamAccount.isAllowedRedirect(api, HttpUrl.get("https://peer-1.api.roamresearch.com:3001/api")));
        assertFalse(RoamAccount.isAllowedRedirect(api, HttpUrl.get("http://api.roamresearch.com/api")));
        assertFalse(RoamAccount.isAllowedRedirect(api, HttpUrl.get("https://evilroamresearch.com/api")));
        assertFalse(RoamAccount.isAllowedRedirect(HttpUrl.get("https://identitytoolkit.googleapis.com/"), api));
    }

    private void signIn() throws Exception {
        server.respond(200, SESSION);
        account.signIn("me@example.com", "secret");
        RoamPreferences.setGraphName("matt");
    }

    private HighlightSyncer sync() throws Exception {
        HighlightSyncer syncer = new HighlightSyncer(null,
                new RoamGraphService(account, RoamPreferences.getGraphName()));
        syncer.syncPending();
        return syncer;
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

    private static class FakeTokenStore extends RoamTokenStore {
        String token;

        FakeTokenStore(Context context) {
            super(context);
        }

        @Override
        String read() {
            return token;
        }

        @Override
        void save(String token) {
            this.token = token;
        }

        @Override
        void clear() {
            token = null;
        }
    }
}
