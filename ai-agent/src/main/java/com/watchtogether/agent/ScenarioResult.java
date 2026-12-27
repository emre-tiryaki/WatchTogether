package com.watchtogether.agent;

import java.util.List;
import java.util.Set;

record ScenarioResult(Scenario scenario, Set<String> exercised, List<Violation> violations) {

    /** @param rule requirement id, or HTTP / LOG for technical failures */
    record Violation(String rule, String step, String detail) {
    }

    boolean passed() {
        return violations.isEmpty();
    }

    String summary() {
        return "%s [%s] exercised %s: %s".formatted(
                scenario.name(),
                String.join(", ", scenario.steps().stream().map(Scenario.Step::describe).toList()),
                exercised.isEmpty() ? "nothing" : String.join(", ", exercised),
                passed() ? "passed" : "FAILED " + violations);
    }
}
