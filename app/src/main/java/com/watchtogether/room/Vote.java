package com.watchtogether.room;

import com.watchtogether.domain.Choice;

public record Vote(long userId, long movieId, Choice choice) {
}
