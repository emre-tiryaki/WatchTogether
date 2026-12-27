package com.watchtogether.agent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Reads the application log and lets the language model suggest causes for what went wrong. */
class LogAnalyzer {

    record Diagnosis(String probableCause, String evidence, String suggestedFix) {
    }

    private static final int MAX_LINES = 60;
    private static final Pattern ERROR = Pattern.compile("^\\S+\\s+ERROR\\s");

    private static final String SYSTEM = """
            You are a senior Java engineer diagnosing a failed test run of a Spring Boot application. Base every
            statement on the given failures and log lines. If they are not enough, say what is missing instead of
            guessing. Answer only with JSON.
            """;

    private static final String SCHEMA = """
            {"type":"object","additionalProperties":false,
             "required":["probableCause","evidence","suggestedFix"],"properties":{
               "probableCause":{"type":"string"},"evidence":{"type":"string"},"suggestedFix":{"type":"string"}}}
            """;

    private final LlmClient llm;
    private final List<String> lines;

    LogAnalyzer(LlmClient llm, Path log) {
        this.llm = llm;
        try {
            this.lines = Files.readAllLines(log);
        } catch (IOException e) {
            throw new AgentException("Cannot read the application log " + log, e);
        }
    }

    /** The application logs at ERROR only for unhandled exceptions, so any such line is a defect. */
    List<String> errors() {
        return lines.stream().filter(line -> ERROR.matcher(line).find()).toList();
    }

    Diagnosis diagnose(List<ScenarioResult> failures) {
        String recentLog = lines.stream()
                .skip(Math.max(0, lines.size() - MAX_LINES))
                .collect(Collectors.joining("\n"));
        return llm.ask(SYSTEM, """
                Failed scenarios:
                %s

                Errors in the log:
                %s

                Last lines of the application log:
                %s
                """.formatted(
                failures.stream().map(ScenarioResult::summary).collect(Collectors.joining("\n")),
                String.join("\n", errors()),
                recentLog), "diagnosis", SCHEMA, Diagnosis.class);
    }
}
