package com.watchtogether.ws;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.user.SimpSession;
import org.springframework.messaging.simp.user.SimpSubscription;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Ends the subscriptions of users who are no longer in a room. RoomAccessInterceptor checks the membership only when
 * a client subscribes. Uses the channel of the events, so that an event sent before still arrives.
 */
@Component
class SubscriptionRevoker {

    private final SimpUserRegistry registry;
    private final MessageChannel broker;

    SubscriptionRevoker(SimpUserRegistry registry, @Qualifier("brokerChannel") MessageChannel broker) {
        this.registry = registry;
        this.broker = broker;
    }

    void keepOnly(String destination, Set<String> usernames) {
        registry.findSubscriptions(subscription -> subscription.getDestination().equals(destination)
                        && !usernames.contains(subscription.getSession().getUser().getName()))
                .forEach(this::end);
    }

    private void end(SimpSubscription subscription) {
        SimpSession session = subscription.getSession();
        SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create(SimpMessageType.UNSUBSCRIBE);
        headers.setSessionId(session.getId());
        headers.setSubscriptionId(subscription.getId());
        broker.send(MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders()));
    }
}
