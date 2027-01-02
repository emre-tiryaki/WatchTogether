package com.watchtogether.room;

import com.watchtogether.domain.RoomStatus;
import com.watchtogether.movie.Movie;

import java.util.List;

/** @param revision grows with every change of the room */
public record RoomView(String code, RoomStatus status, String host, List<MemberView> members, int deckSize,
                       Movie result, boolean unanimous, long revision) {
}
