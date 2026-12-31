package com.watchtogether.room;

import com.watchtogether.movie.Movie;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RecommendationEngineTest {

    private static final int ACTION = 28;
    private static final int COMEDY = 35;
    private static final int DRAMA = 18;

    private final RecommendationEngine engine = new RecommendationEngine(() -> 0);

    private static Movie movie(long id, double rating, Integer... genres) {
        return new Movie(id, "Movie " + id, "", null, 2020, List.of(genres), rating);
    }

    private static MemberTaste likes(Integer... genres) {
        return new MemberTaste(Set.of(genres), Set.of(), Set.of());
    }

    private static List<Long> ids(List<Movie> movies) {
        return movies.stream().map(Movie::id).toList();
    }

    private static MemberTaste learned(Map<Integer, Double> genres) {
        return new MemberTaste(Set.of(), Set.of(), Set.of(), genres, Set.of(), Set.of());
    }

    private static List<Movie> movies(int firstId, int count, Integer... genres) {
        return IntStream.range(firstId, firstId + count).mapToObj(id -> movie(id, 5, genres)).toList();
    }

    private static List<Movie> concat(List<Movie> a, List<Movie> b) {
        return Stream.concat(a.stream(), b.stream()).toList();
    }

    @Test
    void ranksMoviesOfFavoriteGenresFirst() {
        List<Movie> candidates = List.of(movie(1, 9, DRAMA), movie(2, 5, ACTION, DRAMA), movie(3, 5, ACTION));

        assertThat(ids(engine.buildDeck(List.of(likes(ACTION)), candidates, 10))).containsExactly(3L, 2L, 1L);
    }

    @Test
    void ranksMoviesOfLearnedGenresByEarlierVotes() {
        List<Movie> candidates = List.of(movie(1, 5, COMEDY), movie(2, 5, DRAMA), movie(3, 5, ACTION));

        assertThat(ids(engine.buildDeck(List.of(learned(Map.of(ACTION, 0.8, COMEDY, -0.8))), candidates, 10)))
                .containsExactly(3L, 2L, 1L);
    }

    @Test
    void everyMemberGetsAnEqualShareOfTheDeck() {
        List<Movie> candidates = concat(movies(1, 30, ACTION), movies(101, 30, COMEDY));
        // Without turns, the two action fans would fill the deck.
        List<MemberTaste> tastes = List.of(likes(ACTION), likes(ACTION), likes(COMEDY));

        List<Movie> deck = engine.buildDeck(tastes, candidates, 9);

        assertThat(deck).filteredOn(m -> m.genreIds().contains(COMEDY)).hasSize(3);
    }

    @Test
    void amongEquallyGoodMoviesOneThatFitsMoreMembersWins() {
        List<Movie> candidates = List.of(movie(1, 5, ACTION, DRAMA), movie(2, 5, ACTION, COMEDY));

        assertThat(ids(engine.buildDeck(List.of(likes(ACTION), likes(COMEDY)), candidates, 1))).containsExactly(2L);
    }

    @Test
    void moviesOfEarlierRoomsComeAfterNewOnesAndRefusedOnesLast() {
        MemberTaste alice = new MemberTaste(Set.of(ACTION), Set.of(), Set.of(), Map.of(), Set.of(1L, 2L), Set.of(1L));
        List<Movie> candidates = movies(1, 3, ACTION);

        assertThat(ids(engine.buildDeck(List.of(alice, likes(ACTION)), candidates, 10))).containsExactly(3L, 2L, 1L);
    }

    @Test
    void decksDifferFromRoomToRoomButKeepToTheTaste() {
        RecommendationEngine real = new RecommendationEngine();
        List<Movie> candidates = concat(movies(1, 100, ACTION), movies(201, 100, DRAMA));

        List<Movie> first = real.buildDeck(List.of(likes(ACTION)), candidates, 20);
        List<Movie> second = real.buildDeck(List.of(likes(ACTION)), candidates, 20);

        assertThat(ids(first)).isNotEqualTo(ids(second));
        assertThat(Set.copyOf(ids(first))).isNotEqualTo(Set.copyOf(ids(second)));
        assertThat(concat(first, second)).allSatisfy(m -> assertThat(m.genreIds()).containsExactly(ACTION));
    }

    @Test
    void personalOrderStartsWithTheTasteOfTheMember() {
        List<Movie> deck = concat(movies(1, 5, ACTION), movies(11, 5, COMEDY));

        assertThat(engine.personalOrder(deck, likes(COMEDY), 1).subList(0, 5))
                .allSatisfy(m -> assertThat(m.genreIds()).containsExactly(COMEDY));
        assertThat(engine.personalOrder(deck, likes(ACTION), 1).subList(0, 5))
                .allSatisfy(m -> assertThat(m.genreIds()).containsExactly(ACTION));
    }

    @Test
    void personalOrderIsStableForASeedAlsoWhenMoviesAreMissing() {
        List<Movie> deck = movies(1, 20, ACTION);
        List<Movie> order = engine.personalOrder(deck, likes(ACTION), 1);

        assertThat(order).containsExactlyInAnyOrderElementsOf(deck);
        assertThat(engine.personalOrder(deck, likes(ACTION), 2)).isNotEqualTo(order);
        assertThat(engine.personalOrder(order.subList(3, 20).stream().sorted(Comparator.comparing(Movie::id)).toList(),
                likes(ACTION), 1)).isEqualTo(order.subList(3, 20));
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
