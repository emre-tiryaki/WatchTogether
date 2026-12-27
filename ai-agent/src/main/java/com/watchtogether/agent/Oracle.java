package com.watchtogether.agent;

import com.watchtogether.agent.AppClient.Movie;
import com.watchtogether.agent.AppClient.Result;
import com.watchtogether.agent.AppClient.RoomView;
import com.watchtogether.agent.ScenarioResult.Violation;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Decides whether the application behaved correctly. This is deliberately plain code: a language model may
 * invent failures or overlook real ones, so it designs the scenarios but never judges them.
 */
final class Oracle {

    private static final List<String> ORDER = List.of("MATCH", "NO_OBJECTION", "MAJORITY");

    private Oracle() {
    }

    /** Checks what one member sees against the expected state of the room. */
    static List<Violation> check(ExpectedRoom expected, int member, RoomView view, String step) {
        List<Violation> violations = new ArrayList<>();
        String viewer = "member " + member + " sees ";

        for (Result result : view.results()) {
            int id = result.movie().id();
            boolean shownAsMatch = result.verdict().equals("MATCH");
            if (shownAsMatch && expected.passes(id) > 0) {
                violations.add(new Violation("R1", step, viewer + title(result.movie()) + " as a match although "
                        + expected.passes(id) + " member(s) passed it"));
            } else if (shownAsMatch && !expected.isMatch(id)) {
                violations.add(new Violation("R2", step, viewer + title(result.movie())
                        + " as a match although not every member liked it"));
            }
            if (result.likes() != expected.likes(id) || result.passes() != expected.passes(id)) {
                violations.add(new Violation("R2", step, viewer + title(result.movie())
                        + " with %d likes and %d passes, expected %d and %d".formatted(
                        result.likes(), result.passes(), expected.likes(id), expected.passes(id))));
            }
        }

        for (Movie movie : Stream.concat(
                view.deck().stream(), view.results().stream().map(Result::movie)).toList()) {
            if (expected.isWatched(movie.id())) {
                violations.add(new Violation("R3", step, viewer + title(movie) + " although it was watched"));
            }
            if (!expected.fitsFilter(movie)) {
                violations.add(new Violation("R4", step, viewer + title(movie) + " (" + movie.runtime()
                        + " min) although the limit is " + expected.maxRuntime() + " min"));
            }
        }

        var deckIds = view.deck().stream().map(Movie::id).collect(Collectors.toSet());
        var matchIds = view.results().stream().filter(result -> result.verdict().equals("MATCH"))
                .map(result -> result.movie().id()).collect(Collectors.toSet());
        for (Movie movie : expected.movies()) {
            if (expected.isWatched(movie.id()) || !expected.fitsFilter(movie)) {
                continue;
            }
            boolean voted = expected.hasVoted(member, movie.id());
            if (voted == deckIds.contains(movie.id())) {
                violations.add(new Violation("R5", step, title(movie) + (voted
                        ? " is still in the deck of member " + member + ", who voted on it"
                        : " is missing from the deck of member " + member + ", who has no vote on it")));
            }
            if (expected.isMatch(movie.id()) && !matchIds.contains(movie.id())) {
                violations.add(new Violation("R2", step, viewer + "no match for " + title(movie)
                        + " although every member liked it"));
            }
        }

        List<Integer> ranks = view.results().stream().map(result -> ORDER.indexOf(result.verdict())).toList();
        if (!ranks.equals(ranks.stream().sorted().toList())) {
            violations.add(new Violation("R7", step, viewer + "results in the order "
                    + view.results().stream().map(Result::verdict).toList()));
        }
        return violations;
    }

    private static String title(Movie movie) {
        return "\"" + movie.title() + "\"";
    }
}
