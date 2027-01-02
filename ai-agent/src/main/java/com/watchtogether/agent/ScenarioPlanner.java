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
            "R1", "a guest (member 2 or higher) uses START and is refused, then member 1 uses START",
            "R2", "member 1 uses START and somebody JOINs after that",
            "R3", "member 1 uses START and then several members vote on different movies",
            "R4", "after START a member votes on a movie and later votes on the same movie again",
            "R5", "after START everybody votes on some movies and VOTE_REST with member 0 ends the voting",
            "R6", "after START the members disagree: one movie gets WANT from everybody, another gets WANT from one"
                    + " member and NO from the others, and then VOTE_REST with member 0 ends the voting",
            "R7", "after START every movie gets a NO or WATCHED from at least one member, one movie gets a WANT from"
                    + " another member, and then VOTE_REST with member 0 ends the voting",
            "R8", "after START member 1, the host, votes and then uses LEAVE, and the others go on voting");

    private static final String SYSTEM = """
            You are a senior software test engineer. You design black-box test scenarios for WatchTogether, a web
            app where a group votes on movies to pick one to watch. Answer only with JSON.
            """;

    private static final String ACTIONS = """

            A scenario starts with a new room of `members` people (1-4) who wait for the start. Member 1 is the
            host, the others are guests. Movies are numbered 1-5. Steps run in order. Actions:
            - START: `member` starts the voting; movie is 0. Votes only count after the host did this.
            - WANT, MAYBE, WATCHED, NO: `member` votes on `movie`
            - VOTE_REST: `member` votes NO on all movies they have not voted on; member 0 means everybody. Movie is 0.
              The voting ends when everybody has voted on everything, so this is the only way to reach a result.
            - JOIN: one more person joins and gets the next member number; member and movie are 0
            - LEAVE: `member` leaves the room; movie is 0. They cannot act any more.
            - REMOVE: the host removes the guest `member`; movie is 0. They cannot act any more.
            - GUEST_REMOVE: the guest `member` tries to remove the host; movie is 0

            Example, a room of 2 where both accept movie 3 and the voting ends:
            {"name":"Agreement on movie 3","goal":"Movie 3 is chosen unanimously","members":2,
             "steps":[{"action":"START","member":1,"movie":0},{"action":"WANT","member":1,"movie":3},
             {"action":"MAYBE","member":2,"movie":3},{"action":"VOTE_REST","member":0,"movie":0}]}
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
                    "enum":["START","JOIN","WANT","MAYBE","WATCHED","NO","VOTE_REST","LEAVE","REMOVE","GUEST_REMOVE"]},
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
                members, START, conflicting votes on at least 3 movies, repeated votes, somebody who uses LEAVE or is
                removed in the middle of the voting, and VOTE_REST at the end. Use 8 to 12 steps.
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
