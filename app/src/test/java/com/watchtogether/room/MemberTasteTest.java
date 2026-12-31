package com.watchtogether.room;

import com.watchtogether.domain.Choice;
import com.watchtogether.domain.Swipe;
import com.watchtogether.domain.User;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

class MemberTasteTest {

    private static final int ACTION = 28;
    private static final int COMEDY = 35;

    private final User alice = new User("alice", "hash");

    private static Swipe vote(long movie, Choice choice, Integer... genres) {
        return new Swipe(1L, 1L, movie, choice, List.of(genres));
    }

    private static List<Swipe> votes(int count, Choice choice, Integer... genres) {
        return LongStream.rangeClosed(1, count).mapToObj(id -> vote(id, choice, genres)).toList();
    }

    private double learned(List<Swipe> history, int genre) {
        return MemberTaste.of(alice, history).learned().getOrDefault(genre, 0.0);
    }

    @Test
    void keepsTheProfile() {
        alice.updateTaste(Set.of(ACTION), Set.of(1L), Set.of(2L));

        assertThat(MemberTaste.of(alice, List.of())).isEqualTo(new MemberTaste(Set.of(ACTION), Set.of(1L), Set.of(2L)));
    }

    @Test
    void wantedGenresArePositiveAndRefusedOnesNegative() {
        List<Swipe> history = List.of(vote(1, Choice.WANT, ACTION), vote(2, Choice.NO, COMEDY));

        assertThat(learned(history, ACTION)).isPositive();
        assertThat(learned(history, COMEDY)).isNegative();
    }

    @Test
    void moreVotesCountMoreButStayWithinOne() {
        assertThat(learned(votes(20, Choice.WANT, ACTION), ACTION))
                .isGreaterThan(learned(votes(1, Choice.WANT, ACTION), ACTION)).isLessThan(1);
        assertThat(learned(votes(20, Choice.NO, ACTION), ACTION)).isGreaterThan(-1);
    }

    @Test
    void maybeCountsLessThanWant() {
        assertThat(learned(votes(3, Choice.MAYBE, ACTION), ACTION)).isPositive()
                .isLessThan(learned(votes(3, Choice.WANT, ACTION), ACTION));
    }

    @Test
    void aWatchedMovieSaysNothingAboutItsGenres() {
        assertThat(MemberTaste.of(alice, votes(5, Choice.WATCHED, ACTION)).learned()).isEmpty();
    }

    @Test
    void remembersWhatWasVotedAndRefused() {
        MemberTaste taste = MemberTaste.of(alice,
                List.of(vote(1, Choice.WANT), vote(2, Choice.NO), vote(3, Choice.MAYBE)));

        assertThat(taste.voted()).containsExactlyInAnyOrder(1L, 2L, 3L);
        assertThat(taste.refused()).containsExactly(2L);
    }

    @Test
    void theLatestVoteForAMovieDecidesWhetherItIsRefused() {
        assertThat(MemberTaste.of(alice, List.of(vote(1, Choice.WANT), vote(1, Choice.NO))).refused()).isEmpty();
    }
}
