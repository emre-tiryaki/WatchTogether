package com.watchtogether.room;

/** The movie the group picked. {@code unanimous} is true when every member liked it. */
public record MatchResult(long movieId, int likes, boolean unanimous) {
}
