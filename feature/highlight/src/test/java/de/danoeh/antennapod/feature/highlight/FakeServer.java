package de.danoeh.antennapod.feature.highlight;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

class FakeServer implements Interceptor {
    final List<String> requests = new ArrayList<>();
    final List<String> bodies = new ArrayList<>();
    private final Deque<Integer> codes = new ArrayDeque<>();
    private final Deque<String> responses = new ArrayDeque<>();

    FakeServer respond(int code, String body) {
        codes.add(code);
        responses.add(body);
        return this;
    }

    OkHttpClient client() {
        return new OkHttpClient.Builder().addInterceptor(this).build();
    }

    @NonNull
    @Override
    public Response intercept(@NonNull Chain chain) throws IOException {
        Request request = chain.request();
        Buffer buffer = new Buffer();
        if (request.body() != null) {
            request.body().writeTo(buffer);
        }
        requests.add(request.method() + " " + request.url());
        bodies.add(buffer.readUtf8());
        if (codes.isEmpty()) {
            throw new IOException("No connection");
        }
        return new Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(codes.remove())
                .message("")
                .body(ResponseBody.create(responses.remove(), MediaType.get("application/json")))
                .build();
    }
}
