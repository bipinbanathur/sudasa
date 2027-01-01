package com.base13.sudasa.core.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** OpenAI, and programs on this computer that answer in the same format. */
final class ChatProvider implements AiProvider {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String name;
    private final String address;
    private final String key;

    /** {@code key} is null for a program on this computer. */
    ChatProvider(String name, String address, String key) {
        this.name = name;
        this.address = address;
        this.key = key;
    }

    @Override public AiReply ask(AiRequest request, String model, Consumer<String> piece, BooleanSupplier cancelled) throws IOException {
        ObjectNode body = JSON.createObjectNode().put("model", model).put("stream", true);
        body.putObject("stream_options").put("include_usage", true);
        // Older programs know only max_tokens; OpenAI's newer models accept only the other name.
        body.put(key == null ? "max_tokens" : "max_completion_tokens", MAX_OUTPUT);
        if (key != null) body.put("store", false);
        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", request.instructions());
        for (AiRequest.Turn t : request.earlier()) {
            messages.addObject().put("role", "user").put("content", t.question());
            messages.addObject().put("role", "assistant").put("content", t.answer());
        }
        messages.addObject().put("role", "user").put("content", request.message());

        HttpRequest.Builder http = HttpRequest.newBuilder(URI.create(address + "/chat/completions")).timeout(Duration.ofMinutes(10))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        if (key != null) http.header("Authorization", "Bearer " + key);
        try (HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(20)).build()) {
            HttpResponse<java.io.InputStream> response = client.send(http.build(), HttpResponse.BodyHandlers.ofInputStream());
            try (BufferedReader lines = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                if (response.statusCode() != 200) throw failure(response.statusCode(), model, lines);
                return read(lines, model, piece, cancelled);
            } finally {
                client.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } catch (AiException | InterruptedIOException e) {
            throw e;
        } catch (IOException e) {
            throw new AiException(key == null ? "The model program on this computer did not answer at " + address + ". Check that it is running."
                    : name + " could not be reached. Check your internet connection.", e);
        }
    }

    private AiReply read(BufferedReader lines, String model, Consumer<String> piece, BooleanSupplier cancelled) throws IOException {
        StringBuilder text = new StringBuilder();
        String used = model;
        long input = 0;
        long output = 0;
        String finish = null;
        for (String line; (line = lines.readLine()) != null; ) {
            if (cancelled.getAsBoolean()) throw new InterruptedIOException();
            if (!line.startsWith("data:")) continue;
            String data = line.substring(5).strip();
            if (data.equals("[DONE]")) break;
            JsonNode event;
            try {
                event = JSON.readTree(data);
            } catch (JsonProcessingException e) {
                throw new AiException("The answer could not be read.", e);
            }
            if (event.hasNonNull("error")) throw new AiException(name + " stopped with an error: " + event.path("error").path("message").asText());
            if (event.hasNonNull("model")) used = event.get("model").asText();
            if (event.hasNonNull("usage")) {
                input = event.get("usage").path("prompt_tokens").asLong();
                output = event.get("usage").path("completion_tokens").asLong();
            }
            JsonNode choice = event.path("choices").path(0);
            String part = choice.path("delta").path("content").asText("");
            if (!part.isEmpty() && !choice.path("delta").path("content").isNull()) {
                text.append(part);
                piece.accept(part);
            }
            if (choice.hasNonNull("finish_reason")) finish = choice.get("finish_reason").asText();
        }
        if (finish == null) throw new AiException("The connection ended before the answer was complete.");
        if (text.isEmpty()) throw new AiException(name + " gave no answer to this question.");
        return new AiReply(text.toString(), used, input, output, !finish.equals("length"));
    }

    private AiException failure(int status, String model, BufferedReader body) throws IOException {
        StringBuilder all = new StringBuilder();
        for (String line; (line = body.readLine()) != null && all.length() < 10_000; ) all.append(line);
        String detail = "";
        try {
            detail = JSON.readTree(all.toString()).path("error").path("message").asText("");
        } catch (JsonProcessingException e) {
            // The explanation isn't in the usual form; the status says enough.
        }
        return new AiException(switch (status) {
            case 401 -> name + " did not accept the key. Check it in Settings, under AI.";
            case 404 -> name + " has no model called " + model + ". Check the name in Settings, under AI.";
            case 429 -> name + " is limiting requests, or your account has no credit left. " + detail;
            default -> status >= 500 ? name + " is busy or having problems. Try again shortly."
                    : name + " refused the request" + (detail.isEmpty() ? " (" + status + ")." : ": " + detail);
        });
    }
}
