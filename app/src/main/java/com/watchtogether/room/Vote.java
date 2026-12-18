package com.watchtogether.room;

public record Vote(long userId, long movieId, boolean liked) {
}
