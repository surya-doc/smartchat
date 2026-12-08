package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.config.AppProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** A local stand-in for api.razorpay.com: canned responses per "METHOD path", and a log of requests. */
class FakeRazorpay implements AutoCloseable {

    record Request(String method, String path, String authorization, String body) {
    }

    private final HttpServer server;
    private final Map<String, int[]> statuses = new ConcurrentHashMap<>();
    private final Map<String, String> bodies = new ConcurrentHashMap<>();
    final List<Request> requests = new CopyOnWriteArrayList<>();

    FakeRazorpay() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    FakeRazorpay respond(String methodAndPath, int status, String body) {
        statuses.put(methodAndPath, new int[]{status});
        bodies.put(methodAndPath, body);
        return this;
    }

    AppProperties.Billing.Razorpay settings(String webhookSecret) {
        return new AppProperties.Billing.Razorpay("rzp_test_key", "test_key_secret", webhookSecret,
                "http://127.0.0.1:" + server.getAddress().getPort());
    }

    private void handle(HttpExchange exchange) throws IOException {
        String key = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
        requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                exchange.getRequestHeaders().getFirst("Authorization"),
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
        int status = statuses.getOrDefault(key, new int[]{404})[0];
        byte[] body = bodies.getOrDefault(key, "{\"error\":{\"code\":\"BAD_REQUEST_ERROR\",\"description\":\"not found\"}}")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
