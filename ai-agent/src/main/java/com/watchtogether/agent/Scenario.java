package com.watchtogether.agent;

import java.util.ArrayList;
import java.util.List;

/**
 * A test scenario designed by the language model. Members and movies are 1-based; member 1 is the host and
 * movie numbers point into the host's initial deck.
 */
record Scenario(String name, String goal, int members, List<Step> steps) {

    static final int MAX_MEMBERS = 4;
    static final int MOVIES = 5;
    private static final int MAX_STEPS = 20;

    enum Action {
        LIKE, PASS, UNDO, WATCH, JOIN, FILTER_OUT, GUEST_FILTER
    }

    record Step(Action action, int member, int movie) {

        String describe() {
            return switch (action) {
                case JOIN -> "JOIN";
                case GUEST_FILTER -> "GUEST_FILTER member " + member;
                case FILTER_OUT -> "FILTER_OUT movie " + movie;
                default -> action + " member " + member + " movie " + movie;
            };
        }
    }

    /** Reasons this scenario cannot be executed; empty when it can. */
    List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (members < 1 || members > MAX_MEMBERS) {
            problems.add("members must be 1-" + MAX_MEMBERS);
        }
        if (steps == null || steps.isEmpty() || steps.size() > MAX_STEPS) {
            problems.add("needs 1-" + MAX_STEPS + " steps");
            return problems;
        }
        int present = members;
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            if (step.action() == null) {
                problems.add("step " + (i + 1) + ": no action");
                continue;
            }
            String where = "step " + (i + 1) + " (" + step.action() + ")";
            if (step.action() == Action.JOIN) {
                present++;
                continue;
            }
            if (step.action() != Action.FILTER_OUT && (step.member() < 1 || step.member() > present)) {
                problems.add(where + ": there is no member " + step.member());
            }
            if (step.action() == Action.GUEST_FILTER) {
                if (step.member() == 1) {
                    problems.add(where + ": member 1 is the host, use a guest");
                }
            } else if (step.movie() < 1 || step.movie() > MOVIES) {
                problems.add(where + ": there is no movie " + step.movie());
            }
        }
        return problems;
    }
}
