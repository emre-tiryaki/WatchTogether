package com.watchtogether.repository;

import com.watchtogether.domain.Choice;
import com.watchtogether.domain.Room;
import com.watchtogether.domain.RoomStatus;
import com.watchtogether.domain.User;
import com.watchtogether.error.ConflictException;
import com.watchtogether.room.RoomService;
import com.watchtogether.room.RoomView;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;

/** Real PostgreSQL, configured through the same variables as a deployment. */
@Testcontainers
class PostgresPersistenceIT extends PersistenceContract {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("DATABASE_URL", POSTGRES::getJdbcUrl);
        registry.add("DATABASE_USER", POSTGRES::getUsername);
        registry.add("DATABASE_PASSWORD", POSTGRES::getPassword);
    }

    @Autowired
    private RoomService service;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TransactionTemplate transaction;

    @Test
    void migratesPostgres() {
        assertThat(jdbc.queryForObject("select version()", String.class)).startsWith("PostgreSQL 17");
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where success", Integer.class))
                .isPositive();
    }

    /** The driver sets the session time zone from the JVM, so it can differ between deployments. */
    @Test
    void instantsDoNotDependOnTheSessionTimeZone() {
        User saved = transaction.execute(tx -> {
            jdbc.execute("set local time zone 'Asia/Tokyo'");
            return newUser();
        });

        User loaded = transaction.execute(tx -> {
            jdbc.execute("set local time zone 'America/New_York'");
            return users.findById(saved.getId()).orElseThrow();
        });

        assertThat(loaded.getCreatedAt()).isCloseTo(saved.getCreatedAt(), within(1, ChronoUnit.MILLIS));
    }

    @Test
    void waitingTransactionSeesChangesOfTheLockHolder() throws Exception {
        Room room = rooms.save(newRoom(newUser()));
        User guest = newUser();

        List<Future<Integer>> sizes = runBehindRoomLock(room.getCode(),
                () -> rooms.findForUpdateByCode(room.getCode()).orElseThrow().addMember(guest),
                List.of(() -> transaction.execute(tx ->
                        rooms.findForUpdateByCode(room.getCode()).orElseThrow().getMembers().size())));

        assertThat(sizes.get(0).get()).isEqualTo(2);
    }

    @Test
    void concurrentJoinsCannotExceedMaxMembers() throws Exception {
        Room room = newRoom(newUser());
        IntStream.range(0, Room.MAX_MEMBERS - 2).forEach(i -> room.addMember(newUser()));
        rooms.save(room);
        List<Callable<RoomView>> joins = IntStream.range(0, 4).mapToObj(i -> newUser().getId())
                .<Callable<RoomView>>map(id -> () -> service.join(room.getCode(), id)).toList();

        List<Future<RoomView>> results = runBehindRoomLock(room.getCode(), () -> { }, joins);

        int joined = 0;
        for (Future<RoomView> result : results) {
            try {
                result.get();
                joined++;
            } catch (ExecutionException e) {
                assertThat(e.getCause()).isInstanceOf(ConflictException.class).hasMessage("Room is full");
            }
        }
        assertThat(joined).isEqualTo(1);
        assertThat(rooms.findByCode(room.getCode()).orElseThrow().getMembers()).hasSize(Room.MAX_MEMBERS);
    }

    @Test
    void concurrentFinalSwipesFindTheMatch() throws Exception {
        List<User> members = IntStream.range(0, 3).mapToObj(i -> newUser()).toList();
        Room room = newRoom(members.get(0));
        members.stream().skip(1).forEach(room::addMember);
        room.getDeck().add(42L);
        room.setStatus(RoomStatus.SWIPING);
        rooms.save(room);
        List<Callable<RoomStatus>> votes = members.stream().map(User::getId)
                .<Callable<RoomStatus>>map(id -> () -> service.swipe(room.getCode(), id, 42L, Choice.WANT).room().status())
                .toList();

        List<RoomStatus> statuses = new ArrayList<>();
        for (Future<RoomStatus> result : runBehindRoomLock(room.getCode(), () -> { }, votes)) {
            statuses.add(result.get());
        }

        assertThat(statuses).containsExactlyInAnyOrder(RoomStatus.SWIPING, RoomStatus.SWIPING, RoomStatus.FINISHED);
        Room finished = rooms.findByCode(room.getCode()).orElseThrow();
        assertThat(finished.getStatus()).isEqualTo(RoomStatus.FINISHED);
        assertThat(finished.getResultMovieId()).isEqualTo(42L);
        assertThat(finished.isUnanimous()).isTrue();
    }

    /**
     * Locks the room, starts the tasks, waits until PostgreSQL reports all of them blocked on a lock, then runs the
     * change and commits. The tasks overlap for certain, without relying on timing.
     */
    private <T> List<Future<T>> runBehindRoomLock(String code, Runnable change, List<Callable<T>> tasks)
            throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            List<Future<T>> results = transaction.execute(tx -> {
                rooms.findForUpdateByCode(code).orElseThrow();
                List<Future<T>> started = tasks.stream().map(pool::submit).toList();
                await().atMost(Duration.ofSeconds(20)).pollInSameThread().until(() -> blockedSessions() == tasks.size());
                change.run();
                return started;
            });
            pool.shutdown();
            assertThat(pool.awaitTermination(20, TimeUnit.SECONDS)).isTrue();
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private int blockedSessions() {
        return jdbc.queryForObject("select count(distinct pid) from pg_locks where not granted", Integer.class);
    }
}
