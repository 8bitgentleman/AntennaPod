package de.danoeh.antennapod.feature.highlight;

import android.util.Log;

import androidx.annotation.VisibleForTesting;

import de.danoeh.antennapod.model.feed.PodcastHighlight;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class ReadwiseSyncService {
    private static final String TAG = "ReadwiseSyncService";
    private static final String BASE_URL = "https://readwise.io/api/v2/";
    private static final String HIGHLIGHTS_URL = BASE_URL + "highlights/";
    private static final MediaType JSON_MEDIA_TYPE = MediaType.parse("application/json; charset=utf-8");

    private final OkHttpClient client;
    private final String apiToken;

    public ReadwiseSyncService(String apiToken) {
        this(apiToken, new OkHttpClient());
    }

    @VisibleForTesting
    ReadwiseSyncService(String apiToken, OkHttpClient client) {
        this.apiToken = apiToken;
        this.client = client;
    }

    public SyncResult validateToken() {
        try (Response response = client.newCall(authorizedRequest(BASE_URL + "auth/").build()).execute()) {
            return toResult(response);
        } catch (IOException e) {
            Log.e(TAG, "Token validation error", e);
            return SyncResult.RETRY;
        } catch (IllegalArgumentException e) {
            return SyncResult.ACCESS_DENIED;
        }
    }

    SyncResult syncHighlight(PodcastHighlight highlight) {
        try {
            if (highlight.getReadwiseId() != 0) {
                SyncResult result = update(highlight);
                if (result != null) {
                    return result;
                }
                highlight.setReadwiseId(0);
            }
            return create(highlight);
        } catch (IOException e) {
            Log.e(TAG, "Sync highlight error", e);
            return SyncResult.RETRY;
        } catch (JSONException e) {
            Log.e(TAG, "Sync highlight error", e);
            return SyncResult.REJECTED;
        } catch (IllegalArgumentException e) {
            return SyncResult.ACCESS_DENIED;
        }
    }

    SyncResult deleteHighlight(PodcastHighlight highlight) {
        try (Response response = client.newCall(authorizedRequest(HIGHLIGHTS_URL + highlight.getReadwiseId() + "/")
                .delete().build()).execute()) {
            return response.code() == 404 ? SyncResult.SUCCESS : toResult(response);
        } catch (IOException e) {
            Log.e(TAG, "Delete highlight error", e);
            return SyncResult.RETRY;
        } catch (IllegalArgumentException e) {
            return SyncResult.ACCESS_DENIED;
        }
    }

    private SyncResult update(PodcastHighlight highlight) throws IOException, JSONException {
        JSONObject body = new JSONObject();
        body.put("text", highlight.getText());
        body.put("note", highlight.getNote() == null ? "" : highlight.getNote());
        body.put("location", highlight.getDisplayPositionSec());
        Request request = authorizedRequest(HIGHLIGHTS_URL + highlight.getReadwiseId() + "/")
                .patch(RequestBody.create(body.toString(), JSON_MEDIA_TYPE))
                .build();
        try (Response response = client.newCall(request).execute()) {
            return response.code() == 404 ? null : toResult(response);
        }
    }

    private SyncResult create(PodcastHighlight highlight) throws IOException, JSONException {
        JSONObject body = new JSONObject();
        body.put("highlights", new JSONArray().put(buildHighlightJson(highlight)));
        Request request = authorizedRequest(HIGHLIGHTS_URL)
                .post(RequestBody.create(body.toString(), JSON_MEDIA_TYPE))
                .build();
        try (Response response = client.newCall(request).execute()) {
            SyncResult result = toResult(response);
            if (result == SyncResult.SUCCESS) {
                highlight.setReadwiseId(parseHighlightId(response.body().string()));
            }
            return result;
        }
    }

    private Request.Builder authorizedRequest(String url) {
        return new Request.Builder().url(url).header("Authorization", "Token " + apiToken);
    }

    private static SyncResult toResult(Response response) {
        if (response.isSuccessful()) {
            return SyncResult.SUCCESS;
        }
        Log.e(TAG, "Readwise request failed: HTTP " + response.code());
        if (response.code() == 401 || response.code() == 403) {
            return SyncResult.ACCESS_DENIED;
        }
        return response.code() == 429 || response.code() >= 500 ? SyncResult.RETRY : SyncResult.REJECTED;
    }

    private static long parseHighlightId(String response) {
        try {
            return new JSONArray(response).getJSONObject(0).getJSONArray("modified_highlights").getLong(0);
        } catch (JSONException e) {
            Log.d(TAG, "Response contains no highlight id");
            return 0;
        }
    }

    private JSONObject buildHighlightJson(PodcastHighlight highlight) throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("text", highlight.getText());
        if (highlight.getEpisodeTitle() != null && !highlight.getEpisodeTitle().isEmpty()) {
            obj.put("title", highlight.getEpisodeTitle());
        }
        if (highlight.getPodcastName() != null && !highlight.getPodcastName().isEmpty()) {
            obj.put("author", highlight.getPodcastName());
        }
        if (highlight.getCoverImageUrl() != null && !highlight.getCoverImageUrl().isEmpty()) {
            obj.put("image_url", highlight.getCoverImageUrl());
        }
        if (highlight.getEpisodeUrl() != null && !highlight.getEpisodeUrl().isEmpty()) {
            obj.put("source_url", highlight.getEpisodeUrl());
            obj.put("highlight_url", highlight.getEpisodeUrl() + "#t=" + highlight.getDisplayPositionSec()
                    + "&highlight=" + highlight.getCapturedAt());
        }
        obj.put("source_type", "AntennaPod");
        obj.put("category", "podcasts");
        if (highlight.getNote() != null && !highlight.getNote().isEmpty()) {
            obj.put("note", highlight.getNote());
        }
        obj.put("location_type", "time_offset");
        obj.put("location", highlight.getDisplayPositionSec());
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        obj.put("highlighted_at", sdf.format(new Date(highlight.getCapturedAt())));
        return obj;
    }
}
