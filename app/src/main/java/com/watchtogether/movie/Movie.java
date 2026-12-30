package com.watchtogether.movie;

import java.util.Set;

public record Movie(
        int id,
        String title,
        String overview,
        String posterPath,
        Integer year,
        Integer runtime,
        Set<Integer> genreIds,
        Set<Integer> providerIds,
        double rating) {
}
