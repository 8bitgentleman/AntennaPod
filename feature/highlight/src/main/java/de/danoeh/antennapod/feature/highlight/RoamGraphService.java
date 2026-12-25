package de.danoeh.antennapod.feature.highlight;

import android.util.Log;

import de.danoeh.antennapod.model.feed.PodcastHighlight;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class RoamGraphService implements RoamService {
    private static final String TAG = "RoamGraphService";
    private static final String QUERY_BLOCKS =
            "[:find ?u ?s :in $ [?u ...] :where [?b :block/uid ?u] [?b :block/string ?s]]";
    private static final String QUERY_PAGE_BLOCKS = "[:find ?u ?s :in $ ?t :where [?p :node/title ?t]"
            + " [?p :block/children ?b] [?b :block/uid ?u] [?b :block/string ?s]]";
    private static final String UID_CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final int UID_LENGTH = 9;
    private static final int TIMESTAMP_INDEX = 1;
    private static final int NOTE_INDEX = 9;

    private final RoamApi api;

    RoamGraphService(RoamApi api) {
        this.api = api;
    }

    @Override
    public boolean canSync(PodcastHighlight highlight) {
        return highlight.getRoamBlock() == null || highlight.getRoamBlock().startsWith(api.getGraphName() + "/");
    }

    @Override
    public boolean canUpdate() {
        return true;
    }

    @Override
    public String createBlockReference() {
        return api.getGraphName() + "/" + createUid();
    }

    @Override
    public SyncResult syncHighlight(PodcastHighlight highlight) {
        return write(highlight, false);
    }

    @Override
    public SyncResult deleteHighlight(PodcastHighlight highlight) {
        return write(highlight, true);
    }

    private SyncResult write(PodcastHighlight highlight, boolean delete) {
        String uid = highlight.getRoamBlock().substring(highlight.getRoamBlock().lastIndexOf('/') + 1);
        try {
            JSONArray actions = delete ? buildDeleteActions(uid) : buildActions(highlight, uid);
            if (actions.length() > 0) {
                api.write(actions);
            }
            return SyncResult.SUCCESS;
        } catch (RoamException e) {
            Log.e(TAG, "Roam sync error", e);
            return e.getResult();
        } catch (JSONException e) {
            Log.e(TAG, "Roam sync error", e);
            return SyncResult.REJECTED;
        }
    }

    private JSONArray buildDeleteActions(String uid) throws RoamException, JSONException {
        JSONArray actions = new JSONArray();
        if (api.query(QUERY_BLOCKS, new JSONArray().put(uid)).length() > 0) {
            actions.put(blockAction("delete-block", uid, null));
        }
        return actions;
    }

    private JSONArray buildActions(PodcastHighlight highlight, String uid) throws RoamException, JSONException {
        List<String> details = RoamSyncService.getDetails(highlight);
        JSONArray uids = new JSONArray().put(uid);
        for (int i = 0; i < details.size(); i++) {
            uids.put(getChildUid(uid, i));
        }
        uids.put(getChildUid(uid, NOTE_INDEX));
        Map<String, String> existing = toMap(api.query(QUERY_BLOCKS, uids));

        JSONArray actions = new JSONArray();
        if (!existing.containsKey(uid)) {
            JSONObject location = parent(findOrCreateQuotesBlock(highlight, actions));
            actions.put(create(location, uid, highlight.getText()));
        } else if (!highlight.getText().equals(existing.get(uid))) {
            actions.put(blockAction("update-block", uid, highlight.getText()));
        }
        for (int i = 0; i < details.size(); i++) {
            if (!existing.containsKey(getChildUid(uid, i))) {
                actions.put(create(parent(uid), getChildUid(uid, i), details.get(i)));
            } else if (i == TIMESTAMP_INDEX && !details.get(i).equals(existing.get(getChildUid(uid, i)))) {
                actions.put(blockAction("update-block", getChildUid(uid, i), details.get(i)));
            }
        }
        String note = RoamSyncService.getNoteBlock(highlight);
        String noteUid = getChildUid(uid, NOTE_INDEX);
        if (note == null) {
            if (existing.containsKey(noteUid)) {
                actions.put(blockAction("delete-block", noteUid, null));
            }
        } else if (!existing.containsKey(noteUid)) {
            actions.put(create(parent(uid), noteUid, note));
        } else if (!note.equals(existing.get(noteUid))) {
            actions.put(blockAction("update-block", noteUid, note));
        }
        return actions;
    }

    private String findOrCreateQuotesBlock(PodcastHighlight highlight, JSONArray actions)
            throws RoamException, JSONException {
        String pageTitle = RoamSyncService.getPageTitle(highlight);
        Map<String, String> pageBlocks = toMap(api.query(QUERY_PAGE_BLOCKS, pageTitle));
        for (Map.Entry<String, String> block : pageBlocks.entrySet()) {
            if (RoamSyncService.QUOTES_BLOCK.equals(block.getValue().trim())) {
                return block.getKey();
            }
        }
        JSONObject page = new JSONObject().put("page-title", pageTitle).put("order", "last");
        if (pageBlocks.isEmpty()) {
            JSONArray introduction = RoamSyncService.buildPageIntroduction(highlight);
            for (int i = 0; i < introduction.length(); i++) {
                JSONObject block = introduction.getJSONObject(i);
                String uid = createUid();
                actions.put(create(page, uid, block.getString("string")));
                JSONArray children = block.optJSONArray("children");
                for (int j = 0; children != null && j < children.length(); j++) {
                    actions.put(create(parent(uid), createUid(), children.getJSONObject(j).getString("string")));
                }
            }
        }
        String quotesUid = createUid();
        actions.put(create(page, quotesUid, RoamSyncService.QUOTES_BLOCK));
        return quotesUid;
    }

    private static Map<String, String> toMap(JSONArray rows) throws JSONException {
        Map<String, String> blocks = new HashMap<>();
        for (int i = 0; i < rows.length(); i++) {
            blocks.put(rows.getJSONArray(i).getString(0), rows.getJSONArray(i).getString(1));
        }
        return blocks;
    }

    private static JSONObject parent(String uid) throws JSONException {
        return new JSONObject().put("parent-uid", uid).put("order", "last");
    }

    private static JSONObject create(JSONObject location, String uid, String string) throws JSONException {
        return blockAction("create-block", uid, string).put("location", location);
    }

    private static JSONObject blockAction(String action, String uid, String string) throws JSONException {
        return new JSONObject().put("action", action)
                .put("block", new JSONObject().put("uid", uid).putOpt("string", string));
    }

    private static String getChildUid(String uid, int index) {
        return uid.substring(0, UID_LENGTH - 2) + "_" + index;
    }

    private static String createUid() {
        SecureRandom random = new SecureRandom();
        StringBuilder uid = new StringBuilder();
        for (int i = 0; i < UID_LENGTH; i++) {
            uid.append(UID_CHARACTERS.charAt(random.nextInt(UID_CHARACTERS.length())));
        }
        return uid.toString();
    }
}
