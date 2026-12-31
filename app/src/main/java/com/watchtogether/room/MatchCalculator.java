package com.watchtogether.room;

import com.watchtogether.domain.Choice;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Decides when a room has found its movie. Pure logic, no I/O. */
@Component
public class MatchCalculator {

    /**
     * Returns the first movie (in deck order) every member liked. If there is none and every
     * member has finished the deck, returns the most liked movie (ties: deck order). Returns
     * empty while voting is still open, or when everyone finished and no movie got a like.
     */
    public Optional<MatchResult> evaluate(List<Long> deck, Collection<Vote> votes, int memberCount,
                                          boolean everyoneFinished) {
        if (memberCount < 1) {
            throw new IllegalArgumentException("a room needs at least one member");
        }
        Map<Long, Set<Long>> likers = new HashMap<>();
        for (Vote vote : votes) {
            if (vote.choice() == Choice.WANT && deck.contains(vote.movieId())) {
                likers.computeIfAbsent(vote.movieId(), id -> new HashSet<>()).add(vote.userId());
            }
        }

        for (long movieId : deck) {
            int likes = likes(likers, movieId);
            if (likes >= memberCount) {
                return Optional.of(new MatchResult(movieId, likes, true));
            }
        }
        if (!everyoneFinished) {
            return Optional.empty();
        }

        MatchResult best = null;
        for (long movieId : deck) {
            int likes = likes(likers, movieId);
            if (likes > 0 && (best == null || likes > best.likes())) {
                best = new MatchResult(movieId, likes, false);
            }
        }
        return Optional.ofNullable(best);
    }

    private static int likes(Map<Long, Set<Long>> likers, long movieId) {
        return likers.getOrDefault(movieId, Set.of()).size();
    }
}
