package com.watchtogether.room;

import com.watchtogether.movie.MovieFilters;

/** @param nextPage next catalog page to load, or {@link #NO_MORE_PAGES} */
record Room(long id, String code, String name, MovieFilters filters, int nextPage) {

    static final int NO_MORE_PAGES = 0;

    boolean hasMorePages() {
        return nextPage != NO_MORE_PAGES;
    }
}
