package com.watchtogether.movie;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Source of movie data (TMDB in production, a local seed file in tests/offline). */
public interface MovieCatalog {

    List<Genre> genres();

    List<Movie> search(String query);

    Optional<Movie> findById(long id);

    /** Popular movies that have at least one of the given genres (any genre when empty). */
    List<Movie> discover(Collection<Integer> genreIds);

    List<Movie> similarTo(long movieId);
}
