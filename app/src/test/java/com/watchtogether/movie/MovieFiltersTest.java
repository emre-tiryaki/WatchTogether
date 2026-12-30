package com.watchtogether.movie;

import static com.watchtogether.TestMovies.movie;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MovieFiltersTest {

    private static final Movie MOVIE = movie(1, 2005, 110, Set.of(35, 18), Set.of(8));

    @Test
    @DisplayName("Empty filters accept every movie, even one with unknown year and runtime")
    void emptyFilters() {
        assertThat(MovieFilters.NONE.matches(movie(2, null, null, Set.of(), Set.of()))).isTrue();
    }

    @ParameterizedTest(name = "years {0}-{1} -> {2}")
    @DisplayName("Year limits are inclusive")
    @CsvSource({"2005,2005,true", "2006,,false", ",2004,false", "2005,,true", ",2005,true"})
    void yearRange(Integer from, Integer to, boolean expected) {
        assertThat(new MovieFilters(null, from, to, null, null).matches(MOVIE)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "max {0} min -> {1}")
    @DisplayName("Runtime limit is inclusive")
    @CsvSource({"110,true", "109,false"})
    void runtime(int max, boolean expected) {
        assertThat(new MovieFilters(null, null, null, max, null).matches(MOVIE)).isEqualTo(expected);
    }

    @Test
    @DisplayName("One common genre or platform is enough, none is not")
    void genresAndProviders() {
        assertThat(new MovieFilters(Set.of(35, 27), null, null, null, null).matches(MOVIE)).isTrue();
        assertThat(new MovieFilters(Set.of(27), null, null, null, null).matches(MOVIE)).isFalse();
        assertThat(new MovieFilters(null, null, null, null, Set.of(8, 119)).matches(MOVIE)).isTrue();
        assertThat(new MovieFilters(null, null, null, null, Set.of(119)).matches(MOVIE)).isFalse();
    }

    @Test
    @DisplayName("Unknown year or runtime fails a filter on that field")
    void unknownValues() {
        Movie unknown = movie(3, null, null, Set.of(), Set.of());
        assertThat(new MovieFilters(null, 1990, null, null, null).matches(unknown)).isFalse();
        assertThat(new MovieFilters(null, null, null, 200, null).matches(unknown)).isFalse();
    }
}
