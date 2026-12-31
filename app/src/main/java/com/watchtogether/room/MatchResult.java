package com.watchtogether.room;

/** The movie the group picked. {@code unanimous} is true when nobody has seen or refused it. */
public record MatchResult(long movieId, boolean unanimous) {
}
