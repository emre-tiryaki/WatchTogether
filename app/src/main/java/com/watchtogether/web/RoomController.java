package com.watchtogether.web;

import com.watchtogether.movie.MovieCatalog;
import com.watchtogether.movie.MovieFilters;
import com.watchtogether.room.RoomService;
import com.watchtogether.room.RoomService.Membership;
import com.watchtogether.room.RoomView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class RoomController {

    private static final String TOKEN = "X-Member-Token";

    record CreateRoom(
            @NotBlank(message = "Oda adı boş olamaz.")
            @Size(max = 40, message = "Oda adı en fazla 40 karakter olabilir.") String name,
            @NotBlank(message = "Takma ad boş olamaz.")
            @Size(max = 20, message = "Takma ad en fazla 20 karakter olabilir.") String nickname,
            @Valid MovieFilters filters) {
    }

    record JoinRoom(
            @NotBlank(message = "Takma ad boş olamaz.")
            @Size(max = 20, message = "Takma ad en fazla 20 karakter olabilir.") String nickname) {
    }

    record CastVote(@NotNull(message = "Oy değeri gerekli.") Boolean liked) {
    }

    private final RoomService rooms;
    private final MovieCatalog catalog;

    RoomController(RoomService rooms, MovieCatalog catalog) {
        this.rooms = rooms;
        this.catalog = catalog;
    }

    @GetMapping("/catalog/options")
    MovieCatalog.Options options() {
        return catalog.options();
    }

    @PostMapping("/rooms")
    @ResponseStatus(HttpStatus.CREATED)
    Membership create(@Valid @RequestBody CreateRoom request) {
        return rooms.create(request.name(), request.nickname(),
                request.filters() == null ? MovieFilters.NONE : request.filters());
    }

    @PostMapping("/rooms/{code}/members")
    @ResponseStatus(HttpStatus.CREATED)
    Membership join(@PathVariable String code, @Valid @RequestBody JoinRoom request) {
        return rooms.join(code, request.nickname());
    }

    @GetMapping("/rooms/{code}")
    RoomView view(@PathVariable String code, @RequestHeader(name = TOKEN, required = false) String token) {
        return rooms.view(code, token);
    }

    @PutMapping("/rooms/{code}/filters")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeFilters(@PathVariable String code, @RequestHeader(name = TOKEN, required = false) String token,
            @Valid @RequestBody MovieFilters filters) {
        rooms.changeFilters(code, token, filters);
    }

    @PostMapping("/rooms/{code}/movies")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void loadMore(@PathVariable String code, @RequestHeader(name = TOKEN, required = false) String token) {
        rooms.loadMore(code, token);
    }

    @PutMapping("/rooms/{code}/votes/{movieId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void vote(@PathVariable String code, @PathVariable int movieId,
            @RequestHeader(name = TOKEN, required = false) String token, @Valid @RequestBody CastVote vote) {
        rooms.vote(code, token, movieId, vote.liked());
    }

    @DeleteMapping("/rooms/{code}/votes/{movieId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void undoVote(@PathVariable String code, @PathVariable int movieId,
            @RequestHeader(name = TOKEN, required = false) String token) {
        rooms.undoVote(code, token, movieId);
    }

    @PutMapping("/rooms/{code}/watched/{movieId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markWatched(@PathVariable String code, @PathVariable int movieId,
            @RequestHeader(name = TOKEN, required = false) String token) {
        rooms.markWatched(code, token, movieId);
    }
}
