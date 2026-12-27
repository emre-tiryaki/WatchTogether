package com.watchtogether.agent;

import com.watchtogether.agent.LogAnalyzer.Diagnosis;
import com.watchtogether.agent.ScenarioPlanner.Plan;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Plans scenarios with a language model, executes them, looks at what is still untested and plans again.
 * Exit codes: 0 passed, 1 defects found, 2 the agent could not run.
 */
public final class TestAgent {

    private static final List<String> REQUIREMENTS = List.of("R1", "R2", "R3", "R4", "R5", "R6", "R7", "R8");

    private TestAgent() {
    }

    public static void main(String[] args) throws IOException {
        AgentConfig config = AgentConfig.from(System.getenv());
        Report report;
        try {
            report = run(config);
        } catch (AgentException e) {
            e.printStackTrace();
            Files.writeString(config.report(),
                    "# AI Agent test raporu\n\n**Ajan çalışamadı:** " + e.getMessage() + "\n");
            System.exit(2);
            return;
        }
        String markdown = report.toMarkdown();
        Files.writeString(config.report(), markdown);
        System.out.println(markdown);
        System.exit(report.passed() ? 0 : 1);
    }

    static Report run(AgentConfig config) throws IOException {
        LlmClient llm = new LlmClient(config);
        ScenarioRunner runner = new ScenarioRunner(new AppClient(config.appUrl()));
        ScenarioPlanner planner = new ScenarioPlanner(
                llm, Files.readString(config.requirements()), ExistingTests.in(config.existingTests()));

        List<ScenarioResult> results = new ArrayList<>();
        Set<String> uncovered = new TreeSet<>(REQUIREMENTS);
        Plan first = planner.firstPlan();
        execute(first, runner, results, uncovered);
        int rounds = 1;
        while (rounds < config.maxRounds() && !uncovered.isEmpty()
                && results.stream().allMatch(ScenarioResult::passed)) {
            rounds++;
            execute(planner.nextPlan(uncovered, results), runner, results, uncovered);
        }
        if (results.isEmpty()) {
            throw new AgentException("The language model produced no valid scenario: " + planner.rejected());
        }

        LogAnalyzer log = new LogAnalyzer(llm, config.appLog());
        List<ScenarioResult> failures = results.stream().filter(result -> !result.passed()).toList();
        Diagnosis diagnosis = failures.isEmpty() && log.errors().isEmpty() ? null : diagnose(log, failures);
        return new Report(config.llmModel(), rounds, first.gaps(), results, planner.rejected(), uncovered,
                log.errors(), diagnosis);
    }

    private static void execute(Plan plan, ScenarioRunner runner, List<ScenarioResult> results,
            Set<String> uncovered) {
        for (Scenario scenario : plan.scenarios()) {
            ScenarioResult result = runner.run(scenario);
            System.out.println(result.summary());
            results.add(result);
            uncovered.removeAll(result.exercised());
        }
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
