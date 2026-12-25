package de.danoeh.antennapod.feature.highlight;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import de.danoeh.antennapod.model.feed.PodcastHighlight;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Calendar;
import java.util.Locale;

import okhttp3.Call;
import okhttp3.EventListener;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class RoamSyncService {
    private static final String TAG = "RoamSyncService";
    private static final HttpUrl BASE_URL = HttpUrl.get("https://append-api.roamresearch.com/api/graph/");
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

    SyncResult syncHighlight(PodcastHighlight highlight) {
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

    private JSONObject buildPageInitBody(PodcastHighlight highlight) throws JSONException {
        String podcastName = nullToEmpty(highlight.getPodcastName());
        String pageTitle = "Podcast/" + podcastName;

        JSONObject page = new JSONObject();
        page.put("title", pageTitle);

        JSONObject location = new JSONObject();
        location.put("page", page);

        JSONArray appendData = new JSONArray();

        JSONObject fullTitleBlock = new JSONObject();
        fullTitleBlock.put("string", "Full Title:: " + podcastName);
        appendData.put(fullTitleBlock);

        if (highlight.getCoverImageUrl() != null && !highlight.getCoverImageUrl().isEmpty()) {
            JSONObject coverChild = new JSONObject();
            coverChild.put("string", "![](" + highlight.getCoverImageUrl() + ")");
            JSONArray coverChildren = new JSONArray();
            coverChildren.put(coverChild);
            JSONObject coverBlock = new JSONObject();
            coverBlock.put("string", "Cover::");
            coverBlock.put("children", coverChildren);
            appendData.put(coverBlock);
        }

        JSONObject tagsBlock = new JSONObject();
        tagsBlock.put("string", "Tags:: #podcast");
        appendData.put(tagsBlock);

        JSONObject ratingBlock = new JSONObject();
        ratingBlock.put("string", "Rating:: #not_populated");
        appendData.put(ratingBlock);

        JSONObject separatorBlock = new JSONObject();
        separatorBlock.put("string", "---");
        appendData.put(separatorBlock);

        JSONObject quotesBlock = new JSONObject();
        quotesBlock.put("string", "quotes::");
        appendData.put(quotesBlock);

        JSONObject body = new JSONObject();
        body.put("location", location);
        body.put("append-data", appendData);
        return body;
    }

    private JSONObject buildQuoteBody(PodcastHighlight highlight) throws JSONException {
        String pageTitle = "Podcast/" + nullToEmpty(highlight.getPodcastName());

        JSONObject page = new JSONObject();
        page.put("title", pageTitle);

        JSONObject nestUnder = new JSONObject();
        nestUnder.put("string", "quotes::");

        JSONObject location = new JSONObject();
        location.put("page", page);
        location.put("nest-under", nestUnder);

        JSONArray children = new JSONArray();

        JSONObject episodeBlock = new JSONObject();
        episodeBlock.put("string", "Episode:: " + nullToEmpty(highlight.getEpisodeTitle()));
        children.put(episodeBlock);

        JSONObject timestampBlock = new JSONObject();
        timestampBlock.put("string", "Timestamp:: Time " + formatTimestamp(highlight.getDisplayPositionSec()));
        children.put(timestampBlock);

        JSONObject dateBlock = new JSONObject();
        dateBlock.put("string", "Date Captured:: [[" + roamDate(highlight.getCapturedAt()) + "]]");
        children.put(dateBlock);

        if (highlight.getNote() != null && !highlight.getNote().isEmpty()) {
            JSONObject noteBlock = new JSONObject();
            noteBlock.put("string", "Note:: " + highlight.getNote());
            children.put(noteBlock);
        }

        JSONObject captureBlock = new JSONObject();
        captureBlock.put("string", highlight.getText());
        captureBlock.put("children", children);

        JSONArray appendData = new JSONArray();
        appendData.put(captureBlock);

        JSONObject body = new JSONObject();
        body.put("location", location);
        body.put("append-data", appendData);
        return body;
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
