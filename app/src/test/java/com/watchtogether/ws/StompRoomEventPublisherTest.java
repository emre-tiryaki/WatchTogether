package com.watchtogether.ws;

import com.watchtogether.domain.RoomStatus;
import com.watchtogether.room.MemberView;
import com.watchtogether.room.RoomEvent;
import com.watchtogether.room.RoomView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class StompRoomEventPublisherTest {

    private static final String ROOM = "ABCDEF";
    private static final String TOPIC = "/topic/rooms/ABCDEF";

    private final SimpMessageSendingOperations messaging = mock(SimpMessageSendingOperations.class);
    private final SubscriptionRevoker revoker = mock(SubscriptionRevoker.class);
    private final StompRoomEventPublisher publisher = new StompRoomEventPublisher(messaging, revoker);

    private final RoomEvent joined = event(RoomEvent.Type.MEMBER_JOINED, ROOM);
    private final RoomEvent started = event(RoomEvent.Type.STARTED, ROOM);
    private final RoomEvent progress = event(RoomEvent.Type.PROGRESS, ROOM);

    @AfterEach
    void clearTransaction() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void sendsAfterTheCommitAndNotBefore() {
        Transaction transaction = publishInTransaction(joined);
        verifyNoInteractions(messaging);

        transaction.commit();

        verify(messaging).convertAndSend(TOPIC, joined);
    }

    @Test
    void whoLeavesGetsThatEventAndNoMore() {
        RoomEvent left = event(RoomEvent.Type.MEMBER_LEFT, ROOM);

        publisher.publish(left);

        InOrder order = inOrder(messaging, revoker);
        order.verify(messaging).convertAndSend(TOPIC, left);
        order.verify(revoker).keepOnly(TOPIC, Set.of("alice"));
    }

    @Test
    void sendsNothingAfterARollback() {
        publishInTransaction(joined).rollback();

        verifyNoInteractions(messaging);
    }

    @Test
    void sendsNothingWhenTheOutcomeOfTheCommitIsUnknown() {
        publishInTransaction(joined).complete(TransactionSynchronization.STATUS_UNKNOWN);

        verifyNoInteractions(messaging);
    }

    @Test
    void sendsAtOnceWithoutATransaction() {
        publisher.publish(joined);

        verify(messaging).convertAndSend(TOPIC, joined);
    }

    @Test
    void sendsTheEventsOfOneTransactionInOrder() {
        publishInTransaction(joined, started).commit();

        verifySentInOrder(joined, started);
    }

    /** The row lock is released by the commit, so the next request can finish before this one gets to send. */
    @Test
    void waitsForAnEarlierEventOfTheSameRoom() {
        Transaction first = publishInTransaction(joined);
        Transaction second = publishInTransaction(started);

        second.commit();
        verifyNoInteractions(messaging);
        first.commit();

        verifySentInOrder(joined, started);
    }

    @Test
    void aRollbackReleasesTheEventsBehindIt() {
        Transaction first = publishInTransaction(joined);
        publishInTransaction(started).commit();

        first.rollback();

        verify(messaging).convertAndSend(TOPIC, started);
        verifyNoMoreInteractions(messaging);
    }

    @Test
    void roomsDoNotWaitForEachOther() {
        RoomEvent other = event(RoomEvent.Type.STARTED, "GHJKLM");
        publishInTransaction(joined);

        publishInTransaction(other).commit();

        verify(messaging).convertAndSend("/topic/rooms/GHJKLM", other);
    }

    @Test
    void aFailedSendReachesNeitherTheCallerNorTheNextEvent() {
        doThrow(new MessageDeliveryException("broker down")).doNothing()
                .when(messaging).convertAndSend(anyString(), any(Object.class));

        assertThatCode(() -> publishInTransaction(joined, started).commit()).doesNotThrowAnyException();
        assertThatCode(() -> publisher.publish(progress)).doesNotThrowAnyException();

        verifySentInOrder(joined, started, progress);
    }

    private void verifySentInOrder(RoomEvent... events) {
        var order = inOrder(messaging);
        for (RoomEvent event : events) {
            order.verify(messaging).convertAndSend(TOPIC, event);
        }
        verifyNoMoreInteractions(messaging);
    }

    private Transaction publishInTransaction(RoomEvent... events) {
        TransactionSynchronizationManager.initSynchronization();
        for (RoomEvent event : events) {
            publisher.publish(event);
        }
        Transaction transaction = new Transaction(TransactionSynchronizationManager.getSynchronizations());
        TransactionSynchronizationManager.clearSynchronization();
        return transaction;
    }

    /** Runs the callbacks the way the transaction manager does. */
    private record Transaction(List<TransactionSynchronization> callbacks) {

        void commit() {
            callbacks.forEach(TransactionSynchronization::afterCommit);
            complete(TransactionSynchronization.STATUS_COMMITTED);
        }

        void rollback() {
            complete(TransactionSynchronization.STATUS_ROLLED_BACK);
        }

        void complete(int status) {
            callbacks.forEach(callback -> callback.afterCompletion(status));
        }
    }

    private static RoomEvent event(RoomEvent.Type type, String code) {
        return new RoomEvent(type, code, new RoomView(code, RoomStatus.LOBBY, "alice", List.of(new MemberView("alice", true, 0, false)),
                0, null, false, 0));
    }
}
