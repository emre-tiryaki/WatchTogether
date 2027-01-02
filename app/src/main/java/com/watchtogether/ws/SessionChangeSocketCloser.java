package com.watchtogether.ws;

import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionIdListener;
import org.apache.tomcat.websocket.server.Constants;
import org.apache.tomcat.websocket.server.WsServerContainer;
import org.springframework.stereotype.Component;

/**
 * Closes the WebSockets of an HTTP session when a new login changes the session id. Tomcat itself closes them when
 * the session ends (logout or timeout), but it finds them by the id the session had during the handshake. Without
 * this, a socket opened before the second login would survive the logout, with the first user's access.
 */
@Component
class SessionChangeSocketCloser implements HttpSessionIdListener {

    @Override
    public void sessionIdChanged(HttpSessionEvent event, String oldSessionId) {
        Object container = event.getSession().getServletContext()
                .getAttribute(Constants.SERVER_CONTAINER_SERVLET_CONTEXT_ATTRIBUTE);
        ((WsServerContainer) container).closeAuthenticatedSession(oldSessionId);
    }
}
