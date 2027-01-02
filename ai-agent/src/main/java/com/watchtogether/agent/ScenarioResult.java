package com.watchtogether.agent;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

record ScenarioResult(Scenario scenario, Set<String> exercised, List<Violation> violations) {

    /** @param rule requirement id, or HTTP / LOG for technical failures */
    record Violation(String rule, String step, String detail) {
    }

    boolean passed() {
        return violations.isEmpty();
    }

    String steps() {
        return scenario.members() + " members [" + scenario.steps().stream()
                .map(Scenario.Step::describe).collect(Collectors.joining(", ")) + "]";
    }

    String summary() {
        return "%s, %s exercised %s: %s".formatted(
                scenario.name(),
                steps(),
                exercised.isEmpty() ? "nothing" : String.join(", ", exercised),
                passed() ? "passed" : "FAILED " + violations);
    }
}
