package com.watchtogether.web;

import com.watchtogether.movie.Genre;
import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieCatalog;
import com.watchtogether.security.AppUserPrincipal;
import com.watchtogether.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MovieController.class)
class MovieControllerTest {

    private static final AppUserPrincipal ALICE = new AppUserPrincipal(7, "alice", "hash");
    private static final Movie MOVIE = new Movie(27205, "Inception", "", null, 2010, List.of(28), 8.4);

    @Autowired
    private MockMvc mvc;
    @MockBean
    private MovieCatalog catalog;

    @Test
    void listsGenres() throws Exception {
        when(catalog.genres()).thenReturn(List.of(new Genre(28, "Aksiyon")));

        mvc.perform(get("/api/genres").with(user(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(28))
                .andExpect(jsonPath("$[0].name").value("Aksiyon"));
    }

    @Test
    void searchesMovies() throws Exception {
        when(catalog.search("incep")).thenReturn(List.of(MOVIE));

        mvc.perform(get("/api/movies/search").param("q", "incep").with(user(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(27205))
                .andExpect(jsonPath("$[0].genreIds[0]").value(28));
    }

    @Test
    void searchWithoutAQueryReturnsAnEmptyList() throws Exception {
        when(catalog.search("")).thenReturn(List.of());

        mvc.perform(get("/api/movies/search").with(user(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void searchAcceptsTheLongestQuery() throws Exception {
        String longest = "x".repeat(MovieController.MAX_QUERY);
        when(catalog.search(longest)).thenReturn(List.of(MOVIE));

        mvc.perform(get("/api/movies/search").param("q", longest).with(user(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(27205));
    }

    @Test
    void searchReturns400ForATooLongQuery() throws Exception {
        mvc.perform(get("/api/movies/search").param("q", "x".repeat(MovieController.MAX_QUERY + 1)).with(user(ALICE)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.path").value("/api/movies/search"));
        verifyNoInteractions(catalog);
    }

    @Test
    void suggestsMoviesOfTheGenres() throws Exception {
        when(catalog.discover(Set.of(28, 35))).thenReturn(List.of(MOVIE));

        mvc.perform(get("/api/movies/suggestions").param("genres", "28,35").with(user(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(27205));
    }

    @Test
    void suggestsMoviesOfAnyGenreWithoutGenres() throws Exception {
        when(catalog.discover(Set.of())).thenReturn(LongStream.rangeClosed(1, 50)
                .mapToObj(id -> new Movie(id, "Movie " + id, "", null, 2000, List.of(28), 7)).toList());

        mvc.perform(get("/api/movies/suggestions").param("genres", "").with(user(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(MovieController.SUGGESTIONS));
    }

    @Test
    void suggestionsReturn400ForTooManyGenres() throws Exception {
        String genres = IntStream.rangeClosed(1, UserService.MAX_GENRES + 1).mapToObj(String::valueOf)
                .collect(Collectors.joining(","));

        mvc.perform(get("/api/movies/suggestions").param("genres", genres).with(user(ALICE)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(catalog);
    }

    @Test
    void returnsAMovie() throws Exception {
        when(catalog.findById(27205)).thenReturn(Optional.of(MOVIE));

        mvc.perform(get("/api/movies/27205").with(user(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Inception"));
    }

    @Test
    void returns404ForAnUnknownMovie() throws Exception {
        when(catalog.findById(1)).thenReturn(Optional.empty());

        mvc.perform(get("/api/movies/1").with(user(ALICE)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Movie not found"));
    }

    @Test
    void returns400ForANonNumericMovieId() throws Exception {
        mvc.perform(get("/api/movies/abc").with(user(ALICE)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }
}
