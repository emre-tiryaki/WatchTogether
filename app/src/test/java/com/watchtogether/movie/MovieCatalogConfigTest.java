package com.watchtogether.movie;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Set;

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

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void stalledBodyDegradesToEmptyResults() throws IOException {
        // Not WireMock: its dribble delay holds back the headers too.
        HttpServer stalling = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        stalling.createContext("/", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
        });
        stalling.start();
        try {
            assertEverythingIsEmpty("http://localhost:" + stalling.getAddress().getPort());
        } finally {
            stalling.stop(0);
        }
    }

    private void assertEverythingIsEmpty(String baseUrl) {
        tmdbContext(baseUrl).withPropertyValues("tmdb.timeout=100ms").run(c -> {
            MovieCatalog catalog = c.getBean(MovieCatalog.class);
            assertThat(catalog.search("a")).isEmpty();
            assertThat(catalog.discover(Set.of(28))).isEmpty();
            assertThat(catalog.similarTo(2)).isEmpty();
            assertThat(catalog.findById(1)).isEmpty();
            assertThat(catalog.genres()).isEmpty();
        });
    }
}
