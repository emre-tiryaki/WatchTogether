package com.watchtogether.agent;

import com.watchtogether.agent.AppClient.Member;
import com.watchtogether.agent.AppClient.RoomView;
import com.watchtogether.agent.RoomModel.Status;
import com.watchtogether.agent.ScenarioResult.Violation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Decides whether the application behaved correctly. This is deliberately plain code: a language model may
 * invent failures or overlook real ones, so it designs the scenarios but never judges them.
 */
final class Oracle {

    private final RoomModel expected;
    private final Map<Integer, String> names;
    private final String viewer;
    private final String step;
    private final List<Violation> violations = new ArrayList<>();

    private Oracle(RoomModel expected, Map<Integer, String> names, int member, String step) {
        this.expected = expected;
        this.names = names;
        this.viewer = "member " + member + " sees ";
        this.step = step;
    }

    /**
     * Checks what one member sees against the expected state of the room.
     *
     * @param names usernames by member number
     * @param deck  null while the room is in the lobby, because there is none yet
     */
    static List<Violation> check(RoomModel expected, Map<Integer, String> names, int member, RoomView view,
            Set<Long> deck, String step) {
        Oracle oracle = new Oracle(expected, names, member, step);
        oracle.checkStatus(view);
        oracle.checkMembers(view);
        if (deck != null && !deck.equals(expected.remaining(member))) {
            oracle.report("R3", "a deck with the movies " + deck + ", expected " + expected.remaining(member));
        }
        if (expected.status() == Status.FINISHED && view.status().equals("FINISHED")) {
            oracle.checkResult(view);
        }
        return oracle.violations;
    }

    private void report(String rule, String detail) {
        violations.add(new Violation(rule, step, viewer + detail));
    }

    private void checkStatus(RoomView view) {
        if (!view.status().equals(expected.status().name())) {
            boolean aboutTheEnd = expected.status() == Status.FINISHED || view.status().equals("FINISHED");
            report(aboutTheEnd ? "R5" : "R1", "the status " + view.status() + ", expected " + expected.status());
        }
    }

    private void checkMembers(RoomView view) {
        if (!view.host().equals(names.get(expected.host()))) {
            report("R8", view.host() + " as host, expected " + names.get(expected.host()));
        }
        List<String> present = expected.members().stream().map(names::get).toList();
        List<String> shown = view.members().stream().map(Member::username).toList();
        if (!shown.equals(present)) {
            report("R8", "the members " + shown + ", expected " + present);
            return;
        }
        for (int i = 0; i < present.size(); i++) {
            int votes = expected.votes(expected.members().get(i));
            if (view.members().get(i).swipes() != votes) {
                report("R4", view.members().get(i).swipes() + " votes of " + present.get(i) + ", expected " + votes);
            }
        }
    }

    private void checkResult(RoomView view) {
        Integer objections = view.result() == null ? null : expected.objections().get(view.result().id());
        if (view.result() == null) {
            if (!expected.everybodyObjects()) {
                report("R6", "no chosen movie although one has only " + expected.fewestObjections() + " objections");
            }
        } else if (objections == null) {
            report("R6", "the chosen movie " + view.result() + ", which is not in the room");
        } else if (expected.everybodyObjects()) {
            report("R6", "the chosen movie " + view.result() + " although everybody objects to every movie");
        } else {
            if (objections != expected.fewestObjections()) {
                report("R6", "the chosen movie " + view.result() + " with " + objections + " objections, another has "
                        + expected.fewestObjections());
            }
            if (view.unanimous() != (objections == 0)) {
                report("R7", "unanimous=" + view.unanimous() + " for a movie with " + objections + " objections");
            }
        }
    }
}
