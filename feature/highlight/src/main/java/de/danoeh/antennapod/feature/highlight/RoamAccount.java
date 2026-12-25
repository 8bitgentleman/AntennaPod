package de.danoeh.antennapod.feature.highlight;

import android.content.Context;

import androidx.annotation.VisibleForTesting;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

class RoamAccount {
    private static final String WEB_KEY = "AIzaSyCICs5Pr5aOPY7ISWV6CDgYJdjIkGjZCKI";
    private static final HttpUrl SIGN_IN_URL = HttpUrl.get(
            "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + WEB_KEY);
    private static final HttpUrl REFRESH_URL = HttpUrl.get(
            "https://securetoken.googleapis.com/v1/token?key=" + WEB_KEY);
    private static final HttpUrl USERS_URL = HttpUrl.get("https://firescript-577a2.firebaseio.com/v10/users/");
    private static final HttpUrl GRAPH_URL = HttpUrl.get("https://api.roamresearch.com/api/graph/");
    private static final MediaType JSON_MEDIA_TYPE = MediaType.parse("application/json; charset=utf-8");
    private static final String ROAM_DOMAIN = "roamresearch.com";
    private static final int MAX_REDIRECTS = 3;
    private static final long EXPIRY_MARGIN_MS = 60_000;
    private static final List<String> REVOKED_ERRORS = Arrays.asList("TOKEN_EXPIRED", "USER_DISABLED",
            "USER_NOT_FOUND", "INVALID_REFRESH_TOKEN", "MISSING_REFRESH_TOKEN", "INVALID_GRANT_TYPE");
    private static final List<String> CREDENTIAL_ERRORS = Arrays.asList("INVALID_LOGIN_CREDENTIALS",
            "EMAIL_NOT_FOUND", "INVALID_PASSWORD", "INVALID_EMAIL");

    private final RoamTokenStore tokenStore;
    private final OkHttpClient client;
    private String idToken;
    private String userId;
    private long expiresAt;

    RoamAccount(Context context) {
        this(new RoamTokenStore(context), new OkHttpClient());
    }

    @VisibleForTesting
    RoamAccount(RoamTokenStore tokenStore, OkHttpClient client) {
        this.tokenStore = tokenStore;
        this.client = client.newBuilder().followRedirects(false).build();
    }

    synchronized void signIn(String email, String password) throws RoamException {
        try {
            JSONObject credentials = new JSONObject();
            credentials.put("email", email);
            credentials.put("password", password);
            credentials.put("returnSecureToken", true);
            Answer answer = execute(new Request.Builder().url(SIGN_IN_URL)
                    .post(RequestBody.create(credentials.toString(), JSON_MEDIA_TYPE)).build());
            if (answer.code != 200) {
                throw toSignInException(answer);
            }
            JSONObject session = new JSONObject(answer.body);
            tokenStore.save(session.getString("refreshToken"));
            remember(session.getString("idToken"), session.getString("localId"), session.optLong("expiresIn", 3600));
            RoamPreferences.setAccount(email);
        } catch (RoamException e) {
            throw e;
        } catch (IOException | JSONException e) {
            throw new RoamException(SyncResult.RETRY, R.string.roam_sign_in_failed_message, e);
        }
    }

    synchronized void signOut() {
        tokenStore.clear();
        forget();
        RoamPreferences.setAccount(null);
    }

    synchronized List<String> listGraphs() throws RoamException {
        for (int attempt = 0; ; attempt++) {
            refreshIfNeeded(attempt > 0);
            Answer answer = execute(new Request.Builder().url(USERS_URL.newBuilder()
                    .addPathSegment(userId)
                    .addPathSegment("permissions.json")
                    .addQueryParameter("shallow", "true")
                    .addQueryParameter("auth", idToken).build()).build());
            if ((answer.code == 401 || answer.code == 403) && attempt == 0) {
                continue;
            } else if (answer.code != 200) {
                throw new RoamException(SyncResult.RETRY, R.string.roam_graph_list_failed_message);
            }
            return parseGraphs(answer.body);
        }
    }

    boolean isGraphUsable(String graph) throws RoamException, JSONException {
        try {
            query(graph, "[:find ?u :in $ ?t :where [?p :node/title ?t] [?p :block/uid ?u]]", "Podcast");
            return true;
        } catch (RoamException e) {
            if (e.getResult() == SyncResult.REJECTED) {
                return false;
            }
            throw e;
        }
    }

    synchronized JSONArray query(String graph, String query, Object argument) throws RoamException, JSONException {
        JSONObject body = new JSONObject();
        body.put("query", query);
        body.put("args", new JSONArray().put(argument));
        JSONArray result = new JSONObject(post(graph, "q", body)).optJSONArray("result");
        return result == null ? new JSONArray() : result;
    }

    synchronized void write(String graph, JSONArray actions) throws RoamException, JSONException {
        JSONObject body = new JSONObject();
        body.put("action", "batch-actions");
        body.put("actions", actions);
        post(graph, "write", body);
    }

    private String post(String graph, String route, JSONObject body) throws RoamException {
        HttpUrl url = GRAPH_URL.newBuilder().addPathSegment(graph).addPathSegment(route).build();
        for (int attempt = 0; ; attempt++) {
            refreshIfNeeded(attempt > 0);
            Answer answer = execute(new Request.Builder().url(url)
                    .header("Authorization", "Bearer " + idToken)
                    .header("X-Authorization", "Bearer " + idToken)
                    .post(RequestBody.create(body.toString(), JSON_MEDIA_TYPE)).build());
            if (answer.code / 100 == 2) {
                return answer.body;
            } else if (answer.code == 401 || answer.code == 403) {
                if (attempt == 0) {
                    continue;
                }
                throw new RoamException(SyncResult.ACCESS_DENIED, R.string.roam_graph_denied_message);
            } else if (answer.code == 429 || answer.code == 502 || answer.code == 503 || answer.code == 504) {
                throw new RoamException(SyncResult.RETRY, R.string.roam_unreachable_message);
            }
            throw new RoamException(SyncResult.REJECTED, R.string.roam_graph_unusable_message);
        }
    }

    private void refreshIfNeeded(boolean force) throws RoamException {
        if (!force && idToken != null && System.currentTimeMillis() < expiresAt - EXPIRY_MARGIN_MS) {
            return;
        }
        String refreshToken = tokenStore.read();
        if (refreshToken == null) {
            throw signedOut();
        }
        Answer answer = execute(new Request.Builder().url(REFRESH_URL).post(new FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refreshToken).build()).build());
        if (answer.code / 100 == 4 && REVOKED_ERRORS.contains(getErrorCode(answer.body))) {
            tokenStore.clear();
            throw signedOut();
        } else if (answer.code != 200) {
            throw new RoamException(SyncResult.RETRY, R.string.roam_unreachable_message);
        }
        try {
            JSONObject session = new JSONObject(answer.body);
            String newRefreshToken = session.optString("refresh_token", refreshToken);
            remember(session.getString("id_token"), session.getString("user_id"), session.optLong("expires_in", 3600));
            if (!newRefreshToken.equals(refreshToken)) {
                tokenStore.save(newRefreshToken);
            }
        } catch (IOException | JSONException e) {
            throw new RoamException(SyncResult.RETRY, R.string.roam_unreachable_message, e);
        }
    }

    private RoamException signedOut() {
        forget();
        RoamPreferences.setSessionExpired();
        return new RoamException(SyncResult.ACCESS_DENIED, R.string.roam_signed_out_message);
    }

    private void remember(String idToken, String userId, long expiresInSeconds) {
        this.idToken = idToken;
        this.userId = userId;
        expiresAt = System.currentTimeMillis() + expiresInSeconds * 1000;
    }

    private void forget() {
        idToken = null;
        userId = null;
        expiresAt = 0;
    }

    private Answer execute(Request request) throws RoamException {
        Request current = request;
        for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
            try (Response response = client.newCall(current).execute()) {
                if (!response.isRedirect()) {
                    return new Answer(response.code(), response.body() == null ? "" : response.body().string());
                }
                HttpUrl target = current.url().resolve(response.header("Location", ""));
                if (target == null || !isAllowedRedirect(current.url(), target)) {
                    break;
                }
                current = current.newBuilder().url(target).build();
            } catch (IOException e) {
                throw new RoamException(SyncResult.RETRY, R.string.roam_unreachable_message);
            }
        }
        throw new RoamException(SyncResult.RETRY, R.string.roam_unreachable_message);
    }

    @VisibleForTesting
    static boolean isAllowedRedirect(HttpUrl from, HttpUrl to) {
        return to.isHttps() && (from.host().equals(to.host()) || (isRoamHost(from) && isRoamHost(to)));
    }

    private static boolean isRoamHost(HttpUrl url) {
        return url.host().equals(ROAM_DOMAIN) || url.host().endsWith("." + ROAM_DOMAIN);
    }

    private static List<String> parseGraphs(String body) throws RoamException {
        List<String> graphs = new ArrayList<>();
        if ("null".equals(body.trim())) {
            return graphs;
        }
        try {
            Iterator<String> names = new JSONObject(body).keys();
            while (names.hasNext()) {
                graphs.add(names.next());
            }
        } catch (JSONException e) {
            throw new RoamException(SyncResult.RETRY, R.string.roam_graph_list_failed_message, e);
        }
        Collections.sort(graphs, String.CASE_INSENSITIVE_ORDER);
        return graphs;
    }

    private static RoamException toSignInException(Answer answer) {
        String error = getErrorCode(answer.body);
        if (CREDENTIAL_ERRORS.contains(error)) {
            return new RoamException(SyncResult.ACCESS_DENIED, R.string.roam_wrong_password_message);
        } else if (answer.code == 429 || "TOO_MANY_ATTEMPTS_TRY_LATER".equals(error)) {
            return new RoamException(SyncResult.RETRY, R.string.roam_too_many_attempts_message);
        }
        return new RoamException(SyncResult.RETRY, R.string.roam_sign_in_failed_message);
    }

    private static String getErrorCode(String body) {
        try {
            return new JSONObject(body).getJSONObject("error").getString("message")
                    .split(" ")[0].toUpperCase(Locale.ROOT);
        } catch (JSONException e) {
            return "";
        }
    }

    private static class Answer {
        final int code;
        final String body;

        Answer(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }
}
