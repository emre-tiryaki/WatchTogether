package com.watchtogether.movie;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

class MovieCatalogConfigTest {

    @RegisterExtension
    static final WireMockExtension tmdb = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    /** Uses the conversion service of a real Boot application, so durations bind as in production. */
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withInitializer(c -> c.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class,
                    HttpMessageConvertersAutoConfiguration.class, RestClientAutoConfiguration.class))
            .withUserConfiguration(MovieCatalogConfig.class);

    private static ResponseDefinitionBuilder movies() {
        return okJson("""
                {"id":1,"title":"A","results":[{"id":1,"title":"A"}],"genres":[{"id":28,"name":"Aksiyon"}]}""");
    }

    private ApplicationContextRunner tmdbContext(String baseUrl) {
        return context.withPropertyValues("tmdb.api-key=KEY", "tmdb.base-url=" + baseUrl);
    }

    @Test
    void withoutKeyTheSeedCatalogIsUsed() {
        context.run(c -> assertThat(c.getBean(MovieCatalog.class)).isInstanceOf(SeedMovieCatalog.class));
    }

    @Test
    void tmdbAnswersWithinTheDefaultTimeout() {
        tmdb.stubFor(any(anyUrl()).willReturn(movies()));

        tmdbContext(tmdb.baseUrl()).run(c -> assertThat(c.getBean(MovieCatalog.class).search("a")).hasSize(1));
    }

    @Test
    void slowResponseDegradesToEmptyResults() {
        tmdb.stubFor(any(anyUrl()).willReturn(movies().withFixedDelay(1000)));

        assertEverythingIsEmpty(tmdb.baseUrl());
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 500, 503})
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void stalledBodyDegradesToEmptyResults(int status) throws IOException {
        // Not WireMock: its dribble delay holds back the headers too.
        AtomicInteger requests = new AtomicInteger();
        HttpServer stalling = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        stalling.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, 100);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
        });
        stalling.start();
        try {
            String baseUrl = "http://localhost:" + stalling.getAddress().getPort();
            assertEverythingIsEmpty(baseUrl);

            requests.set(0);
            tmdbContext(baseUrl).withPropertyValues("tmdb.timeout=100ms").run(c -> {
                MovieCatalog catalog = c.getBean(MovieCatalog.class);
                assertThat(catalog.findById(1)).isEmpty();
                assertThat(catalog.similarTo(1)).isEmpty();
            });
            assertThat(requests).as("no second wait right after a timeout").hasValue(1);
        } finally {
            stalling.stop(0);
        }
    }

    private void assertEverythingIsEmpty(String baseUrl) {
        // A new catalog per call: after one timeout a catalog answers without asking TMDB.
        List<Function<MovieCatalog, Object>> calls = List.of(
                catalog -> catalog.search("a"),
                catalog -> catalog.discover(Set.of(28)),
                catalog -> catalog.similarTo(2),
                catalog -> catalog.findById(1).stream().toList(),
                MovieCatalog::genres);
        calls.forEach(call -> tmdbContext(baseUrl).withPropertyValues("tmdb.timeout=100ms")
                .run(c -> assertThat(call.apply(c.getBean(MovieCatalog.class))).isEqualTo(List.of())));
    }
}
