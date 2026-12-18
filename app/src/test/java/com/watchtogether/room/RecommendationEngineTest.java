package com.watchtogether.room;

import com.watchtogether.movie.Movie;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class RecommendationEngineTest {

    private static final int ACTION = 28;
    private static final int COMEDY = 35;
    private static final int DRAMA = 18;

    private final RecommendationEngine engine = new RecommendationEngine();

    private static Movie movie(long id, double rating, Integer... genres) {
        return new Movie(id, "Movie " + id, "", null, 2020, List.of(genres), rating);
    }

    private static MemberTaste likes(Integer... genres) {
        return new MemberTaste(Set.of(genres), Set.of(), Set.of());
    }

    private static List<Long> ids(List<Movie> movies) {
        return movies.stream().map(Movie::id).toList();
    }

    @Test
    void scoreCountsGenreOverlapOfEveryMember() {
        Movie m = movie(1, 0, ACTION, COMEDY);
        List<MemberTaste> tastes = List.of(likes(ACTION), likes(ACTION, COMEDY), likes(DRAMA));

        // (1 + 2 + 0) overlaps * GENRE_WEIGHT
        assertThat(engine.score(m, tastes)).isCloseTo(6.0, within(1e-9));
    }

    @Test
    void scoreAddsLikedWeightPerMemberWhoLikesTheMovie() {
        Movie m = movie(7, 0);
        List<MemberTaste> tastes = List.of(
                new MemberTaste(Set.of(), Set.of(7L), Set.of()),
                new MemberTaste(Set.of(), Set.of(7L), Set.of()),
                new MemberTaste(Set.of(), Set.of(), Set.of()));

        assertThat(engine.score(m, tastes)).isCloseTo(2.0 * RecommendationEngine.LIKED_WEIGHT, within(1e-9));
    }

    @Test
    void scoreAddsTenthOfRatingAsTieBreaker() {
        assertThat(engine.score(movie(1, 8.0, ACTION), List.of(likes(ACTION)))).isCloseTo(2.8, within(1e-9));
    }

    @Test
    void ranksMoviesThatFitMoreMembersFirst() {
        List<Movie> candidates = List.of(movie(1, 9, DRAMA), movie(2, 5, ACTION), movie(3, 5, ACTION, COMEDY));
        List<MemberTaste> tastes = List.of(likes(ACTION), likes(COMEDY));

        assertThat(ids(engine.buildDeck(tastes, candidates, 10))).containsExactly(3L, 2L, 1L);
    }

    @Test
    void excludesMoviesWatchedByAnyMember() {
        List<Movie> candidates = List.of(movie(1, 5, ACTION), movie(2, 5, ACTION), movie(3, 5, ACTION));
        List<MemberTaste> tastes = List.of(
                new MemberTaste(Set.of(ACTION), Set.of(), Set.of(1L)),
                new MemberTaste(Set.of(ACTION), Set.of(), Set.of(3L)));

        assertThat(ids(engine.buildDeck(tastes, candidates, 10))).containsExactly(2L);
    }

    @Test
    void keepsMoviesLikedByOneMemberAndBoostsThem() {
        List<Movie> candidates = List.of(movie(1, 9, ACTION), movie(2, 1));
        List<MemberTaste> tastes = List.of(
                new MemberTaste(Set.of(), Set.of(2L), Set.of()),
                new MemberTaste(Set.of(), Set.of(), Set.of()));

        assertThat(ids(engine.buildDeck(tastes, candidates, 10))).containsExactly(2L, 1L);
    }

    @Test
    void removesDuplicateCandidates() {
        List<Movie> candidates = List.of(movie(1, 5, ACTION), movie(1, 5, ACTION), movie(2, 4, ACTION));

        assertThat(ids(engine.buildDeck(List.of(likes(ACTION)), candidates, 10))).containsExactly(1L, 2L);
    }

    @Test
    void limitsDeckToRequestedSize() {
        List<Movie> candidates = List.of(movie(1, 1), movie(2, 2), movie(3, 3), movie(4, 4));

        assertThat(ids(engine.buildDeck(List.of(), candidates, 2))).containsExactly(4L, 3L);
    }

    @Test
    void equalScoresAreOrderedByIdForStableDecks() {
        List<Movie> candidates = List.of(movie(9, 5), movie(3, 5), movie(5, 5));

        assertThat(ids(engine.buildDeck(List.of(likes(ACTION)), candidates, 10))).containsExactly(3L, 5L, 9L);
    }

    @Test
    void emptyCandidatesGiveEmptyDeck() {
        assertThat(engine.buildDeck(List.of(likes(ACTION)), List.of(), 10)).isEmpty();
    }

    @Test
    void ignoresNullCandidates() {
        List<Movie> candidates = new java.util.ArrayList<>();
        candidates.add(null);
        candidates.add(movie(1, 1));

        assertThat(ids(engine.buildDeck(List.of(), candidates, 10))).containsExactly(1L);
    }

    @Test
    void rejectsNonPositiveSize() {
        assertThatThrownBy(() -> engine.buildDeck(List.of(), List.of(), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
