package com.watchtogether.room;

import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieCatalog;
import com.watchtogether.movie.MovieFilters;
import com.watchtogether.movie.MovieRepository;
import com.watchtogether.room.RoomView.Ballot;
import com.watchtogether.room.RoomView.MemberView;
import com.watchtogether.room.RoomView.ResultView;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class RoomService {

    private static final Logger log = LoggerFactory.getLogger(RoomService.class);

    /** Leaves out characters that are easily confused when a code is read aloud. */
    private static final String CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 6;
    private static final int INITIAL_MOVIES = 20;
    private static final int MAX_PAGES_PER_REQUEST = 5;

    public record Membership(String code, String memberToken) {
    }

    private record Batch(List<Movie> movies, int nextPage) {
    }

    private record Access(Room room, Member member) {
    }

    private final SecureRandom random = new SecureRandom();
    private final RoomRepository rooms;
    private final MovieRepository movies;
    private final MovieCatalog catalog;
    private final TransactionTemplate transaction;

    RoomService(RoomRepository rooms, MovieRepository movies, MovieCatalog catalog, TransactionTemplate transaction) {
        this.rooms = rooms;
        this.movies = movies;
        this.catalog = catalog;
        this.transaction = transaction;
    }

    public Membership create(String name, String nickname, MovieFilters filters) {
        // Catalog calls stay outside the transaction so that a slow TMDB does not hold a connection.
        Batch batch = loadFirstMovies(filters);
        String code = randomCode();
        String token = randomToken();
        transaction.executeWithoutResult(status -> {
            movies.saveAll(batch.movies());
            long roomId = rooms.insertRoom(code, name.strip(), filters, batch.nextPage());
            rooms.insertMember(roomId, nickname.strip(), hash(token), true);
            rooms.addMovies(roomId, batch.movies());
        });
        log.info("Room {} created with {} movies", code, batch.movies().size());
        return new Membership(code, token);
    }

    public Membership join(String code, String nickname) {
        Room room = room(code);
        String token = randomToken();
        try {
            rooms.insertMember(room.id(), nickname.strip(), hash(token), false);
        } catch (DuplicateKeyException e) {
            throw RoomException.nicknameTaken();
        }
        log.info("Room {}: a member joined", room.code());
        return new Membership(room.code(), token);
    }

    public RoomView view(String code, String token) {
        Access access = authorize(code, token);
        Room room = access.room();
        List<Member> members = rooms.members(room.id());
        List<RoomMovie> roomMovies = rooms.movies(room.id());
        List<Vote> votes = rooms.votes(room.id());
        GroupMatcher matcher = new GroupMatcher(members.size(), room.filters(), roomMovies, votes);

        Map<Long, Map<Integer, Boolean>> ballots = new HashMap<>();
        votes.forEach(vote -> ballots.computeIfAbsent(vote.memberId(), id -> new HashMap<>())
                .put(vote.movieId(), vote.liked()));

        List<MemberView> memberViews = members.stream()
                .map(member -> memberView(member, ballots))
                .toList();
        List<ResultView> results = matcher.results().stream()
                .map(result -> new ResultView(
                        result.movie(), result.verdict(), result.likes(), result.passes(),
                        members.stream()
                                .map(member -> new Ballot(member.nickname(),
                                        ballots.getOrDefault(member.id(), Map.of()).get(result.movie().id())))
                                .toList()))
                .toList();
        return new RoomView(
                room.code(), room.name(), room.filters(), room.hasMorePages(),
                memberView(access.member(), ballots), memberViews,
                matcher.deckFor(access.member().id()), results,
                roomMovies.stream().filter(RoomMovie::watched).map(RoomMovie::movie).toList());
    }

    private static MemberView memberView(Member member, Map<Long, Map<Integer, Boolean>> ballots) {
        return new MemberView(member.nickname(), member.host(), ballots.getOrDefault(member.id(), Map.of()).size());
    }

    public void changeFilters(String code, String token, MovieFilters filters) {
        Access access = authorize(code, token);
        if (!access.member().host()) {
            throw RoomException.hostOnly();
        }
        Batch batch = loadFirstMovies(filters);
        transaction.executeWithoutResult(status -> {
            movies.saveAll(batch.movies());
            rooms.updateFilters(access.room().id(), filters, batch.nextPage());
            rooms.addMovies(access.room().id(), batch.movies());
        });
        log.info("Room {}: filters changed to {}", access.room().code(), filters);
    }

    public void loadMore(String code, String token) {
        Room room = authorize(code, token).room();
        if (!room.hasMorePages()) {
            return;
        }
        Set<Integer> known = rooms.movies(room.id()).stream()
                .map(roomMovie -> roomMovie.movie().id())
                .collect(Collectors.toSet());
        Batch batch = load(room.filters(), room.nextPage(), 1, known);
        transaction.executeWithoutResult(status -> {
            movies.saveAll(batch.movies());
            rooms.addMovies(room.id(), batch.movies());
            rooms.advancePage(room, batch.nextPage());
        });
        log.info("Room {}: {} more movies loaded", room.code(), batch.movies().size());
    }

    public void vote(String code, String token, int movieId, boolean liked) {
        Access access = authorize(code, token);
        requireVotable(access.room(), movieId);
        rooms.saveVote(access.room().id(), new Vote(access.member().id(), movieId, liked));
        log.info("Room {}: member {} {} movie {}",
                access.room().code(), access.member().id(), liked ? "liked" : "passed", movieId);
    }

    public void undoVote(String code, String token, int movieId) {
        Access access = authorize(code, token);
        requireVotable(access.room(), movieId);
        rooms.deleteVote(access.member().id(), movieId);
        log.info("Room {}: member {} took back the vote on movie {}",
                access.room().code(), access.member().id(), movieId);
    }

    public void markWatched(String code, String token, int movieId) {
        Room room = authorize(code, token).room();
        rooms.findWatched(room.id(), movieId).orElseThrow(RoomException::movieNotInRoom);
        rooms.markWatched(room.id(), movieId);
        log.info("Room {}: movie {} marked as watched", room.code(), movieId);
    }

    private void requireVotable(Room room, int movieId) {
        if (rooms.findWatched(room.id(), movieId).orElseThrow(RoomException::movieNotInRoom)) {
            throw RoomException.alreadyWatched();
        }
    }

    private Batch loadFirstMovies(MovieFilters filters) {
        Batch batch = load(filters, 1, INITIAL_MOVIES, Set.of());
        if (batch.movies().isEmpty()) {
            throw RoomException.noMoviesFound();
        }
        return batch;
    }

    private Batch load(MovieFilters filters, int firstPage, int wanted, Set<Integer> known) {
        List<Movie> found = new ArrayList<>();
        Set<Integer> seen = new HashSet<>(known);
        int page = firstPage;
        for (int i = 0; i < MAX_PAGES_PER_REQUEST && found.size() < wanted; i++) {
            MovieCatalog.Page result = catalog.discover(filters, page);
            result.movies().stream().filter(movie -> seen.add(movie.id())).forEach(found::add);
            if (!result.hasMore()) {
                return new Batch(found, Room.NO_MORE_PAGES);
            }
            page++;
        }
        return new Batch(found, page);
    }

    private Access authorize(String code, String token) {
        Room room = room(code);
        if (token == null) {
            throw RoomException.notAMember();
        }
        return new Access(room, rooms.findMember(room.id(), hash(token)).orElseThrow(RoomException::notAMember));
    }

    private Room room(String code) {
        return rooms.findByCode(code.toUpperCase(Locale.ROOT)).orElseThrow(RoomException::roomNotFound);
    }

    private String randomCode() {
        return random.ints(CODE_LENGTH, 0, CODE_ALPHABET.length())
                .mapToObj(i -> String.valueOf(CODE_ALPHABET.charAt(i)))
                .collect(Collectors.joining());
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
