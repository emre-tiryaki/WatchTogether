package com.watchtogether.room;

import com.watchtogether.movie.Movie;
import org.springframework.stereotype.Component;

import java.util.List;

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
        throw new UnsupportedOperationException("not implemented");
    }

    /** Group score of one movie. */
    public double score(Movie movie, List<MemberTaste> tastes) {
        throw new UnsupportedOperationException("not implemented");
    }
}
