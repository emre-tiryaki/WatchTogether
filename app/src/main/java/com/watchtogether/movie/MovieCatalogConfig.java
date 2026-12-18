package com.watchtogether.movie;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class MovieCatalogConfig {

    private static final Logger log = LoggerFactory.getLogger(MovieCatalogConfig.class);

    /** TMDB when an API key is configured, otherwise the bundled seed catalog. */
    @Bean
    public MovieCatalog movieCatalog(@Value("${tmdb.api-key:}") String apiKey,
                                     @Value("${tmdb.base-url:https://api.themoviedb.org/3}") String baseUrl,
                                     @Value("${tmdb.language:tr-TR}") String language,
                                     RestClient.Builder builder, ObjectMapper mapper) {
        if (apiKey == null || apiKey.isBlank()) {
            log.info("No TMDB key configured, using the seed movie catalog");
            return new SeedMovieCatalog(mapper);
        }
        log.info("Using TMDB movie catalog at {}", baseUrl);
        return new TmdbMovieCatalog(builder, baseUrl, apiKey.trim(), language);
    }
}
