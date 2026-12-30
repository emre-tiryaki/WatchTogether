package com.watchtogether.ws;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * The HTTP session a WebSocket was opened with, to check that its login still counts. Tomcat and
 * SessionChangeSocketCloser close the sockets of a login that is over, but they miss a socket whose handshake is
 * still running, because Tomcat registers it only afterwards. Tomcat reads no frame before that, so a check on
 * SUBSCRIBE catches the changes they missed.
 *
 * @param id the id the browser sent, which a second login replaces
 */
record LoginSession(HttpSession session, String id) {

    private static final String ATTRIBUTE = LoginSession.class.getName();

    static boolean isActive(Map<String, Object> socketAttributes) {
        return socketAttributes != null
                && socketAttributes.get(ATTRIBUTE) instanceof LoginSession login
                && login.isActive();
    }

    private boolean isActive() {
        try {
            session.getCreationTime(); // The servlet API has no isValid(), but this throws when the session has ended.
            return session.getId().equals(id);
        } catch (IllegalStateException e) {
            return false;
        }
    }

    /** Stores the session in the attributes of the socket. */
    static class Recorder implements HandshakeInterceptor {

        @Override
        public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                       WebSocketHandler handler, Map<String, Object> attributes) {
            HttpServletRequest http = ((ServletServerHttpRequest) request).getServletRequest();
            HttpSession session = http.getSession(false);
            if (session != null) { // Null when a logout has just ended it. Then no SUBSCRIBE is accepted.
                attributes.put(ATTRIBUTE, new LoginSession(session, http.getRequestedSessionId()));
            }
            return true;
        }

        @Override
        public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler handler, Exception exception) {
        }
    }
}
