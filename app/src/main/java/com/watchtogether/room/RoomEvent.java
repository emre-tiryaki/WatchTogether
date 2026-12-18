package com.watchtogether.room;

/** Message pushed to everyone in a room. */
public record RoomEvent(Type type, String code, RoomView room) {

    public enum Type { MEMBER_JOINED, STARTED, PROGRESS, FINISHED }
}
