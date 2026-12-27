package com.watchtogether.agent;

import java.net.URI;
import java.nio.file.Path;
import java.util.Map;

/** @param llmApiKey empty for a local model */
record AgentConfig(
        URI appUrl,
        URI llmUrl,
        String llmModel,
        String llmApiKey,
        Path requirements,
        Path existingTests,
        Path appLog,
        Path report,
        int maxRounds) {

    static AgentConfig from(Map<String, String> env) {
        return new AgentConfig(
                URI.create(value(env, "APP_URL", "http://localhost:8080")),
                URI.create(value(env, "LLM_BASE_URL", "http://localhost:11434/v1")),
                value(env, "LLM_MODEL", "qwen2.5:3b"),
                value(env, "LLM_API_KEY", ""),
                Path.of(value(env, "REQUIREMENTS_FILE", "docs/requirements.md")),
                Path.of(value(env, "EXISTING_TESTS_DIR", "app/src/test/java")),
                Path.of(value(env, "APP_LOG", "app.log")),
                Path.of(value(env, "REPORT_FILE", "ai-test-report.md")),
                Integer.parseInt(value(env, "MAX_ROUNDS", "3")));
    }

    /** CI passes unset variables as empty strings. */
    private static String value(Map<String, String> env, String name, String fallback) {
        String value = env.get(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
