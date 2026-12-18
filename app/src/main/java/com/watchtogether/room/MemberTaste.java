package com.watchtogether.room;

import java.util.Set;

/** Taste of one room member, used to rank candidate movies. */
public record MemberTaste(Set<Integer> genres, Set<Long> liked, Set<Long> watched) {

    public MemberTaste {
        genres = genres == null ? Set.of() : Set.copyOf(genres);
        liked = liked == null ? Set.of() : Set.copyOf(liked);
        watched = watched == null ? Set.of() : Set.copyOf(watched);
    }
}
