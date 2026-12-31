package com.watchtogether.security;

import com.watchtogether.domain.User;
import com.watchtogether.error.TooManyRequestsException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Slows down password guessing: after MAX_FAILURES wrong passwords for one username from one address, further tries
 * are refused until WINDOW after the first of them. The address is part of the key, so that nobody can lock out
 * another user. Behind a proxy that needs {@code server.forward-headers-strategy}.
 */
@Component
public class LoginThrottle {

    public static final int MAX_FAILURES = 10;
    public static final Duration WINDOW = Duration.ofMinutes(15);
    /** From this many entries on, old ones are removed. */
    private static final int CLEANUP_SIZE = 10_000;

    private record Key(String username, String address) {
    }

    private record Failures(Instant first, int count) {
    }

    private final Clock clock;
    // shortcut: counts per app instance and forgets on restart, upgrade to a table when there are several instances.
    private final Map<Key, Failures> failures = new ConcurrentHashMap<>();

    public LoginThrottle() {
        this(Clock.systemUTC());
    }

    LoginThrottle(Clock clock) {
        this.clock = clock;
    }

    /** Call before checking the password. 429 when there were too many failures. */
    public void check(String username, String address) {
        Failures past = failures.get(key(username, address));
        if (past != null && past.count >= MAX_FAILURES && !isOver(past)) {
            throw new TooManyRequestsException("Too many login attempts, try again later");
        }
    }

    public void failed(String username, String address) {
        if (failures.size() >= CLEANUP_SIZE) {
            failures.values().removeIf(this::isOver);
        }
        failures.compute(key(username, address), (key, past) -> past == null || isOver(past)
                ? new Failures(clock.instant(), 1) : new Failures(past.first, past.count + 1));
    }

    public void succeeded(String username, String address) {
        failures.remove(key(username, address));
    }

    private boolean isOver(Failures past) {
        return !clock.instant().isBefore(past.first.plus(WINDOW));
    }

    private static Key key(String username, String address) {
        return new Key(username == null ? "" : User.usernameKey(username.trim()), address);
    }
}
