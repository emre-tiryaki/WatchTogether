package com.watchtogether.movie;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Source of movie data (TMDB in production, a local seed file in tests/offline). */
public interface MovieCatalog {

    List<Genre> genres();

    List<Movie> search(String query);

    /** Empty when there is no such movie, and also when the source does not answer. */
    Optional<Movie> findById(long id);

    /**
     * Like findById, but throws ServiceUnavailableException when the source does not answer. Empty then means that
     * asking again will not help.
     */
    default Optional<Movie> findByIdOrFail(long id) {
        return findById(id);
    }

    /** Movies that have at least one of the given genres (any genre when empty). Two calls can differ. */
    List<Movie> discover(Collection<Integer> genreIds);

    List<Movie> similarTo(long movieId);
}
