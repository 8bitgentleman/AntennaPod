package de.danoeh.antennapod.feature.highlight;

import androidx.annotation.VisibleForTesting;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Locale;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

class RoamApi {
    private static final HttpUrl GRAPH_URL = HttpUrl.get("https://api.roamresearch.com/api/graph/");
    private static final MediaType JSON_MEDIA_TYPE = MediaType.parse("application/json; charset=utf-8");
    private static final String ROAM_DOMAIN = "roamresearch.com";
    private static final int MAX_REDIRECTS = 3;

    private final String apiToken;
    private final String graphName;
    private final OkHttpClient client;

    RoamApi(String apiToken, String graphName) {
        this(apiToken, graphName, new OkHttpClient());
    }

    @VisibleForTesting
    RoamApi(String apiToken, String graphName, OkHttpClient client) {
        this.apiToken = apiToken;
        this.graphName = graphName;
        this.client = client.newBuilder().followRedirects(false).build();
    }

    String getGraphName() {
        return graphName;
    }

    void checkAccess() throws RoamException, JSONException {
        query("[:find ?u :in $ ?t :where [?p :node/title ?t] [?p :block/uid ?u]]", "Podcast");
    }

    JSONArray query(String query, Object argument) throws RoamException, JSONException {
        JSONObject body = new JSONObject();
        body.put("query", query);
        body.put("args", new JSONArray().put(argument));
        JSONArray result = new JSONObject(post("q", body)).optJSONArray("result");
        return result == null ? new JSONArray() : result;
    }

    void write(JSONArray actions) throws RoamException, JSONException {
        JSONObject body = new JSONObject();
        body.put("action", "batch-actions");
        body.put("actions", actions);
        post("write", body);
    }

    private String post(String route, JSONObject body) throws RoamException {
        Request request;
        try {
            request = new Request.Builder()
                    .url(GRAPH_URL.newBuilder().addPathSegment(graphName).addPathSegment(route).build())
                    .header("X-Authorization", "Bearer " + apiToken)
                    .post(RequestBody.create(body.toString(), JSON_MEDIA_TYPE))
                    .build();
        } catch (IllegalArgumentException e) {
            throw new RoamException(SyncResult.ACCESS_DENIED, e);
        }
        for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
            try (Response response = client.newCall(request).execute()) {
                String answer = response.body() == null ? "" : response.body().string();
                if (response.isSuccessful()) {
                    return answer;
                } else if (!response.isRedirect()) {
                    throw new RoamException(toResult(response.code(), answer));
                }
                HttpUrl target = request.url().resolve(response.header("Location", ""));
                if (target == null || !isAllowedRedirect(target)) {
                    break;
                }
                request = request.newBuilder().url(target).build();
            } catch (RoamException e) {
                throw e;
            } catch (IOException e) {
                throw new RoamException(SyncResult.RETRY, e);
            }
        }
        throw new RoamException(SyncResult.RETRY);
    }

    private static SyncResult toResult(int code, String answer) {
        if (code == 401 || code == 403 || (code == 400 && isTokenError(answer))) {
            return SyncResult.ACCESS_DENIED;
        } else if (code == 429 || code == 502 || code == 503 || code == 504) {
            return SyncResult.RETRY;
        }
        return SyncResult.REJECTED;
    }

    private static boolean isTokenError(String answer) {
        try {
            return new JSONObject(answer).optString("message").toLowerCase(Locale.ROOT).contains("token");
        } catch (JSONException e) {
            return false;
        }
    }

    @VisibleForTesting
    static boolean isAllowedRedirect(HttpUrl target) {
        return target.isHttps() && (target.host().equals(ROAM_DOMAIN) || target.host().endsWith("." + ROAM_DOMAIN));
    }
}
