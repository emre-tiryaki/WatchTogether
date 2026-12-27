package com.watchtogether.agent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Lets the language model read the requirements, spot gaps in the existing tests and design scenarios. */
class ScenarioPlanner {

    record Gap(String requirement, String missingCase) {
    }

    private record Gaps(List<Gap> gaps) {
    }

    /** What has to happen in a room before a requirement can be observed at all. */
    private static final Map<String, String> PRECONDITIONS = Map.of(
            "R1", "one member LIKEs a movie and a different member PASSes the same movie",
            "R2", "every member of the room, one step per member, LIKEs the same movie",
            "R3", "a movie gets votes and is then marked with WATCH",
            "R4", "a movie gets votes and is then removed with FILTER_OUT",
            "R5", "a member votes on a movie and the same member then uses UNDO on the same movie",
            "R6", "every member, one step per member, LIKEs the same movie, and only then somebody JOINs",
            "R7", "every member LIKEs one movie, and only one member LIKEs a second movie",
            "R8", "a guest, which is member 2 or higher, uses GUEST_FILTER");

    private static final String SYSTEM = """
            You are a senior software test engineer. You design black-box test scenarios for WatchTogether, a web
            app where a group votes on movies to find one everybody wants to watch. Answer only with JSON.
            """;

    private static final String ACTIONS = """

            A scenario starts with a new room of `members` people (1-4). Member 1 is the host, members 2, 3 and 4
            are guests. Nobody has voted yet. Movies are numbered 1-5. Steps run in order. Actions:
            - LIKE: `member` likes `movie`
            - PASS: `member` passes `movie`
            - UNDO: `member` takes back the vote on `movie`
            - WATCH: `member` marks `movie` as watched by the group
            - JOIN: one more person joins and gets the next member number; member and movie are 0
            - FILTER_OUT: the host tightens the filters so that `movie` no longer fits; member is 1
            - GUEST_FILTER: guest `member` tries to change the filters; movie is 0

            Example, a room of 2 where both like movie 3 and member 2 changes their mind about movie 1:
            {"name":"Match with a changed mind","goal":"Both like movie 3, member 2 undoes movie 1","members":2,
             "steps":[{"action":"LIKE","member":1,"movie":3},{"action":"PASS","member":2,"movie":1},
             {"action":"LIKE","member":2,"movie":3},{"action":"UNDO","member":2,"movie":1}]}
            """;

    private static final String GAPS_SCHEMA = """
            {"type":"object","additionalProperties":false,"required":["gaps"],"properties":{
              "gaps":{"type":"array","maxItems":4,"items":{"type":"object","additionalProperties":false,
                "required":["requirement","missingCase"],"properties":{
                  "requirement":{"type":"string","enum":["R1","R2","R3","R4","R5","R6","R7","R8"]},
                  "missingCase":{"type":"string"}}}}}}
            """;

    private static final String SCENARIO_SCHEMA = """
            {"type":"object","additionalProperties":false,"required":["name","goal","members","steps"],"properties":{
              "name":{"type":"string"},
              "goal":{"type":"string"},
              "members":{"type":"integer","minimum":1,"maximum":4},
              "steps":{"type":"array","minItems":2,"maxItems":12,"items":{"type":"object",
                "additionalProperties":false,"required":["action","member","movie"],"properties":{
                  "action":{"type":"string",
                    "enum":["LIKE","PASS","UNDO","WATCH","JOIN","FILTER_OUT","GUEST_FILTER"]},
                  "member":{"type":"integer","minimum":0,"maximum":8},
                  "movie":{"type":"integer","minimum":0,"maximum":5}}}}}}
            """;

    private final LlmClient llm;
    private final String requirements;
    private final List<String> rejected = new ArrayList<>();
    private final Map<String, List<String>> feedback = new HashMap<>();

    ScenarioPlanner(LlmClient llm, String requirements) {
        this.llm = llm;
        this.requirements = requirements;
    }

    List<Gap> findGaps(List<String> existingTests) {
        return llm.ask(SYSTEM, """
                Requirements:
                %s
                Existing automated tests:
                %s

                List up to 4 concrete cases the requirements imply but no existing test covers.
                """.formatted(requirements, bullets(existingTests)), "gaps", GAPS_SCHEMA, Gaps.class).gaps();
    }

    /** Empty when the model's scenario cannot be executed; the reason is fed back on the next call. */
    Optional<Scenario> scenarioFor(String requirement) {
        List<String> earlier = feedback.getOrDefault(requirement, List.of());
        return design(requirement, """
                Requirements:
                %s
                Design one scenario that tests %s. It must contain this situation: %s.
                Add a few votes on other movies so that the scenario is less trivial. Use 3 to 10 steps.
                %s
                """.formatted(requirements, requirement, PRECONDITIONS.get(requirement),
                earlier.isEmpty() ? "" : "Your earlier attempts were wrong, do it differently:\n" + bullets(earlier)));
    }

    Optional<Scenario> exploratoryScenario(List<ScenarioResult> results) {
        return design("exploration", """
                Requirements:
                %s
                Already executed:
                %s

                Design one scenario that is clearly different from these and is likely to reveal a bug: 3 or 4
                members, conflicting votes on at least 3 movies, changed votes, and an unusual order of WATCH, JOIN,
                UNDO or FILTER_OUT. Use 8 to 12 steps.
                """.formatted(requirements, bullets(results.stream().map(ScenarioResult::summary).toList())));
    }

    /** Tells the planner that a valid scenario did not reach the situation it was designed for. */
    void missed(String requirement, ScenarioResult result) {
        feedback.computeIfAbsent(requirement, key -> new ArrayList<>())
                .add(result.steps() + " did not contain the situation");
    }

    List<String> rejected() {
        return rejected;
    }

    private Optional<Scenario> design(String topic, String task) {
        Scenario scenario = llm.ask(SYSTEM + ACTIONS, task, "scenario", SCENARIO_SCHEMA, Scenario.class);
        List<String> problems = scenario.problems();
        if (problems.isEmpty()) {
            return Optional.of(scenario);
        }
        String reason = scenario.name() + ": " + String.join("; ", problems);
        System.out.println("Rejected " + reason);
        rejected.add(reason);
        feedback.computeIfAbsent(topic, key -> new ArrayList<>()).add(reason);
        return Optional.empty();
    }

    private static String bullets(List<String> lines) {
        return lines.stream().map(line -> "- " + line).collect(Collectors.joining("\n"));
    }
}
