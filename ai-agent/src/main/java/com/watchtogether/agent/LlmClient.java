package com.watchtogether.agent;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Speaks the OpenAI chat completions protocol, which Ollama, Groq, Gemini and OpenRouter all offer. */
class LlmClient {

    /** Local models on a CPU-only CI runner can need minutes for one answer. */
    private static final Duration TIMEOUT = Duration.ofMinutes(10);
    private static final int ATTEMPTS = 3;

    private final JsonMapper mapper = new JsonMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final URI endpoint;
    private final String model;
    private final String apiKey;

    LlmClient(AgentConfig config) {
        this.endpoint = URI.create(config.llmUrl().toString().replaceAll("/+$", "") + "/chat/completions");
        this.model = config.llmModel();
        this.apiKey = config.llmApiKey();
    }

    /** Asks for an answer that follows the JSON schema and maps it to the given type. */
    <T> T ask(String system, String user, String schemaName, String schema, Class<T> type) {
        String body = mapper.writeValueAsString(Map.of(
                "model", model,
                "temperature", 0.4,
                "max_tokens", 3000,
                "messages", List.of(
                        Map.of("role", "system", "content", system),
                        Map.of("role", "user", "content", user)),
                "response_format", Map.of(
                        "type", "json_schema",
                        "json_schema", Map.of(
                                "name", schemaName,
                                "strict", true,
                                "schema", mapper.readTree(schema)))));
        AgentException last = null;
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            try {
                return parse(send(body), type);
            } catch (AgentException e) {
                System.err.printf("LLM attempt %d/%d failed: %s%n", attempt, ATTEMPTS, e.getMessage());
                last = e;
            }
        }
        throw new AgentException("The language model gave no usable answer", last);
    }

    private String send(String body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(endpoint)
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (!apiKey.isEmpty()) {
            request.header("Authorization", "Bearer " + apiKey);
        }
        try {
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new AgentException("HTTP " + response.statusCode() + ": " + response.body());
            }
            return response.body();
        } catch (IOException e) {
            throw new AgentException("Cannot reach " + endpoint + ": " + e, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AgentException("Interrupted", e);
        }
    }

    private <T> T parse(String response, Class<T> type) {
        try {
            JsonNode content = mapper.readTree(response).at("/choices/0/message/content");
            return mapper.readValue(content.asString(), type);
        } catch (JacksonException e) {
            throw new AgentException("Answer is not the requested JSON: " + e.getMessage(), e);
        }
    }
}
