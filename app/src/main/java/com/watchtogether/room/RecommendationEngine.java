package com.watchtogether.room;

import com.watchtogether.movie.Movie;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Ranks candidate movies for a group of members. Pure logic, no I/O. */
@Component
public class RecommendationEngine {

    public static final int GENRE_WEIGHT = 2;
    public static final int LIKED_WEIGHT = 3;

    /**
     * Builds the swipe deck: removes duplicates and movies any member has watched,
     * scores the rest by the group's taste and returns the best {@code size} movies.
     */
    public List<Movie> buildDeck(List<MemberTaste> tastes, List<Movie> candidates, int size) {
        if (size < 1) {
            throw new IllegalArgumentException("size must be positive");
        }
        Set<Long> watched = tastes.stream()
                .flatMap(t -> t.watched().stream())
                .collect(Collectors.toSet());

        Map<Long, Movie> unique = new LinkedHashMap<>();
        for (Movie movie : candidates) {
            if (movie != null && !watched.contains(movie.id())) {
                unique.putIfAbsent(movie.id(), movie);
            }
        }

        Comparator<Movie> byScore = Comparator.comparingDouble((Movie m) -> score(m, tastes)).reversed();
        return unique.values().stream()
                .sorted(byScore.thenComparingLong(Movie::id))
                .limit(size)
                .toList();
    }

    /** Group score of one movie. */
    public double score(Movie movie, List<MemberTaste> tastes) {
        double score = movie.rating() / 10.0;
        for (MemberTaste taste : tastes) {
            long overlap = movie.genreIds().stream().filter(taste.genres()::contains).count();
            score += GENRE_WEIGHT * overlap;
            if (taste.liked().contains(movie.id())) {
                score += LIKED_WEIGHT;
            }
        }
        return score;
    }
}
