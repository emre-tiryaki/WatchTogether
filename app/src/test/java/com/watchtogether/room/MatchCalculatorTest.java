package com.watchtogether.room;

import com.watchtogether.domain.Choice;
import com.watchtogether.movie.Movie;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.watchtogether.domain.Choice.MAYBE;
import static com.watchtogether.domain.Choice.NO;
import static com.watchtogether.domain.Choice.WANT;
import static com.watchtogether.domain.Choice.WATCHED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MatchCalculatorTest {

    private static final int ACTION = 28;
    private static final int COMEDY = 35;
    private static final int DRAMA = 18;
    private static final MemberTaste NO_TASTE = new MemberTaste(Set.of(), Set.of(), Set.of());

    private final MatchCalculator calculator = new MatchCalculator();

    private static Movie movie(long id, Integer... genres) {
        return new Movie(id, "Movie " + id, "", null, 2000, List.of(genres), 7);
    }

    private static MemberTaste likesGenres(Integer... genres) {
        return new MemberTaste(Set.of(genres), Set.of(), Set.of());
    }

    private static Map<Long, MemberTaste> tastes(MemberTaste first, MemberTaste second) {
        return Map.of(1L, first, 2L, second);
    }

    /** The choices of one user, in deck order. */
    private static List<Vote> votes(List<Movie> deck, long user, Choice... choices) {
        List<Vote> votes = new ArrayList<>();
        for (int i = 0; i < choices.length; i++) {
            votes.add(new Vote(user, deck.get(i).id(), choices[i]));
        }
        return votes;
    }

    private static List<Vote> both(List<Vote> first, List<Vote> second) {
        List<Vote> all = new ArrayList<>(first);
        all.addAll(second);
        return all;
    }

    @Test
    void theMovieMostMembersWantWins() {
        List<Movie> deck = List.of(movie(10), movie(20), movie(30));
        var votes = both(votes(deck, 1, WANT, WANT, MAYBE), votes(deck, 2, MAYBE, WANT, MAYBE));

        assertThat(calculator.evaluate(deck, tastes(NO_TASTE, NO_TASTE), votes)).contains(new MatchResult(20, true));
    }

    @Test
    void theProfilesDecideBetweenMoviesEveryoneWants() {
        List<Movie> deck = List.of(movie(10, ACTION), movie(20, COMEDY));
        var votes = both(votes(deck, 1, WANT, WANT), votes(deck, 2, WANT, WANT));

        assertThat(calculator.evaluate(deck, tastes(NO_TASTE, likesGenres(COMEDY)), votes))
                .contains(new MatchResult(20, true));
    }

    @Test
    void aMovieLikedInTheProfileCountsAsAFullGenreMatch() {
        List<Movie> deck = List.of(movie(10, ACTION, DRAMA), movie(20));
        var votes = both(votes(deck, 1, MAYBE, MAYBE), votes(deck, 2, MAYBE, MAYBE));
        MemberTaste liked = new MemberTaste(Set.of(), Set.of(20L), Set.of());

        assertThat(calculator.evaluate(deck, tastes(likesGenres(ACTION), liked), votes))
                .contains(new MatchResult(20, true));
    }

    @Test
    void theLatestVotesShowTheTasteOfToday() {
        // Both want 10 and 20. Their other votes are against action and for comedy.
        List<Movie> deck = List.of(movie(10, ACTION), movie(20, COMEDY), movie(30, ACTION), movie(40, COMEDY));
        var votes = both(votes(deck, 1, WANT, WANT, NO, WANT), votes(deck, 2, WANT, WANT, NO, NO));

        assertThat(calculator.evaluate(deck, tastes(NO_TASTE, NO_TASTE), votes)).contains(new MatchResult(20, true));
    }

    @Test
    void watchedMoviesSayNothingAboutTheTaste() {
        List<Movie> deck = List.of(movie(10, ACTION), movie(20, COMEDY), movie(30, ACTION));
        var votes = both(votes(deck, 1, WANT, WANT, WATCHED), votes(deck, 2, WANT, WANT, WATCHED));

        assertThat(calculator.evaluate(deck, tastes(NO_TASTE, NO_TASTE), votes)).contains(new MatchResult(10, true));
    }

    @Test
    void anAcceptableMovieBeatsOneThatSomebodyRefusesOrHasSeen() {
        for (Choice blocker : List.of(NO, WATCHED)) {
            List<Movie> deck = List.of(movie(10, ACTION), movie(20, COMEDY));
            var votes = both(votes(deck, 1, WANT, MAYBE), votes(deck, 2, blocker, MAYBE));

            assertThat(calculator.evaluate(deck, tastes(likesGenres(ACTION), likesGenres(ACTION)), votes))
                    .as(blocker.name()).contains(new MatchResult(20, true));
        }
    }

    @Test
    void withoutAnAcceptableMovieTheFewestObjectionsWin() {
        List<Movie> deck = List.of(movie(10), movie(20));
        var votes = both(votes(deck, 1, NO, WANT), votes(deck, 2, WATCHED, NO));

        assertThat(calculator.evaluate(deck, tastes(NO_TASTE, NO_TASTE), votes)).contains(new MatchResult(20, false));
    }

    @Test
    void noResultWhenEveryoneObjectsToEveryMovie() {
        List<Movie> deck = List.of(movie(10), movie(20));
        var votes = both(votes(deck, 1, NO, WATCHED), votes(deck, 2, WATCHED, NO));

        assertThat(calculator.evaluate(deck, tastes(NO_TASTE, NO_TASTE), votes)).isEmpty();
    }

    @Test
    void tieIsBrokenByDeckOrder() {
        List<Movie> deck = List.of(movie(30), movie(10));
        var votes = both(votes(deck, 1, WANT, MAYBE), votes(deck, 2, MAYBE, WANT));

        assertThat(calculator.evaluate(deck, tastes(NO_TASTE, NO_TASTE), votes)).contains(new MatchResult(30, true));
    }

    @Test
    void ignoresVotesForMoviesOutsideTheDeck() {
        List<Movie> deck = List.of(movie(10));
        var votes = both(votes(deck, 1, NO), votes(deck, 2, NO));
        votes.add(new Vote(1, 99, WANT));

        assertThat(calculator.evaluate(deck, tastes(NO_TASTE, NO_TASTE), votes)).isEmpty();
    }

    @Test
    void rejectsRoomWithoutMembers() {
        List<Movie> deck = List.of(movie(10));

        assertThatThrownBy(() -> calculator.evaluate(deck, Map.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
