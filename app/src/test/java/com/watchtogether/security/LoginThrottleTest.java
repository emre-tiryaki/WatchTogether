package com.watchtogether.security;

import com.watchtogether.error.TooManyRequestsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LoginThrottleTest {

    private static final Instant START = Instant.parse("2027-01-01T00:00:00Z");

    private final Clock clock = mock(Clock.class);
    private final LoginThrottle throttle = new LoginThrottle(clock);

    @BeforeEach
    void startClock() {
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        after(Duration.ZERO);
    }

    private void after(Duration time) {
        when(clock.instant()).thenReturn(START.plus(time));
    }

    private void fail(int times) {
        for (int i = 0; i < times; i++) {
            throttle.failed("alice", "1.1.1.1");
        }
    }

    private void assertBlocked(String username) {
        assertThatThrownBy(() -> throttle.check(username, "1.1.1.1")).isInstanceOf(TooManyRequestsException.class);
    }

    private void assertOpen(String username, String address) {
        assertThatCode(() -> throttle.check(username, address)).doesNotThrowAnyException();
    }

    @Test
    void blocksAfterTooManyFailuresWhateverTheCaseOfTheName() {
        fail(LoginThrottle.MAX_FAILURES - 1);
        assertOpen("alice", "1.1.1.1");

        fail(1);

        assertBlocked("alice");
        assertBlocked(" ALICE");
    }

    @Test
    void otherUsersAndOtherAddressesAreNotBlocked() {
        fail(LoginThrottle.MAX_FAILURES);

        assertOpen("bob", "1.1.1.1");
        assertOpen("alice", "2.2.2.2"); // Otherwise anyone could lock alice out.
    }

    @Test
    void opensAgainWhenTheWindowIsOver() {
        fail(LoginThrottle.MAX_FAILURES);

        after(LoginThrottle.WINDOW);

        assertOpen("alice", "1.1.1.1");
        fail(LoginThrottle.MAX_FAILURES - 1);
        assertOpen("alice", "1.1.1.1");
    }

    @Test
    void aSuccessfulLoginStartsOver() {
        fail(LoginThrottle.MAX_FAILURES - 1);
        throttle.succeeded("alice", "1.1.1.1");
        fail(1);

        assertOpen("alice", "1.1.1.1");
    }

    @Test
    void aMissingNameIsAccepted() {
        assertThatCode(() -> throttle.failed(null, "1.1.1.1")).doesNotThrowAnyException();
        assertOpen(null, "1.1.1.1");
    }
}
