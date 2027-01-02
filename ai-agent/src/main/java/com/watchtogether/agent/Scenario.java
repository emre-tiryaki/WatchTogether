package com.watchtogether.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

/**
 * A test scenario designed by the language model. Members and movies are 1-based; member 1 creates the room and is
 * its first host. Joining members get the next number. Movie numbers point into the deck the room has after its start.
 */
record Scenario(String name, String goal, int members, List<Step> steps) {

    static final int MAX_MEMBERS = 6;
    static final int MOVIES = 5;
    static final int MAX_STEPS = 20;

    enum Action {
        START, JOIN, WANT, MAYBE, WATCHED, NO, VOTE_REST, LEAVE, REMOVE, GUEST_REMOVE;

        boolean isVote() {
            return this == WANT || this == MAYBE || this == WATCHED || this == NO;
        }

        /** The requirement that is broken when the application answers this action with an unexpected status. */
        String rule() {
            return switch (this) {
                case START -> "R1";
                case JOIN -> "R2";
                case WANT, MAYBE, WATCHED, NO, VOTE_REST -> "R4";
                case LEAVE, REMOVE, GUEST_REMOVE -> "R8";
            };
        }
    }

    /** @param member 0 means everybody for VOTE_REST; ignored for JOIN */
    record Step(Action action, int member, int movie) {

        String describe() {
            if (action == Action.JOIN) {
                return "JOIN";
            }
            if (action == Action.VOTE_REST && member == 0) {
                return "VOTE_REST everybody";
            }
            return action + " member " + member + (action.isVote() ? " movie " + movie : "");
        }
    }

    /** Reasons this scenario cannot be executed; empty when it can. */
    List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (members < 1 || members > MAX_MEMBERS) {
            problems.add("members must be 1-" + MAX_MEMBERS);
            return problems;
        }
        if (steps == null || steps.isEmpty() || steps.size() > MAX_STEPS) {
            problems.add("needs 1-" + MAX_STEPS + " steps");
            return problems;
        }
        // A dry run without the application. It knows who is in the room and how far the voting is at every step.
        RoomModel room = new RoomModel(members);
        room.dealt(LongStream.rangeClosed(1, MOVIES).boxed().toList());
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            if (step == null || step.action() == null) {
                problems.add("step " + (i + 1) + ": no action");
                continue;
            }
            int number = i + 1;
            room.problem(step).ifPresentOrElse(
                    problem -> problems.add("step " + number + " (" + step.action() + "): " + problem),
                    () -> room.apply(step));
        }
        return problems;
    }
}
