package com.watchtogether.room;

import com.watchtogether.movie.Movie;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/** The group's leaning per genre in the range (-1, 1), learned from every vote including watched movies. */
final class GenreTaste {

    /** Pulls genres with only a few votes towards neutral. */
    private static final int SMOOTHING = 2;

    private final Map<Integer, Double> leanings = new HashMap<>();

    GenreTaste(Map<Integer, Movie> movies, Collection<Vote> votes) {
        Map<Integer, int[]> counts = new HashMap<>();
        for (Vote vote : votes) {
            for (int genre : movies.get(vote.movieId()).genreIds()) {
                counts.computeIfAbsent(genre, key -> new int[2])[vote.liked() ? 0 : 1]++;
            }
        }
        counts.forEach((genre, count) ->
                leanings.put(genre, (double) (count[0] - count[1]) / (count[0] + count[1] + SMOOTHING)));
    }

    double affinity(Movie movie) {
        return movie.genreIds().stream().mapToDouble(genre -> leanings.getOrDefault(genre, 0.0)).average().orElse(0);
    }
}
