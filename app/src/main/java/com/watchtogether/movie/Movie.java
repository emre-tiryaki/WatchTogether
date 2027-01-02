package com.watchtogether.movie;

import java.util.List;

public record Movie(long id, String title, String overview, String posterUrl, Integer year,
                    List<Integer> genreIds, double rating) {

    public Movie {
        genreIds = genreIds == null ? List.of() : List.copyOf(genreIds);
    }
}
