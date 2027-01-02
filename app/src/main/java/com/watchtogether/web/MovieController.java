package com.watchtogether.web;

import com.watchtogether.error.BadRequestException;
import com.watchtogether.error.NotFoundException;
import com.watchtogether.movie.Genre;
import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieCatalog;
import com.watchtogether.movie.MovieSampler;
import com.watchtogether.user.UserService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@RestController
@RequestMapping("/api")
public class MovieController {

    public static final int MAX_QUERY = 100;
    public static final int SUGGESTIONS = 18;

    private final MovieCatalog catalog;

    public MovieController(MovieCatalog catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/genres")
    public List<Genre> genres() {
        return catalog.genres();
    }

    /** 400 when q is longer than MAX_QUERY. */
    @GetMapping("/movies/search")
    public List<Movie> search(@RequestParam(defaultValue = "") String q) {
        if (q.length() > MAX_QUERY) {
            throw new BadRequestException("Query must be at most " + MAX_QUERY + " characters");
        }
        return catalog.search(q);
    }

    /** Random movies of the given genres (any genre when empty) to ask a new user about. 400 for too many genres. */
    @GetMapping("/movies/suggestions")
    public List<Movie> suggestions(@RequestParam(defaultValue = "") Set<Integer> genres) {
        if (genres.size() > UserService.MAX_GENRES) {
            throw new BadRequestException("At most " + UserService.MAX_GENRES + " genres are allowed");
        }
        return MovieSampler.sample(catalog.discover(genres), genres, SUGGESTIONS, ThreadLocalRandom.current());
    }

    @GetMapping("/movies/{id}")
    public Movie movie(@PathVariable long id) {
        return catalog.findById(id).orElseThrow(() -> new NotFoundException("Movie not found"));
    }
}
