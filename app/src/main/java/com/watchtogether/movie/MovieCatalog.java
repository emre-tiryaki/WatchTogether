package com.watchtogether.movie;

import java.util.List;

public interface MovieCatalog {

    record Option(int id, String name) {
    }

    record Options(List<Option> genres, List<Option> providers, boolean demo) {
    }

    record Page(List<Movie> movies, boolean hasMore) {
    }

    Options options();

    /** @param page 1-based page number */
    Page discover(MovieFilters filters, int page);
}
