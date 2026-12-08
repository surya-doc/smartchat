package com.smartchat.smartchat.assistant;

import com.smartchat.smartchat.config.AppProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the client against a local fake of the chat completions API. */
class OpenAiCompatibleModelTest {

    private static final List<ChatTurn> QUESTION = List.of(ChatTurn.system("Be brief."), ChatTurn.user("What is 2+2?"));

    private final JsonMapper json = JsonMapper.builder().build();
    private HttpServer server;
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private volatile Responder responder;

    interface Responder {
        void respond(HttpExchange exchange) throws IOException;
    }

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            responder.respond(exchange);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private OpenAiCompatibleModel model(String apiKey, Duration replyTimeout) {
        return model("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/", apiKey, replyTimeout);
    }

    private OpenAiCompatibleModel model(String baseUrl, String apiKey, Duration replyTimeout) {
        AppProperties.Assistant settings = new AppProperties.Assistant(baseUrl, apiKey, "test-model",
                Duration.ofSeconds(2), replyTimeout, 256, 0.5, 20, 12_000, 8_000, 20, 100, 1);
        return new OpenAiCompatibleModel(settings, json);
    }

    private static Responder stream(String... events) {
        return exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                for (String event : events) {
                    out.write(("data: " + event + "\n\n").getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
            }
        };
    }

    private static String delta(String text) {
        return "{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"" + text + "\"}}]}";
    }

    private static Responder status(int code, String body) {
        return exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(code, bytes.length);
            exchange.getResponseBody().write(bytes);
        };
    }

    @Test
    void streamsTheAnswerAndReportsUsage() {
        responder = stream(
                "{\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\"}}]}",
                delta("2 + 2"),
                delta(" = **4**"),
                "{\"choices\":[],\"usage\":{\"prompt_tokens\":21,\"completion_tokens\":7}}",
                "[DONE]");
        List<String> pieces = new ArrayList<>();

        ModelReply reply = model("key-123", Duration.ofSeconds(5)).reply(QUESTION, pieces::add);

        assertThat(pieces).containsExactly("2 + 2", " = **4**");
        assertThat(reply.text()).isEqualTo("2 + 2 = **4**");
        assertThat(reply.promptTokens()).isEqualTo(21);
        assertThat(reply.completionTokens()).isEqualTo(7);
    }

    @Test
    void sendsTheModelTheConversationAndTheKey() {
        responder = stream(delta("ok"), "[DONE]");

        model("key-123", Duration.ofSeconds(5)).reply(QUESTION, piece -> { });

        JsonNode body = json.readTree(requestBody.get());
        assertThat(body.get("model").asString()).isEqualTo("test-model");
        assertThat(body.get("stream").asBoolean()).isTrue();
        assertThat(body.get("max_tokens").asInt()).isEqualTo(256);
        assertThat(body.get("messages").get(0).get("role").asString()).isEqualTo("system");
        assertThat(body.get("messages").get(1).get("content").asString()).isEqualTo("What is 2+2?");
        assertThat(authorization.get()).isEqualTo("Bearer key-123");
    }

    @Test
    void sendsNoKeyWhenThereIsNone() {
        responder = stream(delta("ok"), "[DONE]");

        model("", Duration.ofSeconds(5)).reply(QUESTION, piece -> { });

        assertThat(authorization.get()).isNull();
    }

    @Test
    void readsGroqsUsageFieldAndSkipsKeepAlives() {
        responder = exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write((": keep-alive\n\n" + "data: " + delta("Hi") + "\n\n"
                        + "data: {\"choices\":[{\"delta\":{}}],\"x_groq\":{\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":1}}}\n\n"
                        + "data: [DONE]\n\n").getBytes(StandardCharsets.UTF_8));
            }
        };

        ModelReply reply = model("k", Duration.ofSeconds(5)).reply(QUESTION, piece -> { });

        assertThat(reply.text()).isEqualTo("Hi");
        assertThat(reply.promptTokens()).isEqualTo(5);
    }

    @Test
    void hidesReasoningModelsThinking() {
        responder = stream(delta("<think>"), delta("The user asks 2+2."), delta("</think>"), delta("4"), "[DONE]");
        List<String> pieces = new ArrayList<>();

        ModelReply reply = model("k", Duration.ofSeconds(5)).reply(QUESTION, pieces::add);

        assertThat(reply.text()).isEqualTo("4");
        assertThat(String.join("", pieces)).isEqualTo("4");
    }

    @Test
    void explainsARejectedKey() {
        responder = status(401, "{\"error\":{\"message\":\"Invalid API Key\"}}");

        assertThatThrownBy(() -> model("bad", Duration.ofSeconds(5)).reply(QUESTION, piece -> { }))
                .isInstanceOf(AssistantModelException.class)
                .satisfies(e -> {
                    assertThat(((AssistantModelException) e).userMessage()).contains("API key");
                    assertThat(e.getMessage()).contains("401").contains("Invalid API Key");
                });
    }

    @Test
    void explainsTheProvidersFreeLimit() {
        responder = status(429, "{\"error\":{\"message\":\"Rate limit reached\"}}");

        assertThatThrownBy(() -> model("k", Duration.ofSeconds(5)).reply(QUESTION, piece -> { }))
                .isInstanceOf(AssistantModelException.class)
                .satisfies(e -> assertThat(((AssistantModelException) e).userMessage()).contains("free usage limit"));
    }

    @Test
    void explainsAnUnknownModel() {
        responder = status(404, "{\"error\":\"model 'test-model' not found\"}");

        assertThatThrownBy(() -> model("k", Duration.ofSeconds(5)).reply(QUESTION, piece -> { }))
                .isInstanceOf(AssistantModelException.class)
                .satisfies(e -> assertThat(((AssistantModelException) e).userMessage()).contains("\"test-model\" isn't available"));
    }

    @Test
    void explainsAWrongAddress() {
        responder = status(404, "{\"error\":{\"message\":\"Unknown request URL: POST /v1/chat/completions\",\"code\":\"unknown_url\"}}");

        assertThatThrownBy(() -> model("k", Duration.ofSeconds(5)).reply(QUESTION, piece -> { }))
                .isInstanceOf(AssistantModelException.class)
                .satisfies(e -> assertThat(((AssistantModelException) e).userMessage()).contains("ASSISTANT_BASE_URL"));
    }

    @Test
    void explainsAnErrorSentInsideTheStream() {
        responder = stream(delta("Par"), "{\"error\":{\"message\":\"overloaded\"}}");

        assertThatThrownBy(() -> model("k", Duration.ofSeconds(5)).reply(QUESTION, piece -> { }))
                .isInstanceOf(AssistantModelException.class)
                .hasMessageContaining("overloaded");
    }

    @Test
    void explainsWhenTheServerIsntRunning() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        OpenAiCompatibleModel unreachable = model("http://127.0.0.1:" + closedPort + "/v1", null, Duration.ofSeconds(5));

        assertThatThrownBy(() -> unreachable.reply(QUESTION, piece -> { }))
                .isInstanceOf(AssistantModelException.class)
                .satisfies(e -> assertThat(((AssistantModelException) e).userMessage()).contains("can't reach"));
    }

    @Test
    void givesUpOnAnAnswerThatStalls() {
        responder = exchange -> {
            exchange.sendResponseHeaders(200, 0);
            OutputStream out = exchange.getResponseBody();
            out.write(("data: " + delta("Thinking") + "\n\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            try {
                Thread.sleep(3_000); // never finishes in time
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };

        long started = System.nanoTime();
        assertThatThrownBy(() -> model("k", Duration.ofMillis(500)).reply(QUESTION, piece -> { }))
                .isInstanceOf(AssistantModelException.class)
                .satisfies(e -> assertThat(((AssistantModelException) e).userMessage()).contains("took too long"));
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(2_500));
    }

    @Test
    void namesTheModelAndHostForTheUi() {
        assertThat(model("k", Duration.ofSeconds(1)).displayName()).isEqualTo("test-model (127.0.0.1)");
    }
}
