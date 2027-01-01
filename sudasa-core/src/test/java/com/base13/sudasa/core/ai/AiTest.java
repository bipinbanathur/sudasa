package com.base13.sudasa.core.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import com.base13.sudasa.core.Database;
import com.base13.sudasa.core.Settings;
import com.base13.sudasa.core.Settings.AiChoice;

/** Talks to a pretend service on this computer. Nothing here uses a real key or the internet. */
class AiTest {

    static final AiRequest REQUEST = new AiRequest("Be brief.", List.of(new AiRequest.Turn("Q1", "A1")), "Q2");

    @TempDir Path temp;
    Database db;
    Settings settings;
    HttpServer server;
    String address;
    int status = 200;
    String answer = "";
    String path;
    String auth;
    JsonNode sent;

    @BeforeEach void open() throws Exception {
        db = new Database(temp.resolve("a.db"));
        settings = new Settings(db);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        address = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/", x -> {
            path = x.getRequestURI().getPath();
            auth = x.getRequestHeaders().getFirst("Authorization") + "|" + x.getRequestHeaders().getFirst("X-Api-Key");
            sent = new ObjectMapper().readTree(x.getRequestBody());
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().add("Content-Type", status == 200 ? "text/event-stream" : "application/json");
            x.sendResponseHeaders(status, body.length);
            try (x) { x.getResponseBody().write(body); }
        });
        server.start();
    }

    @AfterEach void close() throws Exception {
        server.stop(0);
        db.close();
    }

    static String claudeStream(String stop) {
        return """
                event: message_start
                data: {"type":"message_start","message":{"id":"m","type":"message","role":"assistant","model":"claude-opus-5-6","content":[],"stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":1000,"output_tokens":1}}}

                event: content_block_start
                data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}

                event: content_block_delta
                data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Hello "}}

                event: content_block_delta
                data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"there"}}

                event: content_block_stop
                data: {"type":"content_block_stop","index":0}

                event: message_delta
                data: {"type":"message_delta","delta":{"stop_reason":"%s","stop_sequence":null},"usage":{"output_tokens":500}}

                event: message_stop
                data: {"type":"message_stop"}

                """.formatted(stop);
    }

    @Test void claudeIsAskedAndItsAnswerPutTogether() throws Exception {
        answer = claudeStream("end_turn");
        StringBuilder pieces = new StringBuilder();
        AiReply reply = new ClaudeProvider("test-key", address).ask(REQUEST, "claude-opus-5-6", pieces::append, () -> false);
        assertEquals(new AiReply("Hello there", "claude-opus-5-6", 1000, 500, true), reply);
        assertEquals("Hello there", pieces.toString());
        assertEquals("/v1/messages", path);
        assertTrue(auth.contains("test-key"));
        assertEquals("claude-opus-5-6", sent.path("model").asText());
        assertEquals("default", sent.path("fallbacks").asText());
        assertEquals("medium", sent.path("output_config").path("effort").asText());
        assertEquals(List.of("user", "assistant", "user"), sent.path("messages").findValuesAsText("role"));
        assertTrue(sent.path("system").toString().contains("Be brief."));
    }

    @Test void claudeProblemsAreExplained() {
        answer = claudeStream("refusal");
        ClaudeProvider claude = new ClaudeProvider("k", address);
        assertTrue(assertThrows(AiException.class, () -> claude.ask(REQUEST, "claude-opus-5-6", p -> { }, () -> false)).getMessage().contains("declined"));
        status = 401;
        answer = "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"bad\"}}";
        assertTrue(assertThrows(AiException.class, () -> claude.ask(REQUEST, "claude-opus-5-6", p -> { }, () -> false)).getMessage().contains("key"));
    }

    @Test void chatFormatIsAskedAndRead() throws Exception {
        answer = """
                data: {"model":"gpt-6.2-sol","choices":[{"index":0,"delta":{"role":"assistant","content":""},"finish_reason":null}]}

                data: {"model":"gpt-6.2-sol","choices":[{"index":0,"delta":{"content":"नमस्ते"},"finish_reason":null}]}

                data: {"model":"gpt-6.2-sol","choices":[{"index":0,"delta":{},"finish_reason":"length"}]}

                data: {"model":"gpt-6.2-sol","choices":[],"usage":{"prompt_tokens":10,"completion_tokens":5}}

                data: [DONE]

                """;
        AiReply reply = new ChatProvider("OpenAI", address, "k").ask(REQUEST, "gpt-6.2-sol", p -> { }, () -> false);
        assertEquals(new AiReply("नमस्ते", "gpt-6.2-sol", 10, 5, false), reply);
        assertEquals("/chat/completions", path);
        assertEquals("Bearer k|null", auth);
        assertFalse(sent.path("store").asBoolean(true));
        assertEquals(List.of("system", "user", "assistant", "user"), sent.path("messages").findValuesAsText("role"));
    }

    @Test void anAnswerCutOffByTheNetworkIsNotTakenAsComplete() {
        answer = "data: {\"choices\":[{\"delta\":{\"content\":\"Half\"}}]}\n\n";
        ChatProvider chat = new ChatProvider("OpenAI", address, "k");
        assertThrows(AiException.class, () -> chat.ask(REQUEST, "m", p -> { }, () -> false));
        assertThrows(InterruptedIOException.class, () -> chat.ask(REQUEST, "m", p -> { }, () -> true));
        server.stop(0);
        assertTrue(assertThrows(AiException.class, () -> new ChatProvider("The model", address, null).ask(REQUEST, "m", p -> { }, () -> false))
                .getMessage().contains("running"));
    }

    @Test void nothingIsSentWhenOffOrOverTheLimit() throws Exception {
        AiService ai = new AiService(db, settings, new Secrets(temp), address, address);
        assertTrue(ai.missing().contains("off"));
        assertThrows(AiException.class, () -> ai.ask(REQUEST, p -> { }, () -> false));
        assertNull(path);

        settings.aiChoice(AiChoice.LOCAL);
        settings.aiModel(AiChoice.LOCAL, "llama");
        settings.localAddress(address + "/v1/");
        answer = "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":7,\"completion_tokens\":3}}\n\n";
        assertEquals("ok", ai.ask(REQUEST, p -> { }, () -> false).text());
        assertEquals("/v1/chat/completions", path);
        assertEquals(new AiService.Usage(1, 7, 3, 0, false), ai.thisMonth());
    }

    @Test void pricesAndSettings() throws Exception {
        assertEquals(0.024, Prices.cost("claude-opus-5-6", 1000, 1000).orElseThrow(), 1e-9);
        assertTrue(Prices.cost("gpt-6.2-sol-2026-11-01", 1, 1).isPresent());
        assertTrue(Prices.cost("something-else", 1, 1).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> settings.aiModel(AiChoice.CLAUDE, "two words"));
        assertThrows(IllegalArgumentException.class, () -> settings.localAddress("file:///x"));
        assertThrows(IllegalArgumentException.class, () -> settings.monthlyLimit(-1));
        assertEquals("claude-opus-5-6", settings.aiModel(AiChoice.CLAUDE));
    }

    @Test @EnabledOnOs(OS.WINDOWS) void keysAreEncryptedOnWindowsAndTheLimitHolds() throws Exception {
        Secrets secrets = new Secrets(temp);
        secrets.save("claude", " test-key-1234567890 ");
        assertEquals("test-key-1234567890", secrets.read("claude").orElseThrow());
        assertFalse(new String(Files.readAllBytes(temp.resolve("claude.key")), StandardCharsets.ISO_8859_1).contains("test-key"));
        settings.aiChoice(AiChoice.CLAUDE);
        AiService ai = new AiService(db, settings, secrets, address, address);
        answer = claudeStream("end_turn");
        ai.ask(REQUEST, p -> { }, () -> false);
        assertEquals(0.014, ai.thisMonth().cost(), 1e-9);
        settings.monthlyLimit(0.014);
        path = null;
        assertTrue(assertThrows(IOException.class, () -> ai.ask(REQUEST, p -> { }, () -> false)).getMessage().contains("limit"));
        assertNull(path);
        secrets.delete("claude");
    }
}
