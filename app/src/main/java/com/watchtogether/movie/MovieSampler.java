package com.watchtogether.movie;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Picks movies that a new user is asked about. */
public final class MovieSampler {

    private MovieSampler() {
    }

    /**
     * At most {@code size} random movies. The given genres take turns, so that a common genre does not push out a rare
     * one. Movies without any of the genres are left out, unless no genre is given.
     */
    public static List<Movie> sample(List<Movie> movies, Collection<Integer> genreIds, int size, Random random) {
        List<Movie> open = new ArrayList<>(movies);
        Collections.shuffle(open, random);
        if (genreIds.isEmpty()) {
            return List.copyOf(open.subList(0, Math.min(size, open.size())));
        }
        Set<Movie> picked = new LinkedHashSet<>();
        int before;
        do {
            before = picked.size();
            for (int genre : genreIds) {
                if (picked.size() < size) {
                    open.stream().filter(m -> m.genreIds().contains(genre) && !picked.contains(m)).findFirst()
                            .ifPresent(picked::add);
                }
            }
        } while (picked.size() > before);
        return List.copyOf(picked);
    }
}
