package com.watchtogether.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.watchtogether.PostgresConfiguration;
import com.watchtogether.movie.CatalogUnavailableException;
import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieCatalog;
import com.watchtogether.movie.MovieFilters;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = "tmdb.token=test-token")
@Import(PostgresConfiguration.class)
class TmdbCatalogIT {

    @RegisterExtension
    static final WireMockExtension TMDB = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    @DynamicPropertySource
    static void tmdbUrl(DynamicPropertyRegistry registry) {
        registry.add("tmdb.base-url", () -> TMDB.baseUrl() + "/3");
    }

    @Autowired
    private MovieCatalog catalog;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void clearCache() {
        jdbc.sql("delete from movies").update();
    }

    @Test
    @DisplayName("Discover sends the filters and merges runtime and Turkish platforms from the detail call")
    void discover() {
        stubDiscover(3, 11);
        stubDetail(11, 104, 8);
        var filters = new MovieFilters(Set.of(35, 18), 1990, 2010, 120, Set.of(8));

        MovieCatalog.Page page = catalog.discover(filters, 1);

        assertThat(page.hasMore()).isTrue();
        assertThat(page.movies()).containsExactly(new Movie(
                11, "Film 11", "Özet", "/p11.jpg", 1999, 104, Set.of(35), Set.of(8), 7.5));
        TMDB.verify(getRequestedFor(urlPathEqualTo("/3/discover/movie"))
                .withHeader("Authorization", equalTo("Bearer test-token"))
                .withQueryParam("with_genres", equalTo("18|35"))
                .withQueryParam("primary_release_date.gte", equalTo("1990-01-01"))
                .withQueryParam("primary_release_date.lte", equalTo("2010-12-31"))
                .withQueryParam("with_runtime.lte", equalTo("120"))
                .withQueryParam("with_watch_providers", equalTo("8"))
                .withQueryParam("watch_region", equalTo("TR"))
                .withQueryParam("page", equalTo("1")));
    }

    @Test
    @DisplayName("Movie details come from the database cache the second time")
    void cachesDetails() {
        stubDiscover(1, 12);
        stubDetail(12, 90, 8);

        catalog.discover(MovieFilters.NONE, 1);
        MovieCatalog.Page second = catalog.discover(MovieFilters.NONE, 1);

        assertThat(second.hasMore()).isFalse();
        assertThat(second.movies()).extracting(Movie::id).containsExactly(12);
        TMDB.verify(1, getRequestedFor(urlPathEqualTo("/3/movie/12")));
    }

    @Test
    @DisplayName("A movie whose detail is gone (404) is skipped")
    void skipsMissingDetail() {
        stubDiscover(1, 13, 14);
        stubDetail(13, 90, 8);
        TMDB.stubFor(get(urlPathEqualTo("/3/movie/14")).willReturn(aResponse().withStatus(404)));

        assertThat(catalog.discover(MovieFilters.NONE, 1).movies()).extracting(Movie::id).containsExactly(13);
    }

    @Test
    @DisplayName("A rate limited request (429) is retried once")
    void retriesRateLimit() {
        TMDB.stubFor(get(urlPathEqualTo("/3/discover/movie")).inScenario("limit")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "0"))
                .willSetStateTo("open"));
        TMDB.stubFor(get(urlPathEqualTo("/3/discover/movie")).inScenario("limit")
                .whenScenarioStateIs("open").willReturn(okJson(discoverBody(1, 15))));
        stubDetail(15, 90, 8);

        assertThat(catalog.discover(MovieFilters.NONE, 1).movies()).hasSize(1);
    }

    @Test
    @DisplayName("A TMDB failure surfaces as an unavailable catalog")
    void serverError() {
        TMDB.stubFor(get(urlPathEqualTo("/3/discover/movie")).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> catalog.discover(MovieFilters.NONE, 1))
                .isInstanceOf(CatalogUnavailableException.class);
    }

    @Test
    @DisplayName("Genres and platforms are listed, platforms by TMDB's display priority")
    void options() {
        TMDB.stubFor(get(urlPathEqualTo("/3/genre/movie/list"))
                .willReturn(okJson("{\"genres\":[{\"id\":35,\"name\":\"Komedi\"}]}")));
        TMDB.stubFor(get(urlPathEqualTo("/3/watch/providers/movie")).willReturn(okJson("""
                {"results":[
                  {"provider_id":2,"provider_name":"Second","display_priority":5},
                  {"provider_id":1,"provider_name":"First","display_priority":1}]}
                """)));

        MovieCatalog.Options options = catalog.options();

        assertThat(options.demo()).isFalse();
        assertThat(options.genres()).extracting(MovieCatalog.Option::name).containsExactly("Komedi");
        assertThat(options.providers()).extracting(MovieCatalog.Option::name).containsExactly("First", "Second");
    }

    private static void stubDiscover(int totalPages, int... ids) {
        TMDB.stubFor(get(urlPathEqualTo("/3/discover/movie")).willReturn(okJson(discoverBody(totalPages, ids))));
    }

    private static String discoverBody(int totalPages, int... ids) {
        StringBuilder results = new StringBuilder();
        for (int id : ids) {
            results.append(results.isEmpty() ? "" : ",").append("{\"id\":").append(id).append("}");
        }
        return "{\"results\":[" + results + "],\"total_pages\":" + totalPages + "}";
    }

    private static void stubDetail(int id, int runtime, int providerId) {
        TMDB.stubFor(get(urlPathEqualTo("/3/movie/" + id)).willReturn(okJson("""
                {"id":%1$d,"title":"Film %1$d","overview":"Özet","poster_path":"/p%1$d.jpg",
                 "release_date":"1999-05-01","runtime":%2$d,"genres":[{"id":35,"name":"Komedi"}],
                 "vote_average":7.5,"unknown_field":true,
                 "watch/providers":{"results":{
                    "TR":{"flatrate":[{"provider_id":%3$d,"provider_name":"P"}]},
                    "US":{"flatrate":[{"provider_id":999,"provider_name":"US only"}]}}}}
                """.formatted(id, runtime, providerId))));
    }
}
