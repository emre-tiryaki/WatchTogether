package com.watchtogether.agent;

import com.watchtogether.agent.AppClient.Membership;
import com.watchtogether.agent.AppClient.Movie;
import com.watchtogether.agent.AppClient.RoomView;
import com.watchtogether.agent.Scenario.Step;
import com.watchtogether.agent.ScenarioResult.Violation;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Plays a scenario against the running application and checks every member's view after each step. */
class ScenarioRunner {

    private static final int CONFLICT = 409;
    private static final int NO_CONTENT = 204;
    private static final int FORBIDDEN = 403;
    private static final int UNPROCESSABLE = 422;
    /** The application's lowest accepted runtime filter. */
    private static final int MIN_RUNTIME_LIMIT = 40;

    private final AppClient app;

    ScenarioRunner(AppClient app) {
        this.app = app;
    }

    ScenarioResult run(Scenario scenario) {
        Set<String> exercised = new TreeSet<>();
        List<Violation> violations = new ArrayList<>();
        String current = "setup";
        try {
            List<Membership> members = new ArrayList<>();
            members.add(app.createRoom("Member 1"));
            while (members.size() < scenario.members()) {
                join(members);
            }
            ExpectedRoom expected = new ExpectedRoom(app.view(members.getFirst()).deck(), members.size());
            if (expected.movies().size() < Scenario.MOVIES) {
                throw new AgentException("The catalog has fewer than " + Scenario.MOVIES + " movies");
            }

            for (int i = 0; i < scenario.steps().size() && violations.isEmpty(); i++) {
                Step step = scenario.steps().get(i);
                current = (i + 1) + ". " + step.describe();
                execute(step, members, expected, exercised);
                for (int member = 1; member <= members.size(); member++) {
                    RoomView view = app.view(members.get(member - 1));
                    violations.addAll(Oracle.check(expected, member, view, current));
                    recordVoteRules(expected, view, exercised);
                }
            }
        } catch (AppClient.UnexpectedStatus e) {
            violations.add(new Violation(current.contains("GUEST_FILTER") ? "R8" : "HTTP",
                    current, e.getMessage()));
        }
        return new ScenarioResult(scenario, exercised, violations);
    }

    private void execute(Step step, List<Membership> members, ExpectedRoom expected, Set<String> exercised) {
        Membership member = step.member() == 0 ? null : members.get(step.member() - 1);
        Movie movie = step.movie() == 0 ? null : expected.movies().get(step.movie() - 1);
        switch (step.action()) {
            case LIKE, PASS -> {
                boolean liked = step.action() == Scenario.Action.LIKE;
                if (expected.isWatched(movie.id())) {
                    app.vote(member, movie.id(), liked, CONFLICT);
                } else {
                    app.vote(member, movie.id(), liked, NO_CONTENT);
                    expected.voted(step.member(), movie.id(), liked);
                }
            }
            case UNDO -> {
                if (expected.isWatched(movie.id())) {
                    app.undo(member, movie.id(), CONFLICT);
                } else {
                    app.undo(member, movie.id(), NO_CONTENT);
                    if (expected.hasVoted(step.member(), movie.id())) {
                        exercised.add("R5");
                    }
                    expected.voteTakenBack(step.member(), movie.id());
                }
            }
            case WATCH -> {
                app.markWatched(member, movie.id());
                expected.watched(movie.id());
                exercised.add("R3");
            }
            case JOIN -> {
                if (expected.movies().stream().anyMatch(candidate -> expected.isMatch(candidate.id()))) {
                    exercised.add("R6");
                }
                join(members);
                expected.memberJoined();
            }
            case FILTER_OUT -> {
                int limit = Math.max(MIN_RUNTIME_LIMIT, Math.min(expected.maxRuntime(), movie.runtime() - 1));
                if (limitRuntime(members.getFirst(), limit)) {
                    expected.runtimeLimited(limit);
                    exercised.add("R4");
                }
            }
            case GUEST_FILTER -> {
                app.limitRuntime(member, 100, FORBIDDEN);
                exercised.add("R8");
            }
        }
    }

    /** The application rightly refuses filters that no movie in the catalog fits; the room then stays as it was. */
    private boolean limitRuntime(Membership host, int minutes) {
        try {
            app.limitRuntime(host, minutes, NO_CONTENT);
            return true;
        } catch (AppClient.UnexpectedStatus e) {
            if (e.status() == UNPROCESSABLE) {
                return false;
            }
            throw e;
        }
    }

    private void join(List<Membership> members) {
        members.add(app.join(members.getFirst().code(), "Member " + (members.size() + 1)));
    }

    private static void recordVoteRules(ExpectedRoom expected, RoomView view, Set<String> exercised) {
        for (Movie movie : expected.movies()) {
            if (expected.likes(movie.id()) > 0 && expected.passes(movie.id()) > 0) {
                exercised.add("R1");
            }
            if (expected.isMatch(movie.id())) {
                exercised.add("R2");
            }
        }
        if (view.results().stream().map(AppClient.Result::verdict).distinct().count() > 1) {
            exercised.add("R7");
        }
    }
}
