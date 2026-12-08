package com.smartchat.smartchat.assistant;

import com.smartchat.smartchat.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Talks to any server that implements the OpenAI chat completions API with streaming
 * ({@code POST {baseUrl}/chat/completions}, server-sent events). That covers the free options
 * this app is meant to run on:
 * <ul>
 *   <li>Ollama on your own machine: {@code http://localhost:11434/v1}, no key</li>
 *   <li>Groq's free tier: {@code https://api.groq.com/openai/v1} with a free API key</li>
 *   <li>and most other providers (OpenRouter, Google's Gemini OpenAI endpoint, LM Studio...)</li>
 * </ul>
 * Plain JDK {@link HttpClient}, so no provider SDK is tied in.
 */
@Slf4j
public class OpenAiCompatibleModel implements AssistantModel {

    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "assistant-reply-timeout");
        thread.setDaemon(true);
        return thread;
    });

    private final HttpClient http;
    private final URI endpoint;
    private final String apiKey;
    private final String model;
    private final Duration replyTimeout;
    private final int maxReplyTokens;
    private final double temperature;
    private final JsonMapper json;

    public OpenAiCompatibleModel(AppProperties.Assistant settings, JsonMapper json) {
        this.endpoint = URI.create(settings.baseUrl().strip().replaceAll("/+$", "") + "/chat/completions");
        this.apiKey = settings.apiKey();
        this.model = settings.model().strip();
        this.replyTimeout = settings.replyTimeout();
        this.maxReplyTokens = settings.maxReplyTokens();
        this.temperature = settings.temperature();
        this.json = json;
        this.http = HttpClient.newBuilder()
                .connectTimeout(settings.connectTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Override
    public String displayName() {
        return model + " (" + endpoint.getHost() + ")";
    }

    @Override
    public boolean connected() {
        return true;
    }

    @Override
    public ModelReply reply(List<ChatTurn> conversation, Consumer<String> onText) {
        HttpRequest.Builder request = HttpRequest.newBuilder(endpoint)
                .timeout(replyTimeout) // until the response starts; the watchdog below covers the rest
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody(conversation)));
        if (StringUtils.hasText(apiKey)) {
            request.header("Authorization", "Bearer " + apiKey.strip());
        }

        HttpResponse<InputStream> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        } catch (HttpConnectTimeoutException | ConnectException e) {
            throw new AssistantModelException("I can't reach my AI model right now. Try again in a little while.",
                    "Can't connect to " + endpoint + ": " + e, e);
        } catch (HttpTimeoutException e) {
            throw new AssistantModelException("The AI model took too long to answer. Try again, or ask something shorter.",
                    "No response from " + endpoint + " within " + replyTimeout, e);
        } catch (IOException e) {
            throw new AssistantModelException("I can't reach my AI model right now. Try again in a little while.",
                    "Request to " + endpoint + " failed: " + e, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssistantModelException("I was interrupted. Try again.", "Interrupted", e);
        }

        if (response.statusCode() != 200) {
            throw errorFor(response.statusCode(), readSome(response.body()));
        }
        return readStream(response.body(), onText);
    }

    private String requestBody(List<ChatTurn> conversation) {
        ObjectNode body = json.createObjectNode();
        body.put("model", model);
        body.put("stream", true);
        body.put("max_tokens", maxReplyTokens);
        body.put("temperature", temperature);
        body.putObject("stream_options").put("include_usage", true);
        ArrayNode messages = body.putArray("messages");
        for (ChatTurn turn : conversation) {
            messages.addObject().put("role", turn.role().apiName()).put("content", turn.content());
        }
        return json.writeValueAsString(body);
    }

    /**
     * Reads the server-sent events: each {@code data:} line is a JSON chunk with the next bit of
     * text in {@code choices[0].delta.content}; {@code data: [DONE]} ends the stream. Usage numbers
     * come in a final chunk ({@code usage}, or {@code x_groq.usage} on Groq).
     */
    private ModelReply readStream(InputStream body, Consumer<String> onText) {
        StringBuilder text = new StringBuilder();
        ThinkingFilter thinking = new ThinkingFilter();
        Integer promptTokens = null;
        Integer completionTokens = null;

        AtomicBoolean timedOut = new AtomicBoolean();
        ScheduledFuture<?> watchdog = WATCHDOG.schedule(() -> {
            timedOut.set(true);
            closeQuietly(body); // unblocks the read below
        }, replyTimeout.toMillis(), TimeUnit.MILLISECONDS);

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (!line.startsWith("data:")) {
                    continue; // blank separators, "event:" lines, ": keep-alive" comments
                }
                String data = line.substring(5).strip();
                if (data.equals("[DONE]")) {
                    break;
                }
                JsonNode chunk;
                try {
                    chunk = json.readTree(data);
                } catch (JacksonException e) {
                    log.debug("Skipping unreadable chunk from {}: {}", endpoint, data);
                    continue;
                }
                if (chunk.hasNonNull("error")) {
                    throw new AssistantModelException("Sorry, my AI model ran into a problem. Try again in a moment.",
                            "Error in stream from " + endpoint + ": " + chunk.get("error"));
                }

                JsonNode content = chunk.path("choices").path(0).path("delta").path("content");
                if (content.isString()) {
                    String visible = thinking.accept(content.stringValue());
                    if (!visible.isEmpty()) {
                        text.append(visible);
                        onText.accept(visible);
                    }
                }

                JsonNode usage = chunk.hasNonNull("usage") ? chunk.get("usage") : chunk.path("x_groq").path("usage");
                if (usage.isObject()) {
                    promptTokens = intOrNull(usage, "prompt_tokens");
                    completionTokens = intOrNull(usage, "completion_tokens");
                }
            }
        } catch (IOException e) {
            if (timedOut.get()) {
                throw new AssistantModelException("The AI model took too long to answer. Try again, or ask something shorter.",
                        "Reply from " + endpoint + " still unfinished after " + replyTimeout, e);
            }
            throw new AssistantModelException("The connection to my AI model was cut off. Try again.",
                    "Stream from " + endpoint + " broke: " + e, e);
        } finally {
            watchdog.cancel(false);
        }

        String rest = thinking.finish();
        if (!rest.isEmpty()) {
            text.append(rest);
            onText.accept(rest);
        }
        return new ModelReply(text.toString().strip(), promptTokens, completionTokens);
    }

    /** Turns an HTTP error into something the user can understand, keeping the details for the logs. */
    AssistantModelException errorFor(int status, String body) {
        String technical = "HTTP " + status + " from " + endpoint + ": " + body;
        return switch (status) {
            case 401, 403 -> new AssistantModelException(
                    "I'm not set up correctly: my AI service rejected the API key. The server admin needs to check ASSISTANT_API_KEY.", technical);
            // Both "no such model" and "no such URL" are 404s; the body says which.
            case 404 -> body.toLowerCase(Locale.ROOT).contains("model")
                    ? new AssistantModelException(
                    "I'm not set up correctly: the AI model \"" + model + "\" isn't available. The server admin needs to check ASSISTANT_MODEL.", technical)
                    : new AssistantModelException(
                    "I'm not set up correctly: my AI service's address wasn't found. The server admin needs to check ASSISTANT_BASE_URL.", technical);
            case 413 -> new AssistantModelException(
                    "That was too much for me to read at once. Try a shorter message, or type /clear to start fresh.", technical);
            case 429 -> new AssistantModelException(
                    "I've hit my AI service's free usage limit for now. Try again in a few minutes.", technical);
            case 400, 422 -> new AssistantModelException(
                    "I couldn't answer that one. Try a shorter message, or type /clear to start fresh.", technical);
            default -> new AssistantModelException(
                    "My AI service is having trouble right now. Try again in a minute.", technical);
        };
    }

    private static Integer intOrNull(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isNumber() ? value.asInt() : null;
    }

    /** The start of an error response, for the logs. */
    private static String readSome(InputStream body) {
        try (body) {
            String text = new String(body.readNBytes(500), StandardCharsets.UTF_8);
            return text.replaceAll("\\s+", " ").strip();
        } catch (IOException e) {
            return "(no body)";
        }
    }

    private static void closeQuietly(InputStream stream) {
        try {
            stream.close();
        } catch (IOException ignored) {
            // already broken; the reader sees the failure
        }
    }
}
