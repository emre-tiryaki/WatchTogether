package com.watchtogether.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LlmClientTest {

    record Answer(int value) {
    }

    private final Queue<String> answers = new ArrayDeque<>();
    private HttpServer server;
    private LlmClient client;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] body = answers.remove().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        client = new LlmClient(AgentConfig.from(
                Map.of("LLM_BASE_URL", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/")));
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    @DisplayName("An answer that is not valid JSON is asked for again")
    void retries() {
        answers.addAll(List.of(completion("not json"), completion("{\\\"value\\\":7}")));

        assertThat(ask().value()).isEqualTo(7);
    }

    @Test
    @DisplayName("Without a usable answer the agent fails instead of passing silently")
    void givesUp() {
        answers.addAll(List.of(completion("x"), completion("x"), completion("x")));

        assertThatThrownBy(this::ask).isInstanceOf(AgentException.class);
    }

    private Answer ask() {
        return client.ask("system", "user", "answer", "{\"type\":\"object\"}", Answer.class);
    }

    private static String completion(String content) {
        return "{\"choices\":[{\"message\":{\"content\":\"" + content + "\"}}]}";
    }
}
