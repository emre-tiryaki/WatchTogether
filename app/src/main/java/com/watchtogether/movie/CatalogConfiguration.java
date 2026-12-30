package com.watchtogether.movie;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import tools.jackson.databind.json.JsonMapper;

@Configuration
class CatalogConfiguration {

    @Bean
    MovieCatalog movieCatalog(TmdbProperties properties, MovieRepository movies, JsonMapper mapper) {
        return StringUtils.hasText(properties.token())
                ? new TmdbMovieCatalog(properties, movies)
                : new DemoMovieCatalog(mapper);
    }
}
