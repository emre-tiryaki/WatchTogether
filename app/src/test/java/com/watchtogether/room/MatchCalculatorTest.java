package com.watchtogether.room;

import com.watchtogether.domain.Choice;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MatchCalculatorTest {

    private static final List<Long> DECK = List.of(10L, 20L, 30L);

    private final MatchCalculator calculator = new MatchCalculator();

    private static Vote like(long user, long movie) {
        return new Vote(user, movie, Choice.WANT);
    }

    private static Vote pass(long user, long movie) {
        return new Vote(user, movie, Choice.NO);
    }

    @Test
    void noResultWithoutVotes() {
        assertThat(calculator.evaluate(DECK, List.of(), 2, false)).isEmpty();
    }

    @Test
    void unanimousMatchAsSoonAsEveryMemberLikesAMovie() {
        var result = calculator.evaluate(DECK, List.of(like(1, 20), like(2, 20)), 2, false);

        assertThat(result).contains(new MatchResult(20, 2, true));
    }

    @Test
    void firstUnanimousMovieInDeckOrderWins() {
        var votes = List.of(like(1, 30), like(2, 30), like(1, 10), like(2, 10));

        assertThat(calculator.evaluate(DECK, votes, 2, false)).contains(new MatchResult(10, 2, true));
    }

    @Test
    void partialLikesDoNotMatchWhileVotingIsOpen() {
        var votes = List.of(like(1, 10), pass(2, 10), like(1, 20));

        assertThat(calculator.evaluate(DECK, votes, 2, false)).isEmpty();
    }

    @Test
    void mostLikedMovieWinsWhenEveryoneFinished() {
        var votes = List.of(
                like(1, 10), pass(2, 10), pass(3, 10),
                like(1, 20), like(2, 20), pass(3, 20),
                pass(1, 30), pass(2, 30), pass(3, 30));

        assertThat(calculator.evaluate(DECK, votes, 3, true)).contains(new MatchResult(20, 2, false));
    }

    @Test
    void tieIsBrokenByDeckOrder() {
        var votes = List.of(pass(1, 10), like(2, 10), like(1, 30), pass(2, 30), pass(1, 20), pass(2, 20));

        assertThat(calculator.evaluate(DECK, votes, 2, true)).contains(new MatchResult(10, 1, false));
    }

    @Test
    void noResultWhenEveryoneFinishedWithoutAnyLike() {
        var votes = List.of(pass(1, 10), pass(1, 20), pass(1, 30), pass(2, 10), pass(2, 20), pass(2, 30));

        assertThat(calculator.evaluate(DECK, votes, 2, true)).isEmpty();
    }

    @Test
    void ignoresVotesForMoviesOutsideTheDeck() {
        var votes = List.of(like(1, 99), like(2, 99));

        assertThat(calculator.evaluate(DECK, votes, 2, true)).isEmpty();
    }

    @Test
    void countsEachUserOnlyOncePerMovie() {
        var votes = List.of(like(1, 10), like(1, 10));

        assertThat(calculator.evaluate(DECK, votes, 2, false)).isEmpty();
    }

    @Test
    void singleMemberMatchesOnFirstLike() {
        assertThat(calculator.evaluate(DECK, List.of(pass(1, 10), like(1, 20)), 1, false))
                .contains(new MatchResult(20, 1, true));
    }

    @Test
    void rejectsRoomWithoutMembers() {
        assertThatThrownBy(() -> calculator.evaluate(DECK, List.of(), 0, false))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
