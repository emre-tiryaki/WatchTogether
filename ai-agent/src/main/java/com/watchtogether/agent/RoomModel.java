package com.watchtogether.agent;

import com.watchtogether.agent.Scenario.Action;
import com.watchtogether.agent.Scenario.Step;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The agent's own record of what has to be true in a room, kept independently of the application. Members are
 * numbers in the order they joined; movies are the ids of the application, in the order the scenario numbers them.
 */
class RoomModel {

    enum Status {
        LOBBY, SWIPING, FINISHED
    }

    enum Choice {
        WANT, MAYBE, WATCHED, NO;

        boolean isObjection() {
            return this == WATCHED || this == NO;
        }
    }

    /** What a step has to do. Nothing changes in the room when {@code status} is an error. */
    record Outcome(int status, Set<String> exercised) {

        boolean refused() {
            return status >= 400;
        }
    }

    private static final int OK = 200;
    private static final int NO_CONTENT = 204;
    private static final int FORBIDDEN = 403;
    private static final int CONFLICT = 409;

    /** The votes of each current member, in the order they joined. */
    private final Map<Integer, Map<Long, Choice>> votes = new LinkedHashMap<>();
    private List<Long> movies = List.of();
    private Status status = Status.LOBBY;
    private int host = 1;
    private int lastNumber;

    RoomModel(int members) {
        while (lastNumber < members) {
            votes.put(++lastNumber, new HashMap<>());
        }
    }

    /** Why a step makes no sense now, for example because its member has left. Empty when it can be executed. */
    Optional<String> problem(Step step) {
        Action action = step.action();
        if (action == Action.JOIN) {
            return problemIf(status == Status.LOBBY && lastNumber >= Scenario.MAX_MEMBERS, "too many members");
        }
        if (action == Action.VOTE_REST) {
            if (status != Status.SWIPING) {
                return Optional.of("nobody can vote now, VOTE_REST needs a started and unfinished room");
            }
            if (step.member() == 0) {
                return Optional.empty();
            }
        }
        if (!votes.containsKey(step.member())) {
            return Optional.of("there is no member " + step.member() + " in the room");
        }
        return switch (action) {
            case WANT, MAYBE, WATCHED, NO -> problemIf(step.movie() < 1 || step.movie() > Scenario.MOVIES,
                    "there is no movie " + step.movie());
            case REMOVE -> problemIf(step.member() == host, "member " + host + " is the host, use LEAVE");
            case GUEST_REMOVE -> problemIf(step.member() == host, "member " + host + " is the host, use a guest");
            case LEAVE -> problemIf(votes.size() == 1, "the last member must stay");
            default -> Optional.empty();
        };
    }

    private static Optional<String> problemIf(boolean wrong, String problem) {
        return wrong ? Optional.of(problem) : Optional.empty();
    }

    /** Applies a step that has no problem. Movies must be dealt first when the room has started. */
    Outcome apply(Step step) {
        return switch (step.action()) {
            case START -> start(step.member());
            case JOIN -> join();
            case WANT, MAYBE, WATCHED, NO ->
                    vote(step.member(), movieId(step.movie()), Choice.valueOf(step.action().name()));
            case VOTE_REST -> voteRest(step.member());
            case LEAVE, REMOVE -> leave(step.member());
            case GUEST_REMOVE -> new Outcome(FORBIDDEN, Set.of("R8"));
        };
    }

    private Outcome start(int member) {
        if (member != host) {
            return new Outcome(FORBIDDEN, Set.of("R1"));
        }
        if (status != Status.LOBBY || votes.size() < 2) {
            return new Outcome(CONFLICT, Set.of("R1"));
        }
        status = Status.SWIPING;
        return new Outcome(OK, Set.of());
    }

    private Outcome join() {
        if (status != Status.LOBBY) {
            return new Outcome(CONFLICT, Set.of("R2"));
        }
        votes.put(++lastNumber, new HashMap<>());
        return new Outcome(OK, Set.of());
    }

    private Outcome voteRest(int member) {
        Set<String> exercised = new TreeSet<>();
        for (int voter : member == 0 ? members() : List.of(member)) {
            for (long movie : remaining(voter)) {
                exercised.addAll(vote(voter, movie, Choice.NO).exercised());
            }
        }
        return new Outcome(OK, exercised);
    }

    private Outcome leave(int member) {
        if (status == Status.FINISHED) {
            return new Outcome(CONFLICT, Set.of()); // Too little to call R8 tested.
        }
        votes.remove(member);
        if (member == host) {
            host = members().get(0);
        }
        Set<String> exercised = new TreeSet<>(Set.of("R8"));
        exercised.addAll(finishIfComplete());
        return new Outcome(NO_CONTENT, exercised);
    }

    /** The movies of the room, known once it has started. */
    void dealt(List<Long> movieIds) {
        movies = List.copyOf(movieIds);
    }

    /** Before the start there are no movies. Any id will do, because the vote has to be refused. */
    long movieId(int number) {
        return movies.isEmpty() ? number : movies.get(number - 1);
    }

    /** One vote on one movie, for the steps that stand for several requests. */
    Outcome vote(int member, long movieId, Choice choice) {
        if (status != Status.SWIPING || votes.get(member).containsKey(movieId)) {
            return new Outcome(CONFLICT, Set.of("R4"));
        }
        votes.get(member).put(movieId, choice);
        Set<String> exercised = new TreeSet<>(Set.of("R3"));
        exercised.addAll(finishIfComplete());
        return new Outcome(OK, exercised);
    }

    private Set<String> finishIfComplete() {
        if (status != Status.SWIPING || !members().stream().allMatch(member -> remaining(member).isEmpty())) {
            return Set.of();
        }
        status = Status.FINISHED;
        Set<String> exercised = new TreeSet<>(Set.of("R5"));
        if (new TreeSet<>(objections().values()).size() > 1 || everybodyObjects()) {
            exercised.add("R6");
        }
        if (!everybodyObjects()) {
            exercised.add("R7");
        }
        return exercised;
    }

    Status status() {
        return status;
    }

    int host() {
        return host;
    }

    /** In the order they joined. */
    List<Integer> members() {
        return List.copyOf(votes.keySet());
    }

    List<Long> movies() {
        return movies;
    }

    Set<Long> remaining(int member) {
        return movies.stream().filter(movie -> !votes.get(member).containsKey(movie))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    int votes(int member) {
        return votes.get(member).size();
    }

    /** Current members that said NO or WATCHED, by movie. */
    Map<Long, Integer> objections() {
        return movies.stream().collect(Collectors.toMap(movie -> movie, movie -> (int) votes.values().stream()
                .map(choices -> choices.get(movie)).filter(choice -> choice != null && choice.isObjection()).count()));
    }

    int fewestObjections() {
        return objections().values().stream().mapToInt(Integer::intValue).min().orElse(0);
    }

    /** True when there is no movie that at least one member accepts. */
    boolean everybodyObjects() {
        return fewestObjections() == votes.size();
    }
}
