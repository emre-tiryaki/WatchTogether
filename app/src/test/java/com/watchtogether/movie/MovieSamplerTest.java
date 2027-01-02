package com.watchtogether.movie;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class MovieSamplerTest {

    private static final int ACTION = 28;
    private static final int COMEDY = 35;
    private static final int WESTERN = 37;

    @Test
    void aRareGenreIsNotPushedOutByACommonOne() {
        List<Movie> movies = movies(1, 100, ACTION);
        movies.addAll(movies(101, 3, WESTERN));

        List<Movie> sample = sample(movies, List.of(ACTION, WESTERN), 6, 1);

        assertThat(sample).hasSize(6).doesNotHaveDuplicates();
        assertThat(sample).filteredOn(m -> m.genreIds().contains(WESTERN)).hasSize(3);
    }

    @Test
    void otherGenresFillThePlacesOfAnExhaustedOne() {
        List<Movie> movies = movies(1, 100, ACTION);
        movies.addAll(movies(101, 1, WESTERN));

        assertThat(sample(movies, List.of(ACTION, WESTERN), 10, 1)).hasSize(10).doesNotHaveDuplicates();
    }

    @Test
    void aMovieOfTwoChosenGenresAppearsOnce() {
        List<Movie> movies = List.of(movie(1, ACTION, COMEDY), movie(2, COMEDY));

        assertThat(sample(movies, List.of(ACTION, COMEDY), 5, 1)).containsExactlyInAnyOrderElementsOf(movies);
    }

    @Test
    void moviesOfOtherGenresAreLeftOut() {
        assertThat(sample(movies(1, 5, COMEDY), List.of(ACTION), 5, 1)).isEmpty();
    }

    @Test
    void withoutGenresAnyMovieCanBePicked() {
        List<Movie> movies = List.of(movie(1, ACTION), movie(2));

        assertThat(sample(movies, List.of(), 5, 1)).containsExactlyInAnyOrderElementsOf(movies);
    }

    @Test
    void samplesDiffer() {
        List<Movie> movies = movies(1, 100, ACTION);

        assertThat(sample(movies, List.of(ACTION), 10, 1)).isNotEqualTo(sample(movies, List.of(ACTION), 10, 2));
    }

    private static List<Movie> sample(List<Movie> movies, List<Integer> genres, int size, long seed) {
        return MovieSampler.sample(movies, genres, size, new Random(seed));
    }

    private static List<Movie> movies(int firstId, int count, Integer... genres) {
        List<Movie> movies = new ArrayList<>();
        for (int id = firstId; id < firstId + count; id++) {
            movies.add(movie(id, genres));
        }
        return movies;
    }

    private static Movie movie(long id, Integer... genres) {
        return new Movie(id, "Movie " + id, "", null, 2000, List.of(genres), 7);
    }
}
