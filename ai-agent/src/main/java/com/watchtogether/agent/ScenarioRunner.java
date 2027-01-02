package com.watchtogether.agent;

import com.watchtogether.agent.AppClient.RoomView;
import com.watchtogether.agent.RoomModel.Choice;
import com.watchtogether.agent.RoomModel.Outcome;
import com.watchtogether.agent.RoomModel.Status;
import com.watchtogether.agent.Scenario.Action;
import com.watchtogether.agent.Scenario.Step;
import com.watchtogether.agent.ScenarioResult.Violation;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Plays scenarios against the running application and checks every member's view after each step. */
class ScenarioRunner {

    private final URI appUrl;

    ScenarioRunner(URI appUrl) {
        this.appUrl = appUrl;
    }

    ScenarioResult run(Scenario scenario) {
        Run run = new Run(scenario.members());
        String current = "setup";
        try {
            run.openRoom(scenario.members());
            for (int i = 0; i < scenario.steps().size() && run.violations.isEmpty(); i++) {
                Step step = scenario.steps().get(i);
                current = (i + 1) + ". " + step.describe();
                run.execute(step, current);
                if (run.violations.isEmpty()) {
                    run.checkViews(current);
                }
            }
        } catch (AppClient.UnexpectedStatus e) {
            run.violations.add(new Violation("HTTP", current, e.getMessage()));
        }
        return new ScenarioResult(scenario, run.exercised, run.violations);
    }

    /** One room with its users. */
    private class Run {

        private final Map<Integer, AppClient> clients = new HashMap<>();
        private final Map<Integer, String> names = new HashMap<>();
        private final Set<String> exercised = new TreeSet<>();
        private final List<Violation> violations = new ArrayList<>();
        private final RoomModel expected;
        private String room;

        Run(int members) {
            expected = new RoomModel(members);
        }

        void openRoom(int members) {
            room = addClient(1).createRoom();
            for (int member = 2; member <= members; member++) {
                expect(200, addClient(member).join(room), "R2", "setup");
            }
        }

        private AppClient addClient(int member) {
            AppClient client = AppClient.register(appUrl);
            clients.put(member, client);
            names.put(member, client.username());
            return client;
        }

        void execute(Step step, String current) {
            if (step.action() == Action.VOTE_REST) {
                voteRest(step.member(), current);
                return;
            }
            AppClient client = clients.get(step.member());
            int hostBefore = expected.host();
            long movie = step.action().isVote() ? expected.movieId(step.movie()) : 0;
            Outcome outcome = expected.apply(step);
            int status = switch (step.action()) {
                case START -> client.start(room);
                case JOIN -> join(outcome);
                case WANT, MAYBE, WATCHED, NO -> client.vote(room, movie, Choice.valueOf(step.action().name()));
                case LEAVE -> client.removeMember(room, client.username());
                case REMOVE -> clients.get(hostBefore).removeMember(room, client.username());
                case GUEST_REMOVE -> client.removeMember(room, names.get(hostBefore));
                case VOTE_REST -> throw new IllegalStateException("handled above");
            };
            if (expect(outcome.status(), status, step.action().rule(), current)) {
                exercised.addAll(outcome.exercised());
                if (step.action() == Action.START && !outcome.refused()) {
                    deal();
                }
            }
        }

        /** Somebody who is refused stays a stranger and gets no member number. */
        private int join(Outcome outcome) {
            if (outcome.refused()) {
                return AppClient.register(appUrl).join(room);
            }
            List<Integer> members = expected.members();
            return addClient(members.get(members.size() - 1)).join(room);
        }

        private void deal() {
            Set<Long> deck = clients.get(expected.host()).deck(room);
            if (deck.size() < Scenario.MOVIES) {
                throw new AgentException("The room has fewer than " + Scenario.MOVIES + " movies");
            }
            expected.dealt(deck.stream().sorted().toList());
        }

        private void voteRest(int member, String current) {
            for (int voter : member == 0 ? expected.members() : List.of(member)) {
                for (long movie : expected.remaining(voter)) {
                    Outcome outcome = expected.vote(voter, movie, Choice.NO);
                    if (!expect(outcome.status(), clients.get(voter).vote(room, movie, Choice.NO), "R4", current)) {
                        return;
                    }
                    exercised.addAll(outcome.exercised());
                }
            }
        }

        private boolean expect(int expectedStatus, int status, String rule, String current) {
            if (status == expectedStatus) {
                return true;
            }
            violations.add(new Violation(rule, current,
                    "the application answered " + status + " instead of " + expectedStatus));
            return false;
        }

        void checkViews(String current) {
            for (int member : expected.members()) {
                AppClient client = clients.get(member);
                RoomView view = client.view(room);
                // A room that has not started has no deck. A wrong status is reported from the view.
                boolean hasDeck = expected.status() != Status.LOBBY && !view.status().equals("LOBBY");
                violations.addAll(Oracle.check(expected, names, member, view,
                        hasDeck ? client.deck(room) : null, current));
            }
        }
    }
}
