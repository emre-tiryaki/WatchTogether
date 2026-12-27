package com.watchtogether.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Lets the language model read the requirements, spot gaps in the existing tests and design scenarios. */
class ScenarioPlanner {

    record Gap(String requirement, String missingCase) {
    }

    record Plan(List<Gap> gaps, List<Scenario> scenarios) {
    }

    private static final String SYSTEM = """
            You are a senior software test engineer. You design black-box test scenarios for WatchTogether, a web
            app where a group votes on movies to find one everybody wants to watch. Aim for conflicting votes and
            unusual orders of events that are likely to reveal bugs. Answer only with JSON.
            """;

    private static final String ACTIONS = """
            A scenario starts with a new room of `members` people (1-4). Member 1 is the host, the others are
            guests. Nobody has voted yet. Movies are numbered 1-5. Steps run in order. Actions:
            - LIKE: `member` likes `movie`
            - PASS: `member` passes `movie`
            - UNDO: `member` takes back the vote on `movie`; only useful after that member voted on it
            - WATCH: `member` marks `movie` as watched by the group
            - JOIN: one more person joins; they get the next member number; member and movie are 0
            - FILTER_OUT: the host tightens the filters so that `movie` no longer fits; member is 1
            - GUEST_FILTER: guest `member` (2 or higher) tries to change the filters; movie is 0
            Votes on several movies make a scenario stronger. Use 3-10 steps.
            """;

    private static final String SCHEMA = """
            {"type":"object","additionalProperties":false,"required":["gaps","scenarios"],"properties":{
              "gaps":{"type":"array","maxItems":4,"items":{"type":"object","additionalProperties":false,
                "required":["requirement","missingCase"],"properties":{
                  "requirement":{"type":"string","enum":["R1","R2","R3","R4","R5","R6","R7","R8"]},
                  "missingCase":{"type":"string"}}}},
              "scenarios":{"type":"array","minItems":2,"maxItems":4,"items":{"type":"object",
                "additionalProperties":false,"required":["name","goal","members","steps"],"properties":{
                  "name":{"type":"string"},
                  "goal":{"type":"string"},
                  "members":{"type":"integer","minimum":1,"maximum":4},
                  "steps":{"type":"array","minItems":3,"maxItems":12,"items":{"type":"object",
                    "additionalProperties":false,"required":["action","member","movie"],"properties":{
                      "action":{"type":"string",
                        "enum":["LIKE","PASS","UNDO","WATCH","JOIN","FILTER_OUT","GUEST_FILTER"]},
                      "member":{"type":"integer","minimum":0,"maximum":8},
                      "movie":{"type":"integer","minimum":0,"maximum":5}}}}}}}}}
            """;

    private final LlmClient llm;
    private final String requirements;
    private final List<String> existingTests;
    private final List<String> rejected = new ArrayList<>();

    ScenarioPlanner(LlmClient llm, String requirements, List<String> existingTests) {
        this.llm = llm;
        this.requirements = requirements;
        this.existingTests = existingTests;
    }

    Plan firstPlan() {
        return plan("""
                Requirements:
                %s
                Existing automated tests:
                %s

                First list up to 4 gaps: cases the requirements imply but the existing tests do not cover.
                Then design 4 scenarios that target those gaps and different requirements.
                """.formatted(requirements, bullets(existingTests)));
    }

    /** Plans again with what the agent has learned so far. */
    Plan nextPlan(Set<String> uncovered, List<ScenarioResult> results) {
        return plan("""
                Requirements:
                %s
                Scenarios already executed:
                %s
                %s
                The requirements %s have not been exercised yet. Design 2 to 4 new scenarios that exercise them.
                """.formatted(
                requirements,
                bullets(results.stream().map(ScenarioResult::summary).toList()),
                rejected.isEmpty() ? "" : "Rejected as invalid, do not repeat these mistakes:\n" + bullets(rejected),
                String.join(", ", uncovered)));
    }

    List<String> rejected() {
        return rejected;
    }

    private Plan plan(String task) {
        Plan plan = llm.ask(SYSTEM + ACTIONS, task, "test_plan", SCHEMA, Plan.class);
        List<Scenario> valid = new ArrayList<>();
        for (Scenario scenario : plan.scenarios()) {
            List<String> problems = scenario.problems();
            if (problems.isEmpty()) {
                valid.add(scenario);
            } else {
                rejected.add(scenario.name() + ": " + String.join("; ", problems));
            }
        }
        return new Plan(plan.gaps(), valid);
    }

    private static String bullets(List<String> lines) {
        return lines.stream().map(line -> "- " + line).collect(Collectors.joining("\n"));
    }
}
