package com.watchtogether.room;

import com.watchtogether.domain.Choice;
import com.watchtogether.domain.Room;
import com.watchtogether.domain.RoomStatus;
import com.watchtogether.domain.Swipe;
import com.watchtogether.domain.User;
import com.watchtogether.error.BadRequestException;
import com.watchtogether.error.ConflictException;
import com.watchtogether.error.ForbiddenException;
import com.watchtogether.error.NotFoundException;
import com.watchtogether.error.ServiceUnavailableException;
import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieCatalog;
import com.watchtogether.repository.RoomRepository;
import com.watchtogether.repository.SwipeRepository;
import com.watchtogether.repository.UserRepository;
import com.watchtogether.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.domain.Limit;
import org.springframework.transaction.support.TransactionOperations;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongFunction;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RoomServiceTest {

    private static final String CODE = "ABCDEF";

    private final RoomRepository rooms = mock(RoomRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final SwipeRepository swipes = mock(SwipeRepository.class);
    private final MovieCatalog catalog = mock(MovieCatalog.class);
    private final RoomCodeGenerator codes = mock(RoomCodeGenerator.class);
    private final List<RoomEvent> published = new ArrayList<>();
    private final List<Swipe> storedSwipes = new ArrayList<>();
    private final Map<String, Room> storedRooms = new HashMap<>();
    private final Map<Long, Movie> movies = new HashMap<>();

    private RoomService service;
    private User alice;
    private User bob;
    private User carol;

    @BeforeEach
    void setUp() {
        service = new RoomService(rooms, users, swipes, catalog, new RecommendationEngine(() -> 0), new MatchCalculator(),
                codes, published::add, TransactionOperations.withoutTransaction());

        alice = user(1, "alice");
        bob = user(2, "bob");
        carol = user(3, "carol");

        when(codes.generate(any())).thenReturn(CODE);
        when(rooms.save(any(Room.class))).thenAnswer(inv -> {
            Room r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(100L + storedRooms.size());
            }
            storedRooms.put(r.getCode(), r);
            return r;
        });
        when(rooms.findByCode(anyString())).thenAnswer(inv -> Optional.ofNullable(storedRooms.get(inv.<String>getArgument(0))));
        when(rooms.findForUpdateByCode(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(storedRooms.get(inv.<String>getArgument(0))));
        when(rooms.existsByCode(anyString())).thenAnswer(inv -> storedRooms.containsKey(inv.<String>getArgument(0)));

        when(swipes.save(any(Swipe.class))).thenAnswer(inv -> {
            storedSwipes.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
        when(swipes.findByRoomId(anyLong())).thenAnswer(inv -> storedSwipes.stream()
                .filter(s -> s.getRoomId().equals(inv.getArgument(0))).toList());
        when(swipes.findByRoomIdAndUserId(anyLong(), anyLong())).thenAnswer(inv -> storedSwipes.stream()
                .filter(s -> s.getRoomId().equals(inv.getArgument(0)) && s.getUserId().equals(inv.getArgument(1)))
                .toList());
        when(swipes.existsByRoomIdAndUserIdAndMovieId(anyLong(), anyLong(), anyLong())).thenAnswer(inv -> storedSwipes
                .stream().anyMatch(s -> s.getRoomId().equals(inv.getArgument(0))
                        && s.getUserId().equals(inv.getArgument(1)) && s.getMovieId().equals(inv.getArgument(2))));

        LongStream.rangeClosed(1, 30).forEach(id -> movies.put(id, new Movie(id, "Movie " + id, "", null, 2000,
                List.of(28), id / 10.0)));
        when(catalog.discover(anyCollection())).thenAnswer(inv -> new ArrayList<>(movies.values()));
        when(catalog.similarTo(anyLong())).thenReturn(List.of());
        when(catalog.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(movies.get(inv.<Long>getArgument(0))));
        when(catalog.findByIdOrFail(anyLong())).thenCallRealMethod();
    }

    private User user(long id, String name) {
        User u = new User(name, "hash");
        u.setId(id);
        when(users.findById(id)).thenReturn(Optional.of(u));
        return u;
    }

    private Room roomWith(User... members) {
        service.create(members[0].getId());
        for (int i = 1; i < members.length; i++) {
            service.join(CODE, members[i].getId());
        }
        published.clear();
        return storedRooms.get(CODE);
    }

    private Room startedRoomWith(User... members) {
        Room room = roomWith(members);
        service.start(CODE, members[0].getId());
        published.clear();
        return room;
    }

    private SwipeOutcome voteForAll(Room room, User user, LongFunction<Choice> choice) {
        SwipeOutcome last = null;
        for (long movie : List.copyOf(room.getDeck())) {
            last = service.swipe(CODE, user.getId(), movie, choice.apply(movie));
        }
        return last;
    }

    private List<RoomEvent.Type> eventTypes() {
        return published.stream().map(RoomEvent::type).toList();
    }

    @Nested
    class Create {

        @Test
        void creatorBecomesHostAndOnlyMember() {
            RoomView view = service.create(alice.getId());

            assertThat(view.code()).isEqualTo(CODE);
            assertThat(view.status()).isEqualTo(RoomStatus.LOBBY);
            assertThat(view.host()).isEqualTo("alice");
            assertThat(view.members()).extracting(MemberView::username).containsExactly("alice");
            assertThat(view.members().get(0).host()).isTrue();
            assertThat(view.result()).isNull();
            verify(rooms).save(any(Room.class));
        }

        @Test
        void unknownUserIsRejected() {
            assertThatThrownBy(() -> service.create(999)).isInstanceOf(NotFoundException.class);
        }
    }

    @Nested
    class Join {

        @Test
        void addsMemberAndNotifiesRoom() {
            service.create(alice.getId());
            published.clear();

            RoomView view = service.join(CODE, bob.getId());

            assertThat(view.members()).extracting(MemberView::username).containsExactly("alice", "bob");
            assertThat(view.members().get(1).host()).isFalse();
            assertThat(eventTypes()).containsExactly(RoomEvent.Type.MEMBER_JOINED);
        }

        @Test
        void codeIsCaseAndWhitespaceInsensitive() {
            service.create(alice.getId());

            RoomView view = service.join("  abcdef ", bob.getId());

            assertThat(view.members()).hasSize(2);
        }

        @Test
        void joiningTwiceIsANoOp() {
            roomWith(alice, bob);

            RoomView view = service.join(CODE, bob.getId());

            assertThat(view.members()).hasSize(2);
            assertThat(published).isEmpty();
        }

        @Test
        void unknownRoomIsNotFound() {
            assertThatThrownBy(() -> service.join("ZZZZZZ", bob.getId())).isInstanceOf(NotFoundException.class);
        }

        @Test
        void malformedCodeIsNotFound() {
            assertThatThrownBy(() -> service.join("<script>", bob.getId())).isInstanceOf(NotFoundException.class);
            assertThatThrownBy(() -> service.join(null, bob.getId())).isInstanceOf(NotFoundException.class);
        }

        @Test
        void fullRoomIsConflict() {
            service.create(alice.getId());
            for (long id = 10; id < 10 + Room.MAX_MEMBERS - 1; id++) {
                service.join(CODE, user(id, "user" + id).getId());
            }

            assertThatThrownBy(() -> service.join(CODE, bob.getId())).isInstanceOf(ConflictException.class);
        }

        @Test
        void startedRoomIsConflict() {
            startedRoomWith(alice, bob);

            assertThatThrownBy(() -> service.join(CODE, carol.getId())).isInstanceOf(ConflictException.class);
        }

        @Test
        void memberCanStillCallJoinAfterStart() {
            startedRoomWith(alice, bob);

            assertThat(service.join(CODE, bob.getId()).status()).isEqualTo(RoomStatus.SWIPING);
        }
    }

    @Nested
    class Start {

        @Test
        void hostStartsAndDeckIsBuilt() {
            roomWith(alice, bob);

            RoomView view = service.start(CODE, alice.getId());

            assertThat(view.status()).isEqualTo(RoomStatus.SWIPING);
            assertThat(view.deckSize()).isEqualTo(RoomService.DECK_SIZE);
            assertThat(storedRooms.get(CODE).getDeck()).hasSize(RoomService.DECK_SIZE).doesNotHaveDuplicates();
            assertThat(eventTypes()).containsExactly(RoomEvent.Type.STARTED);
        }

        @Test
        void deckSkipsMoviesWatchedByMembers() {
            bob.updateTaste(Set.of(28), Set.of(), Set.of(30L, 29L));
            roomWith(alice, bob);

            service.start(CODE, alice.getId());

            assertThat(storedRooms.get(CODE).getDeck()).doesNotContain(30L, 29L).startsWith(28L);
        }

        @Test
        void candidatesComeFromGenresAndLikedMovies() {
            alice.updateTaste(Set.of(28, 35), Set.of(5L), Set.of());
            bob.updateTaste(Set.of(18), Set.of(), Set.of());
            roomWith(alice, bob);

            service.start(CODE, alice.getId());

            // One call each, so that a popular genre of one member cannot push out the others.
            verify(catalog).discover(Set.of(28, 35));
            verify(catalog).discover(Set.of(18));
            verify(catalog, times(2)).discover(anyCollection());
            verify(catalog).similarTo(5L);
            verify(catalog).findById(5L);
        }

        @Test
        void moviesOfAnyGenreAreUsedWhenNobodyHasFavorites() {
            roomWith(alice, bob);

            service.start(CODE, alice.getId());

            verify(catalog).discover(Set.of());
        }

        @Test
        void earlierVotesChangeTheDeck() {
            when(swipes.findTop200ByUserIdAndRoomIdNotOrderByIdDesc(eq(alice.getId()), anyLong())).thenReturn(
                    LongStream.rangeClosed(21, 30).mapToObj(id -> new Swipe(1L, alice.getId(), id, Choice.NO,
                            List.of())).toList());
            roomWith(alice, bob);

            service.start(CODE, alice.getId());

            assertThat(storedRooms.get(CODE).getDeck())
                    .containsExactlyInAnyOrderElementsOf(LongStream.rangeClosed(1, 20).boxed().toList());
        }

        @Test
        void looksUpALimitedNumberOfLikedMovies() {
            Set<Long> aliceLikes = LongStream.rangeClosed(1, 100).boxed().collect(Collectors.toSet());
            alice.updateTaste(Set.of(), aliceLikes, Set.of());
            bob.updateTaste(Set.of(), Set.of(100L, 200L), Set.of());
            roomWith(alice, bob);

            service.start(CODE, alice.getId());

            verify(catalog, times(RoomService.MAX_LIKED_LOOKUPS)).similarTo(anyLong());
            verify(catalog, times(RoomService.MAX_LIKED_LOOKUPS)).findById(anyLong());
            verify(catalog).similarTo(100L); // liked by both
            verify(catalog).similarTo(200L); // one member with many likes must not push out the others
        }

        @Test
        void aStartThatCannotSucceedMakesNoCatalogCalls() {
            roomWith(alice);

            assertThatThrownBy(() -> service.start(CODE, alice.getId())).isInstanceOf(ConflictException.class);
            verifyNoInteractions(catalog);
        }

        @Test
        void fetchesMoviesAgainOnlyOnceWhenTastesKeepChanging() {
            roomWith(alice, bob);
            AtomicLong nextWatched = new AtomicLong(30);
            when(catalog.discover(anyCollection())).thenAnswer(inv -> {
                bob.getWatchedMovies().add(nextWatched.getAndDecrement());
                return new ArrayList<>(movies.values());
            });

            service.start(CODE, alice.getId());

            verify(catalog, times(2)).discover(anyCollection());
            assertThat(storedRooms.get(CODE).getDeck()).startsWith(28L);
        }

        @Test
        void onlyHostCanStart() {
            roomWith(alice, bob);

            assertThatThrownBy(() -> service.start(CODE, bob.getId())).isInstanceOf(ForbiddenException.class);
        }

        @Test
        void needsAtLeastTwoMembers() {
            roomWith(alice);

            assertThatThrownBy(() -> service.start(CODE, alice.getId())).isInstanceOf(ConflictException.class);
        }

        @Test
        void cannotStartTwice() {
            startedRoomWith(alice, bob);

            assertThatThrownBy(() -> service.start(CODE, alice.getId())).isInstanceOf(ConflictException.class);
        }

        @Test
        void failsWhenCatalogHasNoMovies() {
            movies.clear();
            roomWith(alice, bob);

            assertThatThrownBy(() -> service.start(CODE, alice.getId())).isInstanceOf(ConflictException.class);
            assertThat(storedRooms.get(CODE).getStatus()).isEqualTo(RoomStatus.LOBBY);
        }
    }

    @Nested
    class Read {

        @Test
        void memberSeesRoom() {
            roomWith(alice, bob);

            assertThat(service.get(CODE, bob.getId()).code()).isEqualTo(CODE);
        }

        @Test
        void outsiderIsForbidden() {
            roomWith(alice, bob);

            assertThatThrownBy(() -> service.get(CODE, carol.getId())).isInstanceOf(ForbiddenException.class);
        }

        @Test
        void deckBeforeStartIsConflict() {
            roomWith(alice, bob);

            assertThatThrownBy(() -> service.remainingDeck(CODE, alice.getId())).isInstanceOf(ConflictException.class);
        }

        @Test
        void remainingDeckSkipsSwipedMoviesAndKeepsOrder() {
            startedRoomWith(alice, bob);
            List<Movie> deck = service.remainingDeck(CODE, alice.getId());
            service.swipe(CODE, alice.getId(), deck.get(0).id(), Choice.NO);

            assertThat(service.remainingDeck(CODE, alice.getId())).isEqualTo(deck.subList(1, deck.size()));
            assertThat(service.remainingDeck(CODE, bob.getId())).hasSize(deck.size());
        }

        @Test
        void everyMemberSeesTheSameMoviesInTheirOwnOrder() {
            LongStream.rangeClosed(16, 30).forEach(id -> movies.put(id, new Movie(id, "Drama", "", null, 2000,
                    List.of(18), 5)));
            alice.updateTaste(Set.of(28), Set.of(), Set.of());
            bob.updateTaste(Set.of(18), Set.of(), Set.of());
            startedRoomWith(alice, bob);

            List<Movie> forAlice = service.remainingDeck(CODE, alice.getId());
            List<Movie> forBob = service.remainingDeck(CODE, bob.getId());

            assertThat(forAlice).containsExactlyInAnyOrderElementsOf(forBob);
            assertThat(forAlice.get(0).genreIds()).containsExactly(28);
            assertThat(forBob.get(0).genreIds()).containsExactly(18);
        }

        @Test
        void deckIsUnavailableWhileAnOpenMovieCannotBeLoaded() {
            Room room = startedRoomWith(alice, bob);
            long first = room.getDeck().get(0);
            service.swipe(CODE, alice.getId(), first, Choice.NO);
            doThrow(new ServiceUnavailableException("down")).when(catalog).findByIdOrFail(first);

            assertThatThrownBy(() -> service.remainingDeck(CODE, bob.getId()))
                    .isInstanceOf(ServiceUnavailableException.class);
            // Alice has voted for that movie, so she does not need it.
            assertThat(service.remainingDeck(CODE, alice.getId())).hasSize(room.getDeck().size() - 1);
        }

        @Test
        void deckSkipsAMovieThatNoLongerExists() {
            Room room = startedRoomWith(alice, bob);
            long removed = room.getDeck().get(0);
            movies.remove(removed);

            assertThat(service.remainingDeck(CODE, alice.getId())).extracting(Movie::id)
                    .containsExactlyInAnyOrderElementsOf(room.getDeck().subList(1, room.getDeck().size()));
        }

        @Test
        void outsiderCannotSeeDeck() {
            startedRoomWith(alice, bob);

            assertThatThrownBy(() -> service.remainingDeck(CODE, carol.getId()))
                    .isInstanceOf(ForbiddenException.class);
        }
    }

    @Nested
    class Leave {

        @Test
        void aMemberLeavesTheLobby() {
            Room room = roomWith(alice, bob);

            service.removeMember(CODE, bob.getId(), "bob");

            assertThat(room.findMember(bob.getId())).isEmpty();
            assertThat(eventTypes()).containsExactly(RoomEvent.Type.MEMBER_LEFT);
            assertThat(published.get(0).room().members()).extracting(MemberView::username).containsExactly("alice");
        }

        @Test
        void theHostRemovesAnotherMember() {
            Room room = roomWith(alice, bob, carol);

            service.removeMember(CODE, alice.getId(), "BOB");

            assertThat(room.getMembers()).extracting(m -> m.getUser().getUsername()).containsExactly("alice", "carol");
        }

        @Test
        void othersCannotRemoveAnyone() {
            Room room = roomWith(alice, bob, carol);

            assertThatThrownBy(() -> service.removeMember(CODE, bob.getId(), "carol"))
                    .isInstanceOf(ForbiddenException.class);
            assertThatThrownBy(() -> service.removeMember(CODE, user(9, "mallory").getId(), "mallory"))
                    .isInstanceOf(ForbiddenException.class);
            assertThat(room.getMembers()).hasSize(3);
        }

        @Test
        void removingSomeoneWhoIsNotThereIsNotFound() {
            roomWith(alice, bob);

            assertThatThrownBy(() -> service.removeMember(CODE, alice.getId(), "carol"))
                    .isInstanceOf(NotFoundException.class);
        }

        @Test
        void theNextMemberBecomesHostWhenTheHostLeaves() {
            roomWith(alice, bob, carol);

            service.removeMember(CODE, alice.getId(), "alice");

            assertThat(published.get(0).room().host()).isEqualTo("bob");
            assertThat(service.start(CODE, bob.getId()).status()).isEqualTo(RoomStatus.SWIPING);
        }

        @Test
        void aRoomWithoutMembersIsDeleted() {
            Room room = roomWith(alice);

            service.removeMember(CODE, alice.getId(), "alice");

            verify(rooms).delete(room);
            assertThat(published).isEmpty();
        }

        @Test
        void theVoteFinishesWhenTheLastOpenMemberLeaves() {
            Room room = startedRoomWith(alice, bob, carol);
            long favorite = room.getDeck().get(3);
            service.swipe(CODE, carol.getId(), favorite, Choice.NO); // Does not count after she left.
            voteForAll(room, alice, movie -> movie == favorite ? Choice.WANT : Choice.MAYBE);
            voteForAll(room, bob, movie -> Choice.MAYBE);
            published.clear();

            service.removeMember(CODE, alice.getId(), "carol");

            assertThat(eventTypes()).containsExactly(RoomEvent.Type.FINISHED);
            assertThat(room.getStatus()).isEqualTo(RoomStatus.FINISHED);
            assertThat(room.getResultMovieId()).isEqualTo(favorite);
            assertThat(room.isUnanimous()).isTrue();
        }

        @Test
        void aFinishedRoomStaysAsItIs() {
            Room room = startedRoomWith(alice, bob);
            voteForAll(room, alice, movie -> Choice.NO);
            voteForAll(room, bob, movie -> Choice.NO);

            assertThatThrownBy(() -> service.removeMember(CODE, bob.getId(), "bob"))
                    .isInstanceOf(ConflictException.class);
        }

        @Test
        void everyChangeRaisesTheRevision() {
            List<Long> revisions = new ArrayList<>();
            revisions.add(service.create(alice.getId()).revision());
            revisions.add(service.join(CODE, bob.getId()).revision());
            revisions.add(service.join(CODE, carol.getId()).revision());
            service.removeMember(CODE, carol.getId(), "carol");
            revisions.add(service.get(CODE, alice.getId()).revision());
            revisions.add(service.start(CODE, alice.getId()).revision());
            long movie = storedRooms.get(CODE).getDeck().get(0);
            revisions.add(service.swipe(CODE, alice.getId(), movie, Choice.WANT).room().revision());

            assertThat(revisions).isSorted().doesNotHaveDuplicates();
        }
    }

    @Nested
    class ListRooms {

        private static RoomRepository.RoomRow row(String code, RoomStatus status, Long result) {
            RoomRepository.RoomRow row = mock(RoomRepository.RoomRow.class);
            when(row.getCode()).thenReturn(code);
            when(row.getStatus()).thenReturn(status);
            when(row.getResultMovieId()).thenReturn(result);
            return row;
        }

        private static RoomRepository.MemberRow member(String code, String name) {
            RoomRepository.MemberRow row = mock(RoomRepository.MemberRow.class);
            when(row.getCode()).thenReturn(code);
            when(row.getUsername()).thenReturn(name);
            return row;
        }

        @Test
        void hasMembersAndResultOfEveryRoom() {
            List<RoomRepository.RoomRow> rows = List.of(row("BBBBBB", RoomStatus.FINISHED, 5L),
                    row("AAAAAA", RoomStatus.LOBBY, null));
            List<RoomRepository.MemberRow> members = List.of(member("AAAAAA", "alice"), member("BBBBBB", "bob"),
                    member("BBBBBB", "alice"));
            when(rooms.findRowsByMember(alice.getId(), Limit.of(RoomService.LIST_SIZE))).thenReturn(rows);
            when(rooms.findMemberRows(List.of("BBBBBB", "AAAAAA"))).thenReturn(members);

            List<RoomSummary> list = service.list(alice.getId());

            assertThat(list).extracting(RoomSummary::code).containsExactly("BBBBBB", "AAAAAA");
            assertThat(list.get(0).members()).containsExactly("bob", "alice");
            assertThat(list.get(0).result().id()).isEqualTo(5);
            assertThat(list.get(1).members()).containsExactly("alice");
            assertThat(list.get(1).result()).isNull();
        }
    }

    @Nested
    class SwipeFlow {

        @Test
        void storesVoteAndReportsProgress() {
            Room room = startedRoomWith(alice, bob);
            long first = room.getDeck().get(0);

            SwipeOutcome outcome = service.swipe(CODE, alice.getId(), first, Choice.WANT);

            assertThat(storedSwipes).singleElement().satisfies(s -> {
                assertThat(s.getUserId()).isEqualTo(alice.getId());
                assertThat(s.getMovieId()).isEqualTo(first);
                assertThat(s.getChoice()).isEqualTo(Choice.WANT);
                assertThat(s.getGenreIds()).containsExactly(28);
            });
            assertThat(outcome.remaining()).isEqualTo(room.getDeck().size() - 1);
            assertThat(outcome.room().status()).isEqualTo(RoomStatus.SWIPING);
            assertThat(outcome.room().members()).filteredOn(m -> m.username().equals("alice"))
                    .singleElement().extracting(MemberView::swipes).isEqualTo(1);
            assertThat(eventTypes()).containsExactly(RoomEvent.Type.PROGRESS);
        }

        @ParameterizedTest
        @EnumSource(Choice.class)
        void onlyAWatchedMovieIsAddedToTheProfile(Choice choice) {
            Room room = startedRoomWith(alice, bob);
            long movie = room.getDeck().get(0);

            service.swipe(CODE, alice.getId(), movie, choice);

            assertThat(storedSwipes).singleElement().extracting(Swipe::getChoice).isEqualTo(choice);
            assertThat(alice.getWatchedMovies()).isEqualTo(choice == Choice.WATCHED ? Set.of(movie) : Set.of());
            assertThat(bob.getWatchedMovies()).isEmpty();
        }

        @Test
        void aFullWatchedListDoesNotGrowOrBlockTheVote() {
            Room room = startedRoomWith(alice, bob);
            LongStream.range(1000, 1000 + UserService.MAX_MOVIES).forEach(alice.getWatchedMovies()::add);

            service.swipe(CODE, alice.getId(), room.getDeck().get(0), Choice.WATCHED);

            assertThat(storedSwipes).hasSize(1);
            assertThat(alice.getWatchedMovies()).hasSize(UserService.MAX_MOVIES);
        }

        @Test
        void aCommonFavoriteDoesNotEndTheVoting() {
            Room room = startedRoomWith(alice, bob);
            long movie = room.getDeck().get(0);

            service.swipe(CODE, alice.getId(), movie, Choice.WANT);
            SwipeOutcome outcome = service.swipe(CODE, bob.getId(), movie, Choice.WANT);

            assertThat(outcome.room().status()).isEqualTo(RoomStatus.SWIPING);
            assertThat(outcome.room().result()).isNull();
            assertThat(eventTypes()).containsExactly(RoomEvent.Type.PROGRESS, RoomEvent.Type.PROGRESS);
        }

        @Test
        void theLastVotePicksTheMovieTheGroupWantsMost() {
            Room room = startedRoomWith(alice, bob);
            long favorite = room.getDeck().get(3);

            voteForAll(room, alice, movie -> movie == favorite ? Choice.WANT : Choice.MAYBE);
            assertThat(room.findMember(alice.getId()).orElseThrow().isFinished()).isTrue();
            assertThat(room.getStatus()).isEqualTo(RoomStatus.SWIPING);
            SwipeOutcome last = voteForAll(room, bob, movie -> Choice.MAYBE);

            assertThat(last.remaining()).isZero();
            assertThat(last.room().status()).isEqualTo(RoomStatus.FINISHED);
            assertThat(last.room().result().id()).isEqualTo(favorite);
            assertThat(last.room().unanimous()).isTrue();
            assertThat(eventTypes()).endsWith(RoomEvent.Type.PROGRESS, RoomEvent.Type.FINISHED);
        }

        @Test
        void thePickUsesTheProfilesAsTheyAreAtTheEnd() {
            Room room = startedRoomWith(alice, bob);
            long drama = room.getDeck().get(5);
            movies.put(drama, new Movie(drama, "Drama", "", null, 2000, List.of(18), 5));
            voteForAll(room, alice, movie -> Choice.MAYBE);
            alice.updateTaste(Set.of(18), Set.of(), Set.of());

            SwipeOutcome last = voteForAll(room, bob, movie -> Choice.MAYBE);

            assertThat(last.room().result().id()).isEqualTo(drama);
        }

        @Test
        void aMovieTheCatalogCannotLoadCanStillWin() {
            Room room = startedRoomWith(alice, bob);
            long lost = room.getDeck().get(1);
            movies.remove(lost);

            voteForAll(room, alice, movie -> movie == lost ? Choice.WANT : Choice.NO);
            voteForAll(room, bob, movie -> movie == lost ? Choice.WANT : Choice.NO);

            assertThat(room.getResultMovieId()).isEqualTo(lost);
        }

        @Test
        void finishesWithoutResultWhenNobodyWantsAnything() {
            Room room = startedRoomWith(alice, bob);
            voteForAll(room, alice, movie -> Choice.NO);
            SwipeOutcome last = voteForAll(room, bob, movie -> Choice.NO);

            assertThat(last.room().status()).isEqualTo(RoomStatus.FINISHED);
            assertThat(last.room().result()).isNull();
        }

        @Test
        void duplicateVoteIsConflict() {
            Room room = startedRoomWith(alice, bob);
            long movie = room.getDeck().get(0);
            service.swipe(CODE, alice.getId(), movie, Choice.WANT);

            assertThatThrownBy(() -> service.swipe(CODE, alice.getId(), movie, Choice.NO))
                    .isInstanceOf(ConflictException.class);
        }

        @Test
        void movieOutsideDeckIsBadRequest() {
            startedRoomWith(alice, bob);

            assertThatThrownBy(() -> service.swipe(CODE, alice.getId(), 9999, Choice.WANT))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        void outsiderCannotSwipe() {
            Room room = startedRoomWith(alice, bob);

            assertThatThrownBy(() -> service.swipe(CODE, carol.getId(), room.getDeck().get(0), Choice.WANT))
                    .isInstanceOf(ForbiddenException.class);
        }

        @Test
        void cannotSwipeBeforeStart() {
            roomWith(alice, bob);

            assertThatThrownBy(() -> service.swipe(CODE, alice.getId(), 1, Choice.WANT))
                    .isInstanceOf(ConflictException.class);
        }

        @Test
        void cannotSwipeAfterFinish() {
            Room room = startedRoomWith(alice, bob);
            voteForAll(room, alice, movie -> Choice.NO);
            voteForAll(room, bob, movie -> Choice.NO);

            assertThatThrownBy(() -> service.swipe(CODE, alice.getId(), room.getDeck().get(1), Choice.WANT))
                    .isInstanceOf(ConflictException.class);
        }
    }
}
