package com.watchtogether.movie;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("tmdb")
public record TmdbProperties(String baseUrl, String token) {
}
