package com.watchtogether.web;

import com.watchtogether.domain.Choice;
import com.watchtogether.error.BadRequestException;
import com.watchtogether.movie.Movie;
import com.watchtogether.room.RoomService;
import com.watchtogether.room.RoomSummary;
import com.watchtogether.room.RoomView;
import com.watchtogether.room.SwipeOutcome;
import com.watchtogether.security.AppUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/rooms")
public class RoomController {

    public record SwipeRequest(Long movieId, Choice choice) {
    }

    private final RoomService rooms;

    public RoomController(RoomService rooms) {
        this.rooms = rooms;
    }

    /** 201. */
    @PostMapping
    public ResponseEntity<RoomView> create(@AuthenticationPrincipal AppUserPrincipal user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(rooms.create(user.id()));
    }

    /** The latest rooms of the user, newest first. */
    @GetMapping
    public List<RoomSummary> list(@AuthenticationPrincipal AppUserPrincipal user) {
        return rooms.list(user.id());
    }

    @GetMapping("/{code}")
    public RoomView get(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable String code) {
        return rooms.get(code, user.id());
    }

    @PostMapping("/{code}/join")
    public RoomView join(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable String code) {
        return rooms.join(code, user.id());
    }

    /** Leaves the room, or removes another member (host only). 204. */
    @DeleteMapping("/{code}/members/{username}")
    public ResponseEntity<Void> removeMember(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable String code,
                                             @PathVariable String username) {
        rooms.removeMember(code, user.id(), username);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{code}/start")
    public RoomView start(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable String code) {
        return rooms.start(code, user.id());
    }

    @GetMapping("/{code}/deck")
    public List<Movie> deck(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable String code) {
        return rooms.remainingDeck(code, user.id());
    }

    /** 400 when movieId or choice is missing, or the choice is unknown. */
    @PostMapping("/{code}/swipe")
    public SwipeOutcome swipe(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable String code,
                              @RequestBody SwipeRequest body) {
        if (body.movieId() == null || body.choice() == null) {
            throw new BadRequestException("movieId and choice are required");
        }
        return rooms.swipe(code, user.id(), body.movieId(), body.choice());
    }
}
