package com.watchtogether.ws;

import com.watchtogether.repository.RoomRepository;
import com.watchtogether.room.RoomCodeGenerator;
import com.watchtogether.security.AppUserPrincipal;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/**
 * Decides which client frames reach the broker: members may subscribe to their room, nobody may send.
 * A rejected frame is answered with an ERROR frame, and the connection is closed.
 * Checking only the subscription is enough, because SubscriptionRevoker ends it when a member leaves the room, and the
 * end of a login closes the socket.
 */
@Component
class RoomAccessInterceptor implements ChannelInterceptor {

    private final RoomRepository rooms;

    RoomAccessInterceptor(RoomRepository rooms) {
        this.rooms = rooms;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        SimpMessageType type = SimpMessageHeaderAccessor.getMessageType(message.getHeaders());
        boolean allowed = type != null && switch (type) {
            case CONNECT, HEARTBEAT, UNSUBSCRIBE, DISCONNECT -> true;
            case SUBSCRIBE -> isLoginActive(message) && isOwnRoom(message);
            default -> false;
        };
        if (!allowed) {
            throw new MessageDeliveryException(message, "Not allowed");
        }
        return message;
    }

    private boolean isLoginActive(Message<?> message) {
        return LoginSession.isActive(SimpMessageHeaderAccessor.getSessionAttributes(message.getHeaders()));
    }

    /** The code check also rejects patterns such as /topic/rooms/*, which the broker would match against all rooms. */
    private boolean isOwnRoom(Message<?> message) {
        String destination = SimpMessageHeaderAccessor.getDestination(message.getHeaders());
        if (destination == null || !destination.startsWith(StompRoomEventPublisher.TOPIC_PREFIX)) {
            return false;
        }
        String code = destination.substring(StompRoomEventPublisher.TOPIC_PREFIX.length());
        return RoomCodeGenerator.isValid(code)
                && SimpMessageHeaderAccessor.getUser(message.getHeaders()) instanceof Authentication login
                && login.getPrincipal() instanceof AppUserPrincipal user
                && rooms.existsByCodeAndMembersUserId(code, user.id());
    }
}
