package com.watchtogether.ws;

import com.watchtogether.repository.RoomRepository;
import com.watchtogether.security.AppUserPrincipal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.security.Principal;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RoomAccessInterceptorTest {

    private static final String TOPIC = "/topic/rooms/ABCDEF";
    private static final Principal ALICE = login(1, "alice");

    private final RoomRepository rooms = mock(RoomRepository.class);
    private final RoomAccessInterceptor interceptor = new RoomAccessInterceptor(rooms);
    private final MockHttpSession session = new MockHttpSession();
    private final Map<String, Object> socketAttributes = handshake(session.getId());

    @Test
    void aMemberMaySubscribe() {
        when(rooms.existsByCodeAndMembersUserId("ABCDEF", 1)).thenReturn(true);

        assertAllowed(frame(StompCommand.SUBSCRIBE, TOPIC, ALICE));
    }

    @Test
    void aNonMemberMayNotSubscribe() {
        when(rooms.existsByCodeAndMembersUserId("ABCDEF", 1)).thenReturn(true);

        assertRejected(frame(StompCommand.SUBSCRIBE, TOPIC, login(2, "bob")));
    }

    @Test
    void anAnonymousClientMayNotSubscribe() {
        allowEveryRoom();

        assertRejected(frame(StompCommand.SUBSCRIBE, TOPIC, null));
    }

    @Test
    void aSocketMayNotSubscribeAfterItsLoginSessionEnded() {
        allowEveryRoom();

        session.invalidate();

        assertRejected(frame(StompCommand.SUBSCRIBE, TOPIC, ALICE));
    }

    @Test
    void aSocketMayNotSubscribeAfterAnotherLoginInItsSession() {
        allowEveryRoom();

        session.changeSessionId();

        assertRejected(frame(StompCommand.SUBSCRIBE, TOPIC, ALICE));
    }

    /** The session already has its new id when the handshake is seen, but the user is still the previous one. */
    @Test
    void aSocketMayNotSubscribeWhenAnotherLoginCameDuringItsHandshake() {
        allowEveryRoom();
        socketAttributes.putAll(handshake("id-before-the-login"));

        assertRejected(frame(StompCommand.SUBSCRIBE, TOPIC, ALICE));
    }

    @Test
    void aSocketWithoutALoginSessionMayNotSubscribe() {
        allowEveryRoom();
        socketAttributes.clear();

        assertRejected(frame(StompCommand.SUBSCRIBE, TOPIC, ALICE));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "/topic", "/topic/**", "/topic/rooms", "/topic/rooms/", "/topic/rooms/*",
            "/topic/rooms/**", "/topic/rooms/??????", "/topic/rooms/ABCDE?", "/topic/rooms/{code}",
            "/topic/*/ABCDEF", "/topic/rooms/abcdef", "/topic/rooms/ABCDE", "/topic/rooms/ABCDEFG",
            "/topic/rooms/ABCDE0", "/topic/rooms/ABCDEF/", "/topic/rooms/ABCDEF/x", " /topic/rooms/ABCDEF",
            "/topic/other/ABCDEF", "/user/queue/x", "/queue/ABCDEF", "/app/ABCDEF"})
    void otherDestinationsAreRejected(String destination) {
        allowEveryRoom();

        assertRejected(frame(StompCommand.SUBSCRIBE, destination, ALICE));
    }

    @ParameterizedTest
    @EnumSource(names = {"SEND", "MESSAGE", "ACK", "NACK", "BEGIN", "COMMIT", "ABORT", "CONNECTED", "RECEIPT", "ERROR"})
    void clientsMayNotSendAnything(StompCommand command) {
        allowEveryRoom();

        assertRejected(frame(command, TOPIC, ALICE));
    }

    @ParameterizedTest
    @EnumSource(names = {"CONNECT", "STOMP", "UNSUBSCRIBE", "DISCONNECT"})
    void connectionFramesPass(StompCommand command) {
        assertAllowed(frame(command, null, ALICE));
    }

    @Test
    void heartbeatsPass() {
        assertAllowed(MessageBuilder.createMessage(new byte[0],
                StompHeaderAccessor.createForHeartbeat().getMessageHeaders()));
    }

    private void allowEveryRoom() {
        when(rooms.existsByCodeAndMembersUserId(any(), anyLong())).thenReturn(true);
    }

    private void assertAllowed(Message<?> frame) {
        assertThat(interceptor.preSend(frame, mock(MessageChannel.class))).isSameAs(frame);
    }

    private void assertRejected(Message<?> frame) {
        assertThatThrownBy(() -> interceptor.preSend(frame, mock(MessageChannel.class)))
                .isInstanceOf(MessageDeliveryException.class)
                .hasMessage("Not allowed");
    }

    private Map<String, Object> handshake(String requestedSessionId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        request.setRequestedSessionId(requestedSessionId);
        Map<String, Object> attributes = new HashMap<>();
        new LoginSession.Recorder().beforeHandshake(new ServletServerHttpRequest(request), null, null, attributes);
        return attributes;
    }

    private Message<byte[]> frame(StompCommand command, String destination, Principal user) {
        StompHeaderAccessor headers = StompHeaderAccessor.create(command);
        if (destination != null) {
            headers.setDestination(destination);
        }
        headers.setUser(user);
        headers.setSessionAttributes(socketAttributes);
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }

    private static Principal login(long id, String username) {
        AppUserPrincipal user = new AppUserPrincipal(id, username, "hash");
        return UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
    }
}
