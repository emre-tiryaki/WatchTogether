package com.watchtogether.room;

import com.watchtogether.domain.Choice;
import com.watchtogether.domain.Swipe;
import com.watchtogether.domain.User;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Taste of one room member, used to rank candidate movies.
 *
 * @param learned what earlier votes say about a genre, from -1 (always refused) to 1 (always wanted)
 * @param voted   movies of earlier rooms, whatever the vote was
 * @param refused the part of {@code voted} they did not want
 */
public record MemberTaste(Set<Integer> genres, Set<Long> liked, Set<Long> watched,
                          Map<Integer, Double> learned, Set<Long> voted, Set<Long> refused) {

    /** Counts as this many neutral votes, so that one or two votes do not decide about a genre. */
    private static final int CAUTION = 4;

    public MemberTaste {
        genres = genres == null ? Set.of() : Set.copyOf(genres);
        liked = liked == null ? Set.of() : Set.copyOf(liked);
        watched = watched == null ? Set.of() : Set.copyOf(watched);
        learned = learned == null ? Map.of() : Map.copyOf(learned);
        voted = voted == null ? Set.of() : Set.copyOf(voted);
        refused = refused == null ? Set.of() : Set.copyOf(refused);
    }

    /** The profile alone, without earlier votes. */
    public MemberTaste(Set<Integer> genres, Set<Long> liked, Set<Long> watched) {
        this(genres, liked, watched, Map.of(), Set.of(), Set.of());
    }

    /** The profile and what the votes in earlier rooms add to it. */
    public static MemberTaste of(User user, List<Swipe> newestFirst) {
        Map<Long, Swipe> latest = new LinkedHashMap<>();
        newestFirst.forEach(vote -> latest.putIfAbsent(vote.getMovieId(), vote));

        Map<Integer, Double> sums = new HashMap<>();
        Map<Integer, Integer> counts = new HashMap<>();
        for (Swipe vote : latest.values()) {
            if (vote.getChoice() == Choice.WATCHED) {
                continue; // Says nothing about whether they liked it.
            }
            for (int genre : vote.getGenreIds()) {
                sums.merge(genre, value(vote.getChoice()), Double::sum);
                counts.merge(genre, 1, Integer::sum);
            }
        }
        Map<Integer, Double> learned = new HashMap<>();
        sums.forEach((genre, sum) -> learned.put(genre, sum / (counts.get(genre) + CAUTION)));

        Set<Long> refused = latest.values().stream().filter(vote -> vote.getChoice() == Choice.NO)
                .map(Swipe::getMovieId).collect(Collectors.toSet());
        return new MemberTaste(user.getFavoriteGenres(), user.getLikedMovies(), user.getWatchedMovies(),
                learned, latest.keySet(), refused);
    }

    private static double value(Choice choice) {
        return switch (choice) {
            case WANT -> 1;
            case MAYBE -> 0.25;
            case NO -> -1;
            case WATCHED -> 0;
        };
    }
}
