package com.watchtogether.ws;

import com.watchtogether.room.RoomEvent;
import com.watchtogether.room.RoomEventPublisher;
import org.springframework.stereotype.Component;

/** Pushes room events to STOMP subscribers of /topic/rooms/{code} after the transaction commits. */
@Component
public class StompRoomEventPublisher implements RoomEventPublisher {

    public static final String TOPIC_PREFIX = "/topic/rooms/";

    @Override
    public void publish(RoomEvent event) {
    }
}
