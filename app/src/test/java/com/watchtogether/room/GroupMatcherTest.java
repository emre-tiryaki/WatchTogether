package com.watchtogether.room;

import static com.watchtogether.TestMovies.COMEDY;
import static com.watchtogether.TestMovies.HORROR;
import static com.watchtogether.TestMovies.movie;
import static org.assertj.core.api.Assertions.assertThat;

import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieFilters;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GroupMatcherTest {

    private static final long ALI = 1;
    private static final long BANU = 2;
    private static final long CEM = 3;

    @Test
    @DisplayName("A movie someone passed is never a match")
    void passPreventsMatch() {
        var matcher = matcher(3, List.of(unwatched(1, COMEDY)), like(ALI, 1), like(BANU, 1), pass(CEM, 1));

        assertThat(matcher.results()).extracting(GroupMatcher.Result::verdict).containsExactly(Verdict.MAJORITY);
    }

    @Test
    @DisplayName("Results are ordered match, no objection, majority")
    void ordersByVerdict() {
        var matcher = matcher(3,
                List.of(unwatched(1, COMEDY), unwatched(2, COMEDY), unwatched(3, COMEDY), unwatched(4, COMEDY)),
                like(ALI, 1), like(BANU, 1), pass(CEM, 1),
                like(ALI, 2),
                like(ALI, 3), like(BANU, 3), like(CEM, 3),
                pass(ALI, 4));

        assertThat(matcher.results()).extracting(result -> result.movie().id()).containsExactly(3, 2, 1);
    }

    @Test
    @DisplayName("Equal votes are separated by the group's genre taste")
    void tasteBreaksTies() {
        var matcher = matcher(2,
                List.of(unwatched(1, HORROR), unwatched(2, COMEDY), unwatched(3, HORROR), watched(4, COMEDY)),
                like(ALI, 1), like(ALI, 2),
                pass(BANU, 3),
                like(BANU, 4));

        assertThat(matcher.results()).extracting(result -> result.movie().id()).containsExactly(2, 1);
    }

    @Test
    @DisplayName("Complete ties fall back to the movie id so the order is stable")
    void stableOrder() {
        var matcher = matcher(2, List.of(unwatched(9, COMEDY), unwatched(5, COMEDY)), like(ALI, 9), like(ALI, 5));

        assertThat(matcher.results()).extracting(result -> result.movie().id()).containsExactly(5, 9);
    }

    @Test
    @DisplayName("Watched movies leave both the deck and the results")
    void hidesWatched() {
        var matcher = matcher(2, List.of(watched(1, COMEDY)), like(ALI, 1), like(BANU, 1));

        assertThat(matcher.results()).isEmpty();
        assertThat(matcher.deckFor(CEM)).isEmpty();
    }

    @Test
    @DisplayName("Movies outside the filters leave both the deck and the results")
    void hidesFilteredOut() {
        var filters = new MovieFilters(Set.of(HORROR), null, null, null, null);
        var matcher = new GroupMatcher(2, filters, List.of(unwatched(1, COMEDY), unwatched(2, HORROR)),
                List.of(like(ALI, 1), like(BANU, 1)));

        assertThat(matcher.results()).isEmpty();
        assertThat(matcher.deckFor(ALI)).extracting(Movie::id).containsExactly(2);
    }

    @Test
    @DisplayName("The deck skips the member's own votes and puts likely matches first, passed movies last")
    void deckOrder() {
        var matcher = matcher(3,
                List.of(unwatched(1, COMEDY), unwatched(2, HORROR), unwatched(3, HORROR), unwatched(4, HORROR)),
                like(ALI, 1), pass(BANU, 2), like(BANU, 4));

        assertThat(matcher.deckFor(ALI)).extracting(Movie::id).containsExactly(4, 3, 2);
    }

    private static GroupMatcher matcher(int members, List<RoomMovie> movies, Vote... votes) {
        return new GroupMatcher(members, MovieFilters.NONE, movies, List.of(votes));
    }

    private static RoomMovie unwatched(int id, int genre) {
        return new RoomMovie(movie(id, genre), false);
    }

    private static RoomMovie watched(int id, int genre) {
        return new RoomMovie(movie(id, genre), true);
    }

    private static Vote like(long member, int movie) {
        return new Vote(member, movie, true);
    }

    private static Vote pass(long member, int movie) {
        return new Vote(member, movie, false);
    }
}
