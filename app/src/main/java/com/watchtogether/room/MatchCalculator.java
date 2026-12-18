package com.watchtogether.room;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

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
        throw new UnsupportedOperationException("not implemented");
    }
}
