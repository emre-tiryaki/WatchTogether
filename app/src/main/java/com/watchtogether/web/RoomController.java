package com.watchtogether.web;

import com.watchtogether.movie.Movie;
import com.watchtogether.room.RoomView;
import com.watchtogether.room.SwipeOutcome;
import com.watchtogether.security.AppUserPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/rooms")
public class RoomController {

    public record SwipeRequest(Long movieId, Boolean liked) {
    }

    /** 201. */
    @PostMapping
    public ResponseEntity<RoomView> create(@AuthenticationPrincipal AppUserPrincipal user) {
        throw new UnsupportedOperationException("not implemented");
    }

    @GetMapping("/{code}")
    public RoomView get(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable String code) {
        throw new UnsupportedOperationException("not implemented");
    }

    @PostMapping("/{code}/join")
    public RoomView join(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable String code) {
        throw new UnsupportedOperationException("not implemented");
    }

    @PostMapping("/{code}/start")
    public RoomView start(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable String code) {
        throw new UnsupportedOperationException("not implemented");
    }

    @GetMapping("/{code}/deck")
    public List<Movie> deck(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable String code) {
        throw new UnsupportedOperationException("not implemented");
    }

    /** 400 when movieId or liked is missing. */
    @PostMapping("/{code}/swipe")
    public SwipeOutcome swipe(@AuthenticationPrincipal AppUserPrincipal user, @PathVariable String code,
                              @RequestBody SwipeRequest body) {
        throw new UnsupportedOperationException("not implemented");
    }
}
