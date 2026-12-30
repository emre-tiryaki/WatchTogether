package com.watchtogether.web;

import com.watchtogether.movie.Genre;
import com.watchtogether.movie.Movie;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class MovieController {

    public static final int MAX_QUERY = 100;

    @GetMapping("/genres")
    public List<Genre> genres() {
        throw new UnsupportedOperationException("not implemented");
    }

    /** 400 when q is longer than MAX_QUERY. */
    @GetMapping("/movies/search")
    public List<Movie> search(@RequestParam(defaultValue = "") String q) {
        throw new UnsupportedOperationException("not implemented");
    }

    @GetMapping("/movies/{id}")
    public Movie movie(@PathVariable long id) {
        throw new UnsupportedOperationException("not implemented");
    }
}
