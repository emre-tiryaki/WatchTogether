package com.watchtogether.room;

import com.watchtogether.domain.RoomStatus;
import com.watchtogether.movie.Movie;

import java.time.Instant;
import java.util.List;

/** One line in the room list of a user. The result is null until the room has one. */
public record RoomSummary(String code, RoomStatus status, Instant createdAt, List<String> members, Movie result) {
}
