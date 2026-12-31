package com.watchtogether.room;

import com.watchtogether.domain.Choice;
import com.watchtogether.domain.Room;
import com.watchtogether.domain.RoomMember;
import com.watchtogether.domain.RoomStatus;
import com.watchtogether.domain.Swipe;
import com.watchtogether.domain.User;
import com.watchtogether.error.BadRequestException;
import com.watchtogether.error.ConflictException;
import com.watchtogether.error.ForbiddenException;
import com.watchtogether.error.NotFoundException;
import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieCatalog;
import com.watchtogether.repository.RoomRepository;
import com.watchtogether.repository.SwipeRepository;
import com.watchtogether.repository.UserRepository;
import com.watchtogether.user.UserService;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Room lifecycle: create, join, leave, start, swipe, result. */
@Service
@Transactional
public class RoomService {

    public static final int MIN_MEMBERS_TO_START = 2;
    public static final int DECK_SIZE = 20;
    public static final int LIST_SIZE = 10;
    /** Each liked movie costs two catalog calls. Enough for two movies of every member in a full room. */
    public static final int MAX_LIKED_LOOKUPS = 2 * Room.MAX_MEMBERS;

    private final RoomRepository rooms;
    private final UserRepository users;
    private final SwipeRepository swipes;
    private final MovieCatalog catalog;
    private final RecommendationEngine engine;
    private final MatchCalculator matcher;
    private final RoomCodeGenerator codes;
    private final RoomEventPublisher events;
    private final TransactionOperations transaction;

    public RoomService(RoomRepository rooms, UserRepository users, SwipeRepository swipes, MovieCatalog catalog,
                       RecommendationEngine engine, MatchCalculator matcher, RoomCodeGenerator codes,
                       RoomEventPublisher events, TransactionOperations transaction) {
        this.rooms = rooms;
        this.users = users;
        this.swipes = swipes;
        this.catalog = catalog;
        this.engine = engine;
        this.matcher = matcher;
        this.codes = codes;
        this.events = events;
        this.transaction = transaction;
    }

    /** Creates a room in LOBBY; the creator is host and first member. */
    public RoomView create(long userId) {
        User host = user(userId);
        Room room = new Room(codes.generate(rooms::existsByCode), host);
        room.addMember(host);
        return view(rooms.save(room));
    }

    /** Joins a LOBBY room. Joining again is a no-op. 409 when full or already started. */
    public RoomView join(String code, long userId) {
        Room room = lockedRoom(code);
        if (room.findMember(userId).isPresent()) {
            return view(room);
        }
        User user = user(userId);
        if (room.getStatus() != RoomStatus.LOBBY) {
            throw new ConflictException("Room has already started");
        }
        if (room.getMembers().size() >= Room.MAX_MEMBERS) {
            throw new ConflictException("Room is full");
        }
        room.addMember(user);
        room.nextRevision();
        RoomView view = view(rooms.save(room));
        publish(RoomEvent.Type.MEMBER_JOINED, view);
        return view;
    }

    /**
     * Host only. Needs MIN_MEMBERS_TO_START members. Builds the deck and moves to SWIPING.
     *
     * <p>The movie catalog can be slow, so it is asked outside of any transaction: no room lock and no database
     * connection is held meanwhile. The room can change during that time, so it is read again under the lock and
     * the deck is built for the members it has then.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public RoomView start(String code, long userId) {
        List<MemberTaste> tastes = transaction.execute(tx -> tastes(startable(room(code), userId)));
        List<Movie> candidates = candidates(tastes);
        List<MemberTaste> newTastes = transaction.execute(tx -> tastes(startable(room(code), userId)));
        if (!newTastes.equals(tastes)) {
            // Only once, so that a changing room cannot delay its start forever.
            candidates.addAll(candidates(newTastes));
        }
        return transaction.execute(tx -> startWith(startable(lockedRoom(code), userId), candidates));
    }

    private Room startable(Room room, long userId) {
        if (!room.isHost(user(userId))) {
            throw new ForbiddenException("Only the host can start the room");
        }
        if (room.getStatus() != RoomStatus.LOBBY) {
            throw new ConflictException("Room has already started");
        }
        if (room.getMembers().size() < MIN_MEMBERS_TO_START) {
            throw new ConflictException("At least " + MIN_MEMBERS_TO_START + " members are needed to start");
        }
        return room;
    }

    private RoomView startWith(Room room, List<Movie> candidates) {
        List<Movie> deck = engine.buildDeck(tastes(room), candidates, DECK_SIZE);
        if (deck.isEmpty()) {
            throw new ConflictException("No movies available for this group");
        }
        room.getDeck().clear();
        deck.forEach(m -> room.getDeck().add(m.id()));
        room.setStatus(RoomStatus.SWIPING);
        room.nextRevision();

        RoomView view = view(rooms.save(room));
        publish(RoomEvent.Type.STARTED, view);
        return view;
    }

    /** The latest rooms of the user, newest first. No transaction, because the catalog can be slow. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<RoomSummary> list(long userId) {
        List<RoomRepository.RoomRow> rows = rooms.findRowsByMember(userId, Limit.of(LIST_SIZE));
        Map<String, List<String>> members = rooms
                .findMemberRows(rows.stream().map(RoomRepository.RoomRow::getCode).toList()).stream()
                .collect(Collectors.groupingBy(RoomRepository.MemberRow::getCode,
                        Collectors.mapping(RoomRepository.MemberRow::getUsername, Collectors.toList())));
        return rows.stream()
                .map(row -> new RoomSummary(row.getCode(), row.getStatus(), row.getCreatedAt(),
                        members.getOrDefault(row.getCode(), List.of()),
                        Optional.ofNullable(row.getResultMovieId()).flatMap(catalog::findById).orElse(null)))
                .toList();
    }

    /**
     * A member leaves, or the host removes one, for example because they stopped voting. When the host leaves, the
     * member who joined next becomes host. Their votes no longer count, so this can finish the room. The last member
     * takes the room with them. 409 when the room is finished.
     */
    public void removeMember(String code, long actorId, String username) {
        Room room = memberRoom(lockedRoom(code), actorId);
        RoomMember member = room.findMember(username)
                .orElseThrow(() -> new NotFoundException("Member not found"));
        if (member.getUser().getId() != actorId && !room.isHost(user(actorId))) {
            throw new ForbiddenException("Only the host can remove members");
        }
        if (room.getStatus() == RoomStatus.FINISHED) {
            throw new ConflictException("Room has already finished");
        }
        room.getMembers().remove(member);
        if (room.getMembers().isEmpty()) {
            rooms.delete(room);
            return;
        }
        if (room.isHost(member.getUser())) {
            room.setHost(room.getMembers().get(0).getUser());
        }
        boolean finished = room.getStatus() == RoomStatus.SWIPING && finishIfComplete(room);
        room.nextRevision();
        publish(finished ? RoomEvent.Type.FINISHED : RoomEvent.Type.MEMBER_LEFT, view(rooms.save(room)));
    }

    /** Members only. */
    @Transactional(readOnly = true)
    public RoomView get(String code, long userId) {
        return view(memberRoom(room(code), userId));
    }

    /** Movies of the deck the user has not swiped yet, the ones that fit them best first. 503 when the catalog cannot load them now. */
    @Transactional(readOnly = true)
    public List<Movie> remainingDeck(String code, long userId) {
        Room room = memberRoom(room(code), userId);
        if (room.getStatus() == RoomStatus.LOBBY) {
            throw new ConflictException("Room has not started yet");
        }
        Set<Long> swiped = swipedBy(room, userId);
        List<Movie> remaining = room.getDeck().stream()
                .filter(id -> !swiped.contains(id))
                .map(catalog::findByIdOrFail)
                .flatMap(Optional::stream)
                .toList();
        // Votes of this room are not in the taste and the seed is fixed, so a reload keeps the order.
        return engine.personalOrder(remaining, taste(user(userId), room), 31 * room.getId() + userId);
    }

    /** Records one vote. The last vote of the last member picks the movie and finishes the room. */
    public SwipeOutcome swipe(String code, long userId, long movieId, Choice choice) {
        Room room = memberRoom(lockedRoom(code), userId);
        if (room.getStatus() != RoomStatus.SWIPING) {
            throw new ConflictException("Room is not accepting votes");
        }
        if (!room.getDeck().contains(movieId)) {
            throw new BadRequestException("Movie is not in this room's deck");
        }
        if (swipes.existsByRoomIdAndUserIdAndMovieId(room.getId(), userId, movieId)) {
            throw new ConflictException("You already voted for this movie");
        }
        swipes.save(new Swipe(room.getId(), userId, movieId, choice,
                catalog.findById(movieId).map(Movie::genreIds).orElse(List.of())));
        if (choice == Choice.WATCHED) {
            addToWatched(user(userId), movieId);
        }

        int remaining = room.getDeck().size() - swipedBy(room, userId).size();
        if (remaining == 0) {
            room.findMember(userId).ifPresent(m -> m.setFinished(true));
        }

        boolean everyoneFinished = finishIfComplete(room);
        room.nextRevision();
        RoomView view = view(rooms.save(room));
        publish(everyoneFinished ? RoomEvent.Type.FINISHED : RoomEvent.Type.PROGRESS, view);
        return new SwipeOutcome(remaining, view);
    }

    private boolean finishIfComplete(Room room) {
        if (!room.getMembers().stream().allMatch(RoomMember::isFinished)) {
            return false;
        }
        pickMovie(room);
        room.setStatus(RoomStatus.FINISHED);
        return true;
    }

    /** Uses the profiles as they are now, not as they were at the start. */
    private void pickMovie(Room room) {
        // A movie that cannot be loaded still has its votes, only its genres are unknown.
        List<Movie> deck = room.getDeck().stream()
                .map(id -> catalog.findById(id).orElseGet(() -> new Movie(id, "", "", null, null, List.of(), 0)))
                .toList();
        Map<Long, MemberTaste> members = room.getMembers().stream().map(RoomMember::getUser)
                .collect(Collectors.toMap(User::getId, user -> MemberTaste.of(user, List.of())));
        List<Vote> votes = swipes.findByRoomId(room.getId()).stream()
                .map(s -> new Vote(s.getUserId(), s.getMovieId(), s.getChoice()))
                .toList();
        matcher.evaluate(deck, members, votes).ifPresent(m -> room.setResult(m.movieId(), m.unanimous()));
    }

    /** Later rooms then leave the movie out. A full list stays as it is, because the profile accepts no longer one. */
    private static void addToWatched(User user, long movieId) {
        if (user.getWatchedMovies().size() < UserService.MAX_MOVIES) {
            user.getWatchedMovies().add(movieId);
        }
    }

    private List<MemberTaste> tastes(Room room) {
        return room.getMembers().stream()
                .map(member -> taste(member.getUser(), room))
                .toList();
    }

    /** The profile and the votes in other rooms. */
    private MemberTaste taste(User user, Room room) {
        return MemberTaste.of(user, swipes.findTop200ByUserIdAndRoomIdNotOrderByIdDesc(user.getId(), room.getId()));
    }

    private List<Movie> candidates(List<MemberTaste> tastes) {
        // One call per member, so that a popular genre of one cannot push out the others.
        Set<Set<Integer>> favorites = tastes.stream().map(MemberTaste::genres).filter(g -> !g.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (favorites.isEmpty()) {
            favorites.add(Set.of());
        }
        List<Movie> candidates = new ArrayList<>();
        favorites.forEach(genres -> candidates.addAll(catalog.discover(genres)));
        for (long id : likedToLookUp(tastes)) {
            catalog.findById(id).ifPresent(candidates::add);
            candidates.addAll(catalog.similarTo(id));
        }
        return candidates;
    }

    /** At most MAX_LIKED_LOOKUPS movies: those liked by most members first, then the members take turns. */
    private static List<Long> likedToLookUp(List<MemberTaste> tastes) {
        List<List<Long>> likes = tastes.stream().map(t -> t.liked().stream().sorted().toList()).toList();
        int longest = likes.stream().mapToInt(List::size).max().orElse(0);
        Map<Long, Integer> likers = new LinkedHashMap<>();
        for (int turn = 0; turn < longest; turn++) {
            for (List<Long> liked : likes) {
                if (turn < liked.size()) {
                    likers.merge(liked.get(turn), 1, Integer::sum);
                }
            }
        }
        // The sort is stable, so movies with equally many likers stay in turn order.
        return likers.entrySet().stream()
                .sorted(Map.Entry.<Long, Integer>comparingByValue().reversed())
                .limit(MAX_LIKED_LOOKUPS)
                .map(Map.Entry::getKey)
                .toList();
    }

    private Set<Long> swipedBy(Room room, long userId) {
        return swipes.findByRoomIdAndUserId(room.getId(), userId).stream()
                .map(Swipe::getMovieId)
                .collect(Collectors.toSet());
    }

    private RoomView view(Room room) {
        Map<Long, Long> swipeCounts = room.getId() == null ? Map.of()
                : swipes.findByRoomId(room.getId()).stream()
                .collect(Collectors.groupingBy(Swipe::getUserId, Collectors.counting()));
        List<MemberView> members = room.getMembers().stream()
                .map(m -> new MemberView(m.getUser().getUsername(), room.isHost(m.getUser()),
                        swipeCounts.getOrDefault(m.getUser().getId(), 0L).intValue(), m.isFinished()))
                .toList();
        Movie result = room.getResultMovieId() == null ? null
                : catalog.findById(room.getResultMovieId()).orElse(null);
        return new RoomView(room.getCode(), room.getStatus(), room.getHost().getUsername(), members,
                room.getDeck().size(), result, room.isUnanimous(), room.getRevision());
    }

    private void publish(RoomEvent.Type type, RoomView view) {
        events.publish(new RoomEvent(type, view.code(), view));
    }

    private User user(long userId) {
        return users.findById(userId).orElseThrow(() -> new NotFoundException("User not found"));
    }

    private static String normalize(String code) {
        String normalized = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        if (!RoomCodeGenerator.isValid(normalized)) {
            throw new NotFoundException("Room not found");
        }
        return normalized;
    }

    private Room room(String code) {
        return rooms.findByCode(normalize(code)).orElseThrow(() -> new NotFoundException("Room not found"));
    }

    private Room lockedRoom(String code) {
        return rooms.findForUpdateByCode(normalize(code))
                .orElseThrow(() -> new NotFoundException("Room not found"));
    }

    private static Room memberRoom(Room room, long userId) {
        if (room.findMember(userId).isEmpty()) {
            throw new ForbiddenException("You are not a member of this room");
        }
        return room;
    }
}
