package com.watchtogether.repository;

import com.watchtogether.domain.Choice;
import com.watchtogether.domain.Room;
import com.watchtogether.domain.RoomMember;
import com.watchtogether.domain.RoomStatus;
import com.watchtogether.domain.Swipe;
import com.watchtogether.domain.User;
import com.watchtogether.room.RoomCodeGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Limit;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** What the schema and mappings must do on every supported database. Tests leave their rows behind, so names are unique. */
@SpringBootTest
abstract class PersistenceContract {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @Autowired
    UserRepository users;
    @Autowired
    RoomRepository rooms;
    @Autowired
    SwipeRepository swipes;
    @Autowired
    RoomCodeGenerator codes;

    User newUser() {
        return users.save(new User("user_" + SEQUENCE.incrementAndGet(), "hash"));
    }

    Room newRoom(User host) {
        Room room = new Room(codes.generate(rooms::existsByCode), host);
        room.addMember(host);
        return room;
    }

    @Test
    void roomWithMembersAndOrderedDeckSurvivesRoundTrip() {
        User host = newUser();
        User guest = newUser();
        Room room = newRoom(host);
        room.addMember(guest).setFinished(true);
        room.getDeck().addAll(List.of(30L, 10L, 20L));
        room.setStatus(RoomStatus.FINISHED);
        room.setResult(10L, true);
        rooms.save(room);

        Room loaded = rooms.findByCode(room.getCode()).orElseThrow();

        assertThat(loaded).isNotSameAs(room);
        assertThat(loaded.getDeck()).containsExactly(30L, 10L, 20L);
        assertThat(loaded.getHost().getUsername()).isEqualTo(host.getUsername());
        assertThat(loaded.getMembers()).extracting(m -> m.getUser().getUsername())
                .containsExactly(host.getUsername(), guest.getUsername());
        assertThat(loaded.getMembers()).extracting(RoomMember::isFinished).containsExactly(false, true);
        assertThat(loaded.getStatus()).isEqualTo(RoomStatus.FINISHED);
        assertThat(loaded.getResultMovieId()).isEqualTo(10L);
        assertThat(loaded.isUnanimous()).isTrue();
        assertThat(loaded.getCreatedAt()).isCloseTo(room.getCreatedAt(), within(1, ChronoUnit.MILLIS));
    }

    @Test
    void userTasteSurvivesRoundTrip() {
        User user = newUser();
        user.updateTaste(Set.of(28, 35), Set.of(1L, 2L), Set.of(3L));
        users.save(user);

        User loaded = users.findById(user.getId()).orElseThrow();

        assertThat(loaded.getFavoriteGenres()).containsExactlyInAnyOrder(28, 35);
        assertThat(loaded.getLikedMovies()).containsExactlyInAnyOrder(1L, 2L);
        assertThat(loaded.getWatchedMovies()).containsExactly(3L);
    }

    @Test
    void usernameIsUniqueIgnoringCase() {
        String name = newUser().getUsername();

        assertThatThrownBy(() -> users.save(new User(name, "hash")))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> users.save(new User(name.toUpperCase(Locale.ROOT), "hash")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void userIsFoundByUsernameIgnoringCase() {
        User user = newUser();
        String upperCase = user.getUsername().toUpperCase(Locale.ROOT);

        assertThat(users.findByUsernameIgnoreCase(upperCase)).get().extracting(User::getId).isEqualTo(user.getId());
        assertThat(users.existsByUsernameIgnoreCase(upperCase)).isTrue();
        assertThat(users.existsByUsernameIgnoreCase("no_such_user")).isFalse();
    }

    @Test
    void userCanBeInARoomOnlyOnce() {
        User host = newUser();
        Room room = newRoom(host);
        room.addMember(host);

        assertThatThrownBy(() -> rooms.save(room)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void userCanVoteOnlyOncePerMovieInARoom() {
        User host = newUser();
        long roomId = rooms.save(newRoom(host)).getId();
        swipes.save(new Swipe(roomId, host.getId(), 1L, Choice.WANT, List.of(28, 35)));
        swipes.save(new Swipe(roomId, host.getId(), 2L, Choice.WATCHED, List.of()));

        assertThat(swipes.findByRoomId(roomId)).extracting(Swipe::getChoice)
                .containsExactlyInAnyOrder(Choice.WANT, Choice.WATCHED);
        assertThatThrownBy(() -> swipes.save(new Swipe(roomId, host.getId(), 1L, Choice.NO, List.of())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void listsTheRoomsOfAUserNewestFirst() {
        User alice = newUser();
        User bob = newUser();
        Room old = rooms.save(newRoom(alice));
        Room shared = newRoom(bob);
        shared.addMember(alice);
        shared.setResult(7L, true);
        rooms.save(shared);
        rooms.save(newRoom(bob));

        assertThat(rooms.findRowsByMember(alice.getId(), Limit.of(10))).extracting(RoomRepository.RoomRow::getCode)
                .containsExactly(shared.getCode(), old.getCode());
        assertThat(rooms.findRowsByMember(alice.getId(), Limit.of(1))).singleElement().satisfies(row -> {
            assertThat(row.getStatus()).isEqualTo(RoomStatus.LOBBY);
            assertThat(row.getResultMovieId()).isEqualTo(7L);
            assertThat(row.getCreatedAt()).isNotNull();
        });
        assertThat(rooms.findMemberRows(List.of(shared.getCode()))).extracting(RoomRepository.MemberRow::getUsername)
                .containsExactly(bob.getUsername(), alice.getUsername());
    }

    @Test
    void aMemberCanBeRemovedAndARoomWithVotesDeleted() {
        User host = newUser();
        User guest = newUser();
        Room room = newRoom(host);
        room.addMember(guest);
        room.getDeck().add(1L);
        long id = rooms.save(room).getId();
        swipes.save(new Swipe(id, guest.getId(), 1L, Choice.WANT, List.of()));

        Room loaded = rooms.findById(id).orElseThrow();
        loaded.getMembers().remove(loaded.findMember(guest.getId()).orElseThrow());
        loaded.setHost(host);
        loaded.nextRevision();
        rooms.save(loaded);

        Room changed = rooms.findById(id).orElseThrow();
        assertThat(changed.getMembers()).hasSize(1);
        assertThat(changed.getRevision()).isEqualTo(1);
        rooms.delete(changed);
        assertThat(rooms.findById(id)).isEmpty();
        assertThat(swipes.findByRoomId(id)).isEmpty();
    }

    @Test
    void historyHasTheVotesOfTheUserInOtherRoomsNewestFirst() {
        User alice = newUser();
        long first = rooms.save(newRoom(alice)).getId();
        long second = rooms.save(newRoom(alice)).getId();
        long current = rooms.save(newRoom(alice)).getId();
        swipes.save(new Swipe(first, alice.getId(), 1L, Choice.WANT, List.of(28, 35)));
        swipes.save(new Swipe(second, alice.getId(), 2L, Choice.NO, List.of()));
        swipes.save(new Swipe(second, newUser().getId(), 3L, Choice.NO, List.of()));
        swipes.save(new Swipe(current, alice.getId(), 4L, Choice.NO, List.of()));

        List<Swipe> history = swipes.findTop200ByUserIdAndRoomIdNotOrderByIdDesc(alice.getId(), current);

        assertThat(history).extracting(Swipe::getMovieId).containsExactly(2L, 1L);
        assertThat(history).extracting(Swipe::getGenreIds).containsExactly(List.of(), List.of(28, 35));
    }
}
