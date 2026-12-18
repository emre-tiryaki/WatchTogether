package com.watchtogether.room;

import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieCatalog;
import com.watchtogether.repository.RoomRepository;
import com.watchtogether.repository.SwipeRepository;
import com.watchtogether.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Room lifecycle: create, join, start, swipe, result. */
@Service
@Transactional
public class RoomService {

    public static final int MIN_MEMBERS_TO_START = 2;
    public static final int DECK_SIZE = 20;

    private final RoomRepository rooms;
    private final UserRepository users;
    private final SwipeRepository swipes;
    private final MovieCatalog catalog;
    private final RecommendationEngine engine;
    private final MatchCalculator matcher;
    private final RoomCodeGenerator codes;
    private final RoomEventPublisher events;

    public RoomService(RoomRepository rooms, UserRepository users, SwipeRepository swipes, MovieCatalog catalog,
                       RecommendationEngine engine, MatchCalculator matcher, RoomCodeGenerator codes,
                       RoomEventPublisher events) {
        this.rooms = rooms;
        this.users = users;
        this.swipes = swipes;
        this.catalog = catalog;
        this.engine = engine;
        this.matcher = matcher;
        this.codes = codes;
        this.events = events;
    }

    /** Creates a room in LOBBY; the creator is host and first member. */
    public RoomView create(long userId) {
        throw new UnsupportedOperationException("not implemented");
    }

    /** Joins a LOBBY room. Joining again is a no-op. 409 when full or already started. */
    public RoomView join(String code, long userId) {
        throw new UnsupportedOperationException("not implemented");
    }

    /** Host only. Needs MIN_MEMBERS_TO_START members. Builds the deck and moves to SWIPING. */
    public RoomView start(String code, long userId) {
        throw new UnsupportedOperationException("not implemented");
    }

    /** Members only. */
    @Transactional(readOnly = true)
    public RoomView get(String code, long userId) {
        throw new UnsupportedOperationException("not implemented");
    }

    /** Movies of the deck the user has not swiped yet, in deck order. */
    @Transactional(readOnly = true)
    public List<Movie> remainingDeck(String code, long userId) {
        throw new UnsupportedOperationException("not implemented");
    }

    /** Records one vote and finishes the room when a match is found or everyone is done. */
    public SwipeOutcome swipe(String code, long userId, long movieId, boolean liked) {
        throw new UnsupportedOperationException("not implemented");
    }
}
