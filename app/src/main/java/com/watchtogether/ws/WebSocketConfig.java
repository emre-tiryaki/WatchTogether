package com.watchtogether.ws;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * STOMP over WebSocket at /ws, with an in-memory broker on /topic. SecurityConfig requires a login for the handshake.
 *
 * <p>Cross-site WebSocket hijacking: no allowed origins are set, so Spring accepts only handshakes from the app's own
 * origin. Browsers always send the Origin header and scripts cannot change it. The session cookie is SameSite=Lax as
 * well, so a handshake from another site carries no login. A CSRF token on CONNECT would add nothing: a page that
 * passes the origin check could read the token, and clients cannot change anything over this connection.
 * For the same reason this does not use {@code @EnableWebSocketSecurity}. It always requires that token, in the
 * masked (XOR) form, while SecurityConfig gives the frontend the plain token in a cookie.
 *
 * <p>Behind a proxy that ends TLS, the origin check needs {@code server.forward-headers-strategy}. Otherwise the app
 * sees http, the browser says https, and every handshake is answered with 403.
 */
@Configuration
@EnableWebSocketMessageBroker
class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private static final long HEARTBEAT_MILLIS = 10_000;

    private final RoomAccessInterceptor access;
    private final SubscribeReceiptInterceptor receipts;
    private final TaskScheduler scheduler;

    /** The scheduler is lazy, because it is created by the configuration that uses this one. */
    WebSocketConfig(RoomAccessInterceptor access, SubscribeReceiptInterceptor receipts,
                    @Lazy @Qualifier("messageBrokerTaskScheduler") TaskScheduler scheduler) {
        this.access = access;
        this.receipts = receipts;
        this.scheduler = scheduler;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws").addInterceptors(new LoginSession.Recorder());
    }

    /** The broker drops a client that agreed to send heartbeats and is silent for three intervals. */
    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic")
                .setHeartbeatValue(new long[]{HEARTBEAT_MILLIS, HEARTBEAT_MILLIS})
                .setTaskScheduler(scheduler);
        // Otherwise the threads of the outbound channel can swap two events on their way to one client.
        registry.setPreservePublishOrder(true);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(access, receipts);
    }
}
