package com.watchtogether.movie;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SeedMovieCatalogTest {

    private static final String JSON = """
            {
              "genres": [{"id": 28, "name": "Action"}, {"id": 35, "name": "Comedy"}, {"id": 18, "name": "Drama"}],
              "movies": [
                {"id": 1, "title": "Alpha Strike", "overview": "a", "year": 2001, "genreIds": [28], "rating": 7.0},
                {"id": 2, "title": "Beta Laughs", "overview": "b", "year": 2002, "genreIds": [35], "rating": 6.0},
                {"id": 3, "title": "Gamma Drama", "overview": "c", "year": 2003, "genreIds": [18], "rating": 9.0},
                {"id": 4, "title": "Alpha Comedy", "overview": "d", "year": 2004, "genreIds": [28, 35], "rating": 8.0},
                {"id": 5, "title": "Delta", "overview": "e", "year": 2005, "genreIds": [28, 18], "rating": 5.0}
              ]
            }
            """;

    private final ObjectMapper mapper = new ObjectMapper();
    private final SeedMovieCatalog catalog = new SeedMovieCatalog(mapper,
            new ByteArrayInputStream(JSON.getBytes(StandardCharsets.UTF_8)));

    private static List<Long> ids(List<Movie> movies) {
        return movies.stream().map(Movie::id).toList();
    }

    @Test
    void returnsGenresInFileOrder() {
        assertThat(catalog.genres()).containsExactly(new Genre(28, "Action"), new Genre(35, "Comedy"),
                new Genre(18, "Drama"));
    }

    @Test
    void findsMovieById() {
        Movie movie = catalog.findById(4).orElseThrow();

        assertThat(movie.title()).isEqualTo("Alpha Comedy");
        assertThat(movie.year()).isEqualTo(2004);
        assertThat(movie.genreIds()).containsExactly(28, 35);
        assertThat(movie.rating()).isEqualTo(8.0);
        assertThat(catalog.findById(999)).isEmpty();
    }

    @Test
    void searchIsCaseInsensitiveAndSortedByRating() {
        assertThat(ids(catalog.search("  aLpHa "))).containsExactly(4L, 1L);
    }

    @Test
    void blankSearchReturnsNothing() {
        assertThat(catalog.search("")).isEmpty();
        assertThat(catalog.search("   ")).isEmpty();
        assertThat(catalog.search(null)).isEmpty();
        assertThat(catalog.search("no such movie")).isEmpty();
    }

    @Test
    void discoverFiltersByAnyGenreSortedByRating() {
        assertThat(ids(catalog.discover(Set.of(35)))).containsExactly(4L, 2L);
        assertThat(ids(catalog.discover(Set.of(35, 18)))).containsExactly(3L, 4L, 2L, 5L);
    }

    @Test
    void discoverWithoutGenresReturnsEverything() {
        assertThat(ids(catalog.discover(Set.of()))).containsExactly(3L, 4L, 1L, 2L, 5L);
    }

    @Test
    void discoverWithUnknownGenreIsEmpty() {
        assertThat(catalog.discover(Set.of(12345))).isEmpty();
    }

    @Test
    void similarMoviesShareGenresAndExcludeTheMovieItself() {
        assertThat(ids(catalog.similarTo(1))).containsExactly(4L, 5L);
        assertThat(ids(catalog.similarTo(4))).containsExactly(1L, 2L, 5L);
    }

    @Test
    void similarMoviesWithEqualOverlapAreOrderedByRating() {
        // 5 is Action+Drama: 1, 3 and 4 share one genre each, 2 shares none
        assertThat(ids(catalog.similarTo(5))).containsExactly(3L, 4L, 1L);
    }

    @Test
    void similarToUnknownMovieIsEmpty() {
        assertThat(catalog.similarTo(999)).isEmpty();
    }

    @Test
    void bundledSeedFileIsConsistent() {
        SeedMovieCatalog bundled = new SeedMovieCatalog(mapper);
        Set<Integer> genreIds = bundled.genres().stream().map(Genre::id).collect(Collectors.toSet());

        List<Movie> all = bundled.discover(Set.of());
        assertThat(all).hasSizeGreaterThanOrEqualTo(500);
        assertThat(bundled.genres()).hasSizeGreaterThanOrEqualTo(15);
        assertThat(all).allSatisfy(m -> {
            assertThat(m.title()).isNotBlank();
            assertThat(m.overview()).isNotBlank();
            assertThat(m.posterUrl()).startsWith("https://image.tmdb.org/t/p/w500/");
            assertThat(m.genreIds()).isNotEmpty();
            assertThat(genreIds).containsAll(m.genreIds());
        });
        assertThat(bundled.search("a")).hasSize(SeedMovieCatalog.SEARCH_LIMIT);
    }

    @Test
    void invalidJsonFailsFast() {
        assertThatThrownBy(() -> new SeedMovieCatalog(mapper,
                new ByteArrayInputStream("{not json".getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SeedMovieCatalog(mapper, null)).isInstanceOf(IllegalStateException.class);
    }
}
