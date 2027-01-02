package com.watchtogether.agent;

import com.watchtogether.agent.LogAnalyzer.Diagnosis;
import com.watchtogether.agent.ScenarioPlanner.Gap;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Lets a language model design a scenario per requirement, executes it, looks at what is still untested and
 * asks again with that feedback. Exit codes: 0 passed, 1 defects found, 2 no meaningful result (the agent
 * could not run or exercised too few requirements).
 */
public final class TestAgent {

    private static final List<String> REQUIREMENTS = List.of("R1", "R2", "R3", "R4", "R5", "R6", "R7", "R8");
    private static final int EXPLORATORY_SCENARIOS = 2;

    private TestAgent() {
    }

    public static void main(String[] args) throws IOException {
        AgentConfig config = AgentConfig.from(System.getenv());
        Report report;
        try {
            report = run(config);
        } catch (RuntimeException e) { // Also a bug in the agent: without a report nobody knows what happened.
            e.printStackTrace();
            Files.writeString(config.report(),
                    "# AI Agent test raporu\n\n**Ajan çalışamadı:** " + e + "\n");
            System.exit(2);
            return;
        }
        String markdown = report.toMarkdown();
        Files.writeString(config.report(), markdown);
        System.out.println(markdown);
        System.exit(report.defectsFound() ? 1 : report.enoughCoverage() ? 0 : 2);
    }

    static Report run(AgentConfig config) throws IOException {
        LlmClient llm = new LlmClient(config);
        ScenarioRunner runner = new ScenarioRunner(config.appUrl());
        ScenarioPlanner planner = new ScenarioPlanner(llm, Files.readString(config.requirements()));
        List<Gap> gaps = planner.findGaps(ExistingTests.in(config.existingTests()));

        List<ScenarioResult> results = new ArrayList<>();
        Set<String> uncovered = new TreeSet<>(REQUIREMENTS);
        for (int attempt = 1; attempt <= config.attempts() && !uncovered.isEmpty(); attempt++) {
            for (String requirement : List.copyOf(uncovered)) {
                if (!uncovered.contains(requirement)) {
                    continue; // An earlier scenario of this round covered it by chance.
                }
                planner.scenarioFor(requirement).ifPresent(scenario -> {
                    ScenarioResult result = execute(scenario, runner, results, uncovered);
                    if (!result.exercised().contains(requirement)) {
                        planner.missed(requirement, result);
                    }
                });
            }
        }
        for (int i = 0; i < EXPLORATORY_SCENARIOS; i++) {
            planner.exploratoryScenario(results)
                    .ifPresent(scenario -> execute(scenario, runner, results, uncovered));
        }

        LogAnalyzer log = new LogAnalyzer(llm, config.appLog());
        List<ScenarioResult> failures = results.stream().filter(result -> !result.passed()).toList();
        Diagnosis diagnosis = failures.isEmpty() && log.errors().isEmpty() ? null : diagnose(log, failures);
        boolean enoughCoverage = REQUIREMENTS.size() - uncovered.size() >= config.minCoverage();
        return new Report(config.llmModel(), enoughCoverage, gaps, results, planner.rejected(), uncovered,
                log.errors(), diagnosis);
    }

    private static ScenarioResult execute(Scenario scenario, ScenarioRunner runner, List<ScenarioResult> results,
            Set<String> uncovered) {
        ScenarioResult result = runner.run(scenario);
        System.out.println(result.summary());
        results.add(result);
        uncovered.removeAll(result.exercised());
        return result;
    }

    /** Found defects must be reported even when the model cannot explain them. */
    private static Diagnosis diagnose(LogAnalyzer log, List<ScenarioResult> failures) {
        try {
            return log.diagnose(failures);
        } catch (AgentException e) {
            return new Diagnosis("The language model gave no diagnosis", e.getMessage(), "Check the log manually");
        }
    }
}
