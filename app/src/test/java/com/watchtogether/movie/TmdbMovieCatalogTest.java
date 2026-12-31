package com.watchtogether.movie;

import com.watchtogether.error.ServiceUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class TmdbMovieCatalogTest {

    private static final String BASE = "https://tmdb.test/3";

    private MockRestServiceServer server;
    private TmdbMovieCatalog catalog;
    /** Starts just below the overflow, because nanoTime may have any value. */
    private long now = Long.MAX_VALUE;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        catalog = new TmdbMovieCatalog(builder, BASE, "KEY", "tr-TR", () -> now, () -> 7);
    }

    private static RequestMatcher query(String name, String value) {
        return request -> {
            String raw = request.getURI().getRawQuery();
            String decoded = raw == null ? "" : URLDecoder.decode(raw, StandardCharsets.UTF_8);
            assertThat(List.of(decoded.split("&"))).contains(name + "=" + value);
        };
    }

    private static RequestMatcher noQuery(String name) {
        return request -> {
            String raw = request.getURI().getRawQuery();
            assertThat(raw == null ? "" : raw).doesNotContain(name + "=");
        };
    }

    private static String page(String... results) {
        return "{\"page\":1,\"results\":[" + String.join(",", results) + "]}";
    }

    private static String movie(long id, String title) {
        return """
                {"id":%d,"title":"%s","overview":"o","poster_path":"/p%d.jpg","release_date":"1999-03-30",
                 "genre_ids":[28,878],"vote_average":8.2}""".formatted(id, title, id);
    }

    @Test
    void loadsGenresOnceWithKeyAndLanguage() {
        server.expect(once(), requestTo(startsWith(BASE + "/genre/movie/list")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(query("api_key", "KEY"))
                .andExpect(query("language", "tr-TR"))
                .andRespond(withSuccess("{\"genres\":[{\"id\":28,\"name\":\"Aksiyon\"}]}", MediaType.APPLICATION_JSON));

        assertThat(catalog.genres()).containsExactly(new Genre(28, "Aksiyon"));
        assertThat(catalog.genres()).containsExactly(new Genre(28, "Aksiyon"));
        server.verify();
    }

    @Test
    void readAccessTokenIsSentAsBearer() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer tokenServer = MockRestServiceServer.bindTo(builder).build();
        TmdbMovieCatalog tokenCatalog = new TmdbMovieCatalog(builder, BASE, "eyJhbGciOi.token", "en-US");

        tokenServer.expect(requestTo(startsWith(BASE + "/genre/movie/list")))
                .andExpect(header("Authorization", "Bearer eyJhbGciOi.token"))
                .andExpect(noQuery("api_key"))
                .andRespond(withSuccess("{\"genres\":[]}", MediaType.APPLICATION_JSON));

        assertThat(tokenCatalog.genres()).isEmpty();
        tokenServer.verify();
    }

    @Test
    void searchMapsResults() {
        server.expect(requestTo(startsWith(BASE + "/search/movie")))
                .andExpect(query("query", "the matrix"))
                .andRespond(withSuccess(page(movie(603, "The Matrix"),
                        "{\"id\":604,\"title\":\"Bare\",\"poster_path\":null,\"release_date\":\"\"}"),
                        MediaType.APPLICATION_JSON));

        List<Movie> movies = catalog.search(" the matrix ");

        assertThat(movies).hasSize(2);
        Movie matrix = movies.get(0);
        assertThat(matrix.id()).isEqualTo(603);
        assertThat(matrix.title()).isEqualTo("The Matrix");
        assertThat(matrix.overview()).isEqualTo("o");
        assertThat(matrix.posterUrl()).isEqualTo(TmdbMovieCatalog.IMAGE_BASE + "/p603.jpg");
        assertThat(matrix.year()).isEqualTo(1999);
        assertThat(matrix.genreIds()).containsExactly(28, 878);
        assertThat(matrix.rating()).isEqualTo(8.2);
        Movie bare = movies.get(1);
        assertThat(bare.posterUrl()).isNull();
        assertThat(bare.year()).isNull();
        assertThat(bare.genreIds()).isEmpty();
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({"{x},%7Bx%7D", "C++,C%2B%2B", "a&b=c,a%26b%3Dc", "100%,100%25", "yeşil yol,ye%C5%9Fil%20yol"})
    void searchTextIsStrictlyEncoded(String text, String encoded) {
        server.expect(requestTo(BASE + "/search/movie?language=tr-TR&api_key=KEY&query=" + encoded))
                .andRespond(withSuccess(page(movie(1, "A")), MediaType.APPLICATION_JSON));

        assertThat(catalog.search(text)).hasSize(1);
        server.verify();
    }

    @Test
    void discoverSeparatorIsEncodedOnce() {
        server.expect(requestTo(endsWith("&with_genres=28%7C35")))
                .andRespond(withSuccess(page(), MediaType.APPLICATION_JSON));
        server.expect(requestTo(endsWith("&with_genres=28%7C35")))
                .andRespond(withSuccess(page(), MediaType.APPLICATION_JSON));
        server.expect(requestTo(endsWith("&with_genres=28%7C35")))
                .andRespond(withSuccess(page(), MediaType.APPLICATION_JSON));

        catalog.discover(Set.of(35, 28));

        server.verify();
    }

    @Test
    void blankSearchMakesNoRequest() {
        assertThat(catalog.search("  ")).isEmpty();
        assertThat(catalog.search(null)).isEmpty();
        server.verify();
    }

    @Test
    void findByIdReadsDetailsWithGenreObjects() {
        server.expect(requestTo(startsWith(BASE + "/movie/603")))
                .andRespond(withSuccess("""
                        {"id":603,"title":"The Matrix","release_date":"1999-03-30","vote_average":8.2,
                         "genres":[{"id":28,"name":"Aksiyon"},{"id":878,"name":"Bilim Kurgu"}]}""",
                        MediaType.APPLICATION_JSON));

        assertThat(catalog.findById(603)).hasValueSatisfying(m -> assertThat(m.genreIds()).containsExactly(28, 878));
        assertThat(catalog.findById(603)).isPresent();
        server.verify();
    }

    @Test
    void unknownMovieIsEmpty() {
        server.expect(requestTo(startsWith(BASE + "/movie/1")))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(catalog.findById(1)).isEmpty();
    }

    /** 404: removed. A 500 with a body is TMDB's answer for one broken movie, not an outage. */
    @ParameterizedTest
    @CsvSource({"404, {}", "500, {}"})
    void findByIdOrFailIsEmptyWhenOnlyThatMovieHasAProblem(int status, String body) {
        server.expect(requestTo(startsWith(BASE + "/movie/1"))).andRespond(withStatus(HttpStatus.valueOf(status)).body(body));

        assertThat(catalog.findByIdOrFail(1)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"401, {}", "429, {}", "500, ''", "503, {}"})
    void findByIdOrFailFailsWhenTmdbDoesNotServeMovies(int status, String body) {
        server.expect(requestTo(startsWith(BASE + "/movie/1"))).andRespond(withStatus(HttpStatus.valueOf(status)).body(body));

        assertThatThrownBy(() -> catalog.findByIdOrFail(1)).isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    void findByIdOrFailUsesTheCacheDuringThePauseAndFailsForOtherMovies() {
        server.expect(requestTo(startsWith(BASE + "/movie/1")))
                .andRespond(withSuccess(movie(1, "A"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(startsWith(BASE + "/movie/2"))).andRespond(withException(new IOException("timed out")));
        catalog.findById(1);
        assertThat(catalog.findById(2)).isEmpty();

        assertThat(catalog.findByIdOrFail(1)).isPresent();
        assertThatThrownBy(() -> catalog.findByIdOrFail(3)).isInstanceOf(ServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void moviesSeenInListsAreCachedForFindById() {
        server.expect(once(), requestTo(startsWith(BASE + "/search/movie")))
                .andRespond(withSuccess(page(movie(603, "The Matrix")), MediaType.APPLICATION_JSON));

        catalog.search("matrix");

        assertThat(catalog.findById(603)).map(Movie::title).contains("The Matrix");
        server.verify();
    }

    @Test
    void discoverAsksForAnyOfTheGenresOnTheFirstPagesAndARandomOne() {
        server.expect(requestTo(startsWith(BASE + "/discover/movie")))
                .andExpect(query("with_genres", "28|35"))
                .andExpect(query("sort_by", "popularity.desc"))
                .andExpect(query("page", "1"))
                .andRespond(withSuccess(page(movie(1, "A"), movie(2, "B")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(startsWith(BASE + "/discover/movie")))
                .andExpect(query("page", "2"))
                .andRespond(withSuccess(page(movie(2, "B"), movie(3, "C")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(startsWith(BASE + "/discover/movie")))
                .andExpect(query("with_genres", "28|35"))
                .andExpect(query("page", "7"))
                .andRespond(withSuccess(page(movie(4, "D")), MediaType.APPLICATION_JSON));

        assertThat(catalog.discover(Set.of(35, 28))).extracting(Movie::id).containsExactly(1L, 2L, 3L, 4L);
        server.verify();
    }

    @Test
    void discoverWithoutGenresHasNoGenreFilter() {
        server.expect(requestTo(startsWith(BASE + "/discover/movie")))
                .andExpect(noQuery("with_genres"))
                .andRespond(withSuccess(page(movie(1, "A")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(startsWith(BASE + "/discover/movie")))
                .andRespond(withSuccess(page(), MediaType.APPLICATION_JSON));
        server.expect(requestTo(startsWith(BASE + "/discover/movie")))
                .andRespond(withSuccess(page(), MediaType.APPLICATION_JSON));

        assertThat(catalog.discover(Set.of())).hasSize(1);
        server.verify();
    }

    @Test
    void similarMoviesExcludeTheMovieItself() {
        server.expect(requestTo(startsWith(BASE + "/movie/603/similar")))
                .andRespond(withSuccess(page(movie(603, "Self"), movie(604, "Other")), MediaType.APPLICATION_JSON));

        assertThat(catalog.similarTo(603)).extracting(Movie::id).containsExactly(604L);
    }

    @Test
    void serverErrorsDegradeToEmptyResults() {
        server.expect(requestTo(startsWith(BASE + "/discover/movie")))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body("{}"));
        server.expect(requestTo(startsWith(BASE + "/search/movie")))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        // Last, because it starts the pause.
        server.expect(requestTo(startsWith(BASE + "/movie/603/similar")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThat(catalog.discover(Set.of(28))).isEmpty();
        assertThat(catalog.search("x")).isEmpty();
        assertThat(catalog.similarTo(603)).isEmpty();
        server.verify();
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void unreachableTmdbIsLeftAloneUntilThePauseEnds(CapturedOutput output) {
        server.expect(once(), requestTo(startsWith(BASE + "/movie/1")))
                .andRespond(withException(new IOException("timed out")));
        server.expect(once(), requestTo(startsWith(BASE + "/movie/2")))
                .andRespond(withSuccess(movie(2, "B"), MediaType.APPLICATION_JSON));

        assertThat(catalog.findById(1)).isEmpty();
        now += TmdbMovieCatalog.FAILURE_PAUSE.toNanos() - 1;
        // A request in the pause would fail the test: the mock server throws an AssertionError for it.
        assertThat(catalog.findById(2)).isEmpty();
        assertThat(catalog.similarTo(2)).isEmpty();
        assertThat(catalog.genres()).isEmpty();
        assertThat(output.getOut().split("request failed", -1)).as("one warning, not one per call").hasSize(2);

        now++;
        assertThat(catalog.findById(2)).isPresent();
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({"502,{}", "503,{}", "504,{}", "500,''"})
    void unavailableTmdbStartsThePause(int status, String body) {
        server.expect(once(), requestTo(startsWith(BASE + "/movie/1")))
                .andRespond(withStatus(HttpStatus.valueOf(status)).body(body));

        assertThat(catalog.findById(1)).isEmpty();
        // A request in the pause would fail the test: the mock server throws an AssertionError for it.
        assertThat(catalog.findById(2)).isEmpty();
        server.verify();
    }

    @Test
    void answersFromTmdbDoNotStartThePause() {
        server.expect(requestTo(startsWith(BASE + "/movie/1"))).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(startsWith(BASE + "/movie/1"))).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(startsWith(BASE + "/movie/1")))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body("{\"status_code\":44}"));
        server.expect(requestTo(startsWith(BASE + "/movie/1")))
                .andRespond(withSuccess("{broken", MediaType.APPLICATION_JSON));
        server.expect(requestTo(startsWith(BASE + "/movie/1")))
                .andRespond(withSuccess(movie(1, "A"), MediaType.APPLICATION_JSON));

        for (int i = 0; i < 4; i++) {
            assertThat(catalog.findById(1)).isEmpty();
        }
        assertThat(catalog.findById(1)).isPresent();
        server.verify();
    }
}
