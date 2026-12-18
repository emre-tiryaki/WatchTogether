package com.watchtogether.room;

public record MemberView(String username, boolean host, int swipes, boolean finished) {
}
