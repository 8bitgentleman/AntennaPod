package de.danoeh.antennapod.feature.highlight;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import de.danoeh.antennapod.model.feed.PodcastHighlight;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

import okhttp3.Call;
import okhttp3.EventListener;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class RoamSyncService implements RoamService {
    private static final String TAG = "RoamSyncService";
    private static final HttpUrl BASE_URL = HttpUrl.get("https://append-api.roamresearch.com/api/graph/");
    static final String QUOTES_BLOCK = "quotes::";
    private static final MediaType JSON_MEDIA_TYPE = MediaType.parse("application/json; charset=utf-8");

    private final OkHttpClient client;
    private final String apiToken;
    private final String graphName;
    private volatile boolean requestSent;

    public RoamSyncService(String apiToken, String graphName) {
        this(apiToken, graphName, new OkHttpClient());
    }

    @VisibleForTesting
    RoamSyncService(String apiToken, String graphName, OkHttpClient client) {
        this.apiToken = apiToken;
        this.graphName = graphName;
        this.client = client.newBuilder()
                .retryOnConnectionFailure(false)
                .eventListener(new EventListener() {
                    @Override
                    public void requestHeadersStart(@NonNull Call call) {
                        requestSent = true;
                    }
                })
                .build();
    }

    @Override
    public boolean canUpdate() {
        return false;
    }

    @Override
    public String createBlockReference() {
        return null;
    }

    @Override
    public boolean canSync(PodcastHighlight highlight) {
        return highlight.getRoamBlock() == null;
    }

    @Override
    public SyncResult syncHighlight(PodcastHighlight highlight) {
        try {
            String podcastName = nullToEmpty(highlight.getPodcastName());
            if (!RoamPreferences.isPageInitialized(graphName, podcastName)) {
                SyncResult result = post(buildPageInitBody(highlight));
                if (result == SyncResult.SUCCESS || result == SyncResult.UNKNOWN) {
                    RoamPreferences.markPageInitialized(graphName, podcastName);
                }
                if (result != SyncResult.SUCCESS) {
                    return result == SyncResult.UNKNOWN ? SyncResult.RETRY : result;
                }
            }
            return post(buildQuoteBody(highlight));
        } catch (JSONException e) {
            Log.e(TAG, "Roam sync error", e);
            return SyncResult.REJECTED;
        } catch (IllegalArgumentException e) {
            return SyncResult.ACCESS_DENIED;
        }
    }

    @Override
    public SyncResult deleteHighlight(PodcastHighlight highlight) {
        return SyncResult.ACCESS_DENIED;
    }

    private SyncResult post(JSONObject body) {
        Request request = new Request.Builder()
                .url(BASE_URL.newBuilder().addPathSegment(graphName).addPathSegment("append-blocks").build())
                .header("X-Authorization", "Bearer " + apiToken)
                .post(RequestBody.create(body.toString(), JSON_MEDIA_TYPE))
                .build();
        requestSent = false;
        try (Response response = client.newCall(request).execute()) {
            return toResult(response);
        } catch (IOException e) {
            Log.e(TAG, "Roam sync error", e);
            return requestSent ? SyncResult.UNKNOWN : SyncResult.RETRY;
        }
    }

    private static SyncResult toResult(Response response) {
        if (response.isSuccessful()) {
            return SyncResult.SUCCESS;
        }
        Log.e(TAG, "Roam request failed: HTTP " + response.code());
        if (response.code() == 401 || response.code() == 403) {
            return SyncResult.ACCESS_DENIED;
        } else if (response.code() == 429 || response.code() == 503) {
            return SyncResult.RETRY;
        }
        return response.code() >= 500 ? SyncResult.UNKNOWN : SyncResult.REJECTED;
    }

    static String getPageTitle(PodcastHighlight highlight) {
        return "Podcast/" + nullToEmpty(highlight.getPodcastName());
    }

    static JSONArray buildPageIntroduction(PodcastHighlight highlight) throws JSONException {
        JSONArray blocks = new JSONArray();
        blocks.put(block("Full Title:: " + nullToEmpty(highlight.getPodcastName())));
        if (highlight.getCoverImageUrl() != null && !highlight.getCoverImageUrl().isEmpty()) {
            blocks.put(block("Cover::").put("children",
                    new JSONArray().put(block("![](" + highlight.getCoverImageUrl() + ")"))));
        }
        blocks.put(block("Tags:: #podcast"));
        blocks.put(block("Rating:: #not_populated"));
        blocks.put(block("---"));
        return blocks;
    }

    static List<String> getDetails(PodcastHighlight highlight) {
        return Arrays.asList(
                "Episode:: " + nullToEmpty(highlight.getEpisodeTitle()),
                "Timestamp:: Time " + formatTimestamp(highlight.getDisplayPositionSec()),
                "Date Captured:: [[" + roamDate(highlight.getCapturedAt()) + "]]");
    }

    static String getNoteBlock(PodcastHighlight highlight) {
        return highlight.getNote() == null || highlight.getNote().isEmpty() ? null : "Note:: " + highlight.getNote();
    }

    private static JSONObject buildPageInitBody(PodcastHighlight highlight) throws JSONException {
        return new JSONObject()
                .put("location", pageLocation(highlight))
                .put("append-data", buildPageIntroduction(highlight).put(block(QUOTES_BLOCK)));
    }

    private static JSONObject buildQuoteBody(PodcastHighlight highlight) throws JSONException {
        JSONArray children = new JSONArray();
        for (String detail : getDetails(highlight)) {
            children.put(block(detail));
        }
        String note = getNoteBlock(highlight);
        if (note != null) {
            children.put(block(note));
        }
        return new JSONObject()
                .put("location", pageLocation(highlight).put("nest-under", block(QUOTES_BLOCK)))
                .put("append-data", new JSONArray().put(block(highlight.getText()).put("children", children)));
    }

    private static JSONObject pageLocation(PodcastHighlight highlight) throws JSONException {
        return new JSONObject().put("page", new JSONObject().put("title", getPageTitle(highlight)));
    }

    private static JSONObject block(String string) throws JSONException {
        return new JSONObject().put("string", string);
    }

    private static String nullToEmpty(String s) {
        return s != null ? s : "";
    }

    private static String formatTimestamp(int totalSec) {
        int h = totalSec / 3600;
        int m = (totalSec % 3600) / 60;
        int s = totalSec % 60;
        return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
    }

    private static String roamDate(long epochMs) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(epochMs);
        String month = cal.getDisplayName(Calendar.MONTH, Calendar.LONG, Locale.US);
        int day = cal.get(Calendar.DAY_OF_MONTH);
        int year = cal.get(Calendar.YEAR);
        return month + " " + day + ordinal(day) + ", " + year;
    }

    private static String ordinal(int n) {
        if (n >= 11 && n <= 13) {
            return "th";
        }
        switch (n % 10) {
            case 1: return "st";
            case 2: return "nd";
            case 3: return "rd";
            default: return "th";
        }
    }
}
