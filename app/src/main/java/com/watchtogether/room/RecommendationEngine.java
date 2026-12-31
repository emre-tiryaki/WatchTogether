package com.watchtogether.room;

import com.watchtogether.movie.Movie;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

/** Picks movies for a group and orders them for each member. No I/O. */
@Component
public class RecommendationEngine {

    /** How much more the member whose turn it is counts than the whole group. */
    private static final double OWN_WEIGHT = 2;
    /** Less than what a favorite genre adds, so that chance mostly decides among movies that fit equally well. */
    private static final double DECK_CHANCE = 0.9;
    private static final double ORDER_CHANCE = 0.4;
    /** Movies of earlier rooms come back only when there are too few new ones. */
    private static final double VOTED_PENALTY = 10;
    private static final double REFUSED_PENALTY = 20;

    private final DoubleSupplier random;

    public RecommendationEngine() {
        this(() -> ThreadLocalRandom.current().nextDouble());
    }

    /** @param random numbers from 0 to 1, a parameter so that tests can predict the deck */
    RecommendationEngine(DoubleSupplier random) {
        this.random = random;
    }

    /**
     * Builds the swipe deck: removes duplicates and movies any member has watched. Then the members take turns, and
     * each turn adds the movie that fits that member best, so nobody's taste is outvoted. Partly random.
     */
    public List<Movie> buildDeck(List<MemberTaste> tastes, List<Movie> candidates, int size) {
        if (size < 1) {
            throw new IllegalArgumentException("size must be positive");
        }
        Set<Long> watched = union(tastes, MemberTaste::watched);
        Map<Long, Movie> open = new LinkedHashMap<>();
        for (Movie movie : candidates) {
            if (movie != null && !watched.contains(movie.id())) {
                open.putIfAbsent(movie.id(), movie);
            }
        }

        Map<Long, Double> groupScores = groupScores(open.values(), tastes);
        List<MemberTaste> turns = tastes.isEmpty() ? List.of(new MemberTaste(null, null, null)) : tastes;
        List<Movie> deck = new ArrayList<>();
        while (deck.size() < size && !open.isEmpty()) {
            MemberTaste member = turns.get(deck.size() % turns.size());
            Movie best = open.values().stream()
                    .min(bestFirst(m -> OWN_WEIGHT * fit(m, member) + groupScores.get(m.id())))
                    .orElseThrow();
            open.remove(best.id());
            deck.add(best);
        }
        return List.copyOf(deck);
    }

    /** The movies one member is likely to want come first. The same seed gives the same order. */
    public List<Movie> personalOrder(List<Movie> movies, MemberTaste taste, long seed) {
        return movies.stream()
                .sorted(bestFirst(m -> fit(m, taste)
                        + ORDER_CHANCE * new SplittableRandom(31 * seed + m.id()).nextDouble()))
                .toList();
    }

    private Map<Long, Double> groupScores(Collection<Movie> movies, List<MemberTaste> tastes) {
        Set<Long> voted = union(tastes, MemberTaste::voted);
        Set<Long> refused = union(tastes, MemberTaste::refused);
        Map<Long, Double> scores = new HashMap<>();
        for (Movie movie : movies) {
            double score = tastes.stream().mapToDouble(taste -> fit(movie, taste)).average().orElse(0);
            score += movie.rating() / 10 + DECK_CHANCE * random.getAsDouble();
            if (refused.contains(movie.id())) {
                score -= REFUSED_PENALTY;
            } else if (voted.contains(movie.id())) {
                score -= VOTED_PENALTY;
            }
            scores.put(movie.id(), score);
        }
        return scores;
    }

    /**
     * How well a movie fits one member: 1 for a movie they like, 0.5 to 1 when it has a favorite genre, depending on
     * its other genres. Earlier votes move that by up to 1 in both directions.
     */
    private static double fit(Movie movie, MemberTaste taste) {
        List<Integer> genres = movie.genreIds();
        double favorites = genres.stream().filter(taste.genres()::contains).count();
        double profile = taste.liked().contains(movie.id()) ? 1
                : favorites == 0 ? 0 : 0.5 + 0.5 * favorites / genres.size();
        double learned = genres.stream().mapToDouble(g -> taste.learned().getOrDefault(g, 0.0)).average().orElse(0);
        return profile + learned;
    }

    /** Equal movies are ordered by id, so that the result does not depend on the order of the candidates. */
    private static Comparator<Movie> bestFirst(ToDoubleFunction<Movie> score) {
        Map<Long, Double> scores = new HashMap<>(); // Computed once per movie, not once per comparison.
        return Comparator.comparingDouble((Movie m) -> -scores.computeIfAbsent(m.id(), id -> score.applyAsDouble(m)))
                .thenComparingLong(Movie::id);
    }

    private static Set<Long> union(List<MemberTaste> tastes, Function<MemberTaste, Set<Long>> part) {
        return tastes.stream().flatMap(t -> part.apply(t).stream()).collect(Collectors.toSet());
    }
}
