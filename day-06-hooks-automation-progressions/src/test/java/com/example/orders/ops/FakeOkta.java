package com.example.orders.ops;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * A tiny local HTTP server standing in for Okta in tests (JDK only, no Okta calls). Each test registers
 * handlers per "METHOD /path"; every request is recorded so tests can assert what was sent.
 */
final class FakeOkta implements AutoCloseable {

    record Request(String method, String path, String query, String authorization, String body) {
    }

    record Response(int status, String body, Map<String, List<String>> headers) {
        static Response json(int status, String body) {
            return new Response(status, body, Map.of());
        }
    }

    private final HttpServer server;
    private final Map<String, Function<Request, Response>> routes = new ConcurrentHashMap<>();
    final List<Request> requests = new CopyOnWriteArrayList<>();

    FakeOkta() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", this::handle);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    FakeOkta on(String methodAndPath, Function<Request, Response> handler) {
        routes.put(methodAndPath, handler);
        return this;
    }

    private void handle(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Request req = new Request(ex.getRequestMethod(), ex.getRequestURI().getPath(), ex.getRequestURI().getRawQuery(),
            ex.getRequestHeaders().getFirst("Authorization"), body);
        requests.add(req);
        Function<Request, Response> h = routes.get(req.method() + " " + req.path());
        if (h == null) {   // prefix routes, e.g. "GET /api/v1/users/"
            h = routes.entrySet().stream().filter(e -> e.getKey().endsWith("/") && (req.method() + " " + req.path()).startsWith(e.getKey()))
                .map(Map.Entry::getValue).findFirst().orElse(r -> Response.json(404, "{\"errorCode\":\"E0000007\",\"errorSummary\":\"Not found\"}"));
        }
        Response res = h.apply(req);
        res.headers().forEach((k, v) -> v.forEach(x -> ex.getResponseHeaders().add(k, x)));
        byte[] out = res.body() == null ? new byte[0] : res.body().getBytes(StandardCharsets.UTF_8);
        if (out.length > 0) ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(res.status(), out.length == 0 ? -1 : out.length);
        if (out.length > 0) ex.getResponseBody().write(out);
        ex.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
