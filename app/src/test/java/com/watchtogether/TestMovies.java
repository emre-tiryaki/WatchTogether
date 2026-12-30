package com.watchtogether;

import com.watchtogether.movie.Movie;
import java.util.Set;

public final class TestMovies {

    public static final int COMEDY = 35;
    public static final int HORROR = 27;

    private TestMovies() {
    }

    public static Movie movie(int id, Integer year, Integer runtime, Set<Integer> genres, Set<Integer> providers) {
        return new Movie(id, "Movie " + id, "", null, year, runtime, genres, providers, 0);
    }

    public static Movie movie(int id, int genre) {
        return movie(id, 2000, 100, Set.of(genre), Set.of());
    }
}
