package com.watchtogether.room;

import com.watchtogether.domain.RoomStatus;
import com.watchtogether.domain.User;
import com.watchtogether.error.ConflictException;
import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieCatalog;
import com.watchtogether.repository.RoomRepository;
import com.watchtogether.repository.UserRepository;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** What happens on real PostgreSQL while a start waits for the movie catalog. */
@SpringBootTest
@Testcontainers
class RoomStartIT {

    private static final int TIMEOUT_SECONDS = 10;
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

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
    private RoomRepository rooms;
    @Autowired
    private UserRepository users;
    @Autowired
    private HikariDataSource dataSource;
    @MockBean
    private MovieCatalog catalog;
    @MockBean
    private RoomEventPublisher events;

    private final List<Movie> movies = LongStream.rangeClosed(1, 30)
            .mapToObj(id -> new Movie(id, "Movie " + id, "", null, 2000, List.of(28), 5)).toList();
    private User host;
    private String code;

    @BeforeEach
    void lobbyWithTwoMembers() {
        host = newUser(Set.of(28), Set.of());
        code = service.create(host.getId()).code();
        service.join(code, newUser(Set.of(), Set.of()).getId());
    }

    private User newUser(Set<Integer> genres, Set<Long> watched) {
        User user = new User("starter_" + SEQUENCE.incrementAndGet(), "hash");
        user.updateTaste(genres, Set.of(), watched);
        return users.save(user);
    }

    @Test
    void memberWhoJoinsDuringTheFetchCountsForTheDeck() {
        User late = newUser(Set.of(35), Set.of(1L, 2L));
        List<Integer> connectionsInUse = new ArrayList<>();
        when(catalog.discover(anyCollection())).thenAnswer(inv -> {
            connectionsInUse.add(dataSource.getHikariPoolMXBean().getActiveConnections());
            // Another thread, so it needs its own connection and the room lock. It is a no-op the second time.
            CompletableFuture.supplyAsync(() -> service.join(code, late.getId())).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return movies;
        });

        RoomView started = service.start(code, host.getId());

        assertThat(connectionsInUse).hasSizeGreaterThan(1).containsOnly(0);
        assertThat(started.members()).hasSize(3);
        assertThat(rooms.findByCode(code).orElseThrow().getDeck())
                .hasSize(RoomService.DECK_SIZE).doesNotContain(1L, 2L);
        verify(catalog).discover(argThat((Collection<Integer> genres) -> genres.contains(35)));
    }

    @Test
    void concurrentStartsStartTheRoomOnce() throws Exception {
        CyclicBarrier bothFetching = new CyclicBarrier(2);
        when(catalog.discover(anyCollection())).thenAnswer(inv -> {
            bothFetching.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return movies;
        });

        List<CompletableFuture<RoomView>> starts = List.of(
                CompletableFuture.supplyAsync(() -> service.start(code, host.getId())),
                CompletableFuture.supplyAsync(() -> service.start(code, host.getId())));

        int started = 0;
        for (CompletableFuture<RoomView> start : starts) {
            try {
                assertThat(start.get(2 * TIMEOUT_SECONDS, TimeUnit.SECONDS).status()).isEqualTo(RoomStatus.SWIPING);
                started++;
            } catch (ExecutionException e) {
                assertThat(e.getCause()).isInstanceOf(ConflictException.class).hasMessage("Room has already started");
            }
        }
        assertThat(started).isEqualTo(1);
        assertThat(rooms.findByCode(code).orElseThrow().getDeck()).hasSize(RoomService.DECK_SIZE);
        verify(events, times(1)).publish(argThat(e -> e.type() == RoomEvent.Type.STARTED));
    }
}
