package com.watchtogether.ws;

import com.watchtogether.room.RoomEvent;
import com.watchtogether.room.RoomEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pushes room events to STOMP subscribers of /topic/rooms/{code} after the transaction commits, or at once when
 * there is no transaction. A rolled-back change is never sent. A failed send is only logged, because the change
 * is already saved.
 *
 * <p>Order within a room: RoomService publishes while it holds the lock on the room row, so events are queued here
 * in commit order. The commit releases that lock before this class is told about it, so a later transaction can
 * complete first. Its event then waits in the queue until the earlier one is sent or dropped.
 *
 * <p>Limits: the queue and the broker live in this process, so a second app instance would neither share the order
 * nor receive the events. Events are not stored: a client that was offline has to read the room again.
 */
@Component
public class StompRoomEventPublisher implements RoomEventPublisher {

    public static final String TOPIC_PREFIX = "/topic/rooms/";

    private static final Logger log = LoggerFactory.getLogger(StompRoomEventPublisher.class);

    private final SimpMessageSendingOperations messaging;
    /** Unsent events per room code. The map operations also serialize the work on one room. */
    private final Map<String, Queue<Entry>> queues = new ConcurrentHashMap<>();

    public StompRoomEventPublisher(SimpMessageSendingOperations messaging) {
        this.messaging = messaging;
    }

    @Override
    public void publish(RoomEvent event) {
        Entry entry = new Entry(event);
        queues.compute(event.code(), (code, queue) -> {
            Queue<Entry> entries = queue == null ? new ArrayDeque<>() : queue;
            entries.add(entry);
            return entries;
        });
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            complete(entry, true);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                complete(entry, status == STATUS_COMMITTED);
            }
        });
    }

    private void complete(Entry entry, boolean committed) {
        queues.computeIfPresent(entry.event.code(), (code, queue) -> {
            entry.state = committed ? State.COMMITTED : State.DROPPED;
            while (!queue.isEmpty() && queue.peek().state != State.OPEN) {
                Entry next = queue.poll();
                if (next.state == State.COMMITTED) {
                    send(next.event);
                }
            }
            return queue.isEmpty() ? null : queue;
        });
    }

    private void send(RoomEvent event) {
        try {
            messaging.convertAndSend(TOPIC_PREFIX + event.code(), event);
        } catch (RuntimeException e) {
            log.error("Could not send {} to room {}", event.type(), event.code(), e);
        }
    }

    private enum State { OPEN, COMMITTED, DROPPED }

    private static final class Entry {

        private final RoomEvent event;
        private State state = State.OPEN;

        private Entry(RoomEvent event) {
            this.event = event;
        }
    }
}
