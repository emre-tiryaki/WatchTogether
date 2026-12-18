package com.watchtogether.room;

import com.watchtogether.domain.RoomStatus;
import com.watchtogether.movie.Movie;

import java.util.List;

public record RoomView(String code, RoomStatus status, String host, List<MemberView> members, int deckSize,
                       Movie result, boolean unanimous) {
}
