package com.watchtogether.ws;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ExecutorChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

/**
 * Answers a SUBSCRIBE that has a receipt header, once the subscription is active. The simple broker ignores that
 * header, but without the answer a client cannot tell from when on it receives every event.
 */
@Component
class SubscribeReceiptInterceptor implements ExecutorChannelInterceptor {

    private final MessageChannel toClient;

    /** Lazy, because the channels are created with the configuration that uses this interceptor. */
    SubscribeReceiptInterceptor(@Lazy @Qualifier("clientOutboundChannel") MessageChannel toClient) {
        this.toClient = toClient;
    }

    @Override
    public void afterMessageHandled(Message<?> message, MessageChannel channel, MessageHandler handler,
                                    Exception ex) {
        StompHeaderAccessor frame = StompHeaderAccessor.wrap(message);
        if (ex != null || !(handler instanceof SimpleBrokerMessageHandler)
                || frame.getCommand() != StompCommand.SUBSCRIBE || frame.getReceipt() == null) {
            return;
        }
        StompHeaderAccessor receipt = StompHeaderAccessor.create(StompCommand.RECEIPT);
        receipt.setReceiptId(frame.getReceipt());
        receipt.setSessionId(frame.getSessionId());
        toClient.send(MessageBuilder.createMessage(new byte[0], receipt.getMessageHeaders()));
    }
}
