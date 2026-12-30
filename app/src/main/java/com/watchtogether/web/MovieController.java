package com.watchtogether.web;

import com.watchtogether.error.BadRequestException;
import com.watchtogether.error.NotFoundException;
import com.watchtogether.movie.Genre;
import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieCatalog;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class MovieController {

    public static final int MAX_QUERY = 100;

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

    @GetMapping("/movies/{id}")
    public Movie movie(@PathVariable long id) {
        return catalog.findById(id).orElseThrow(() -> new NotFoundException("Movie not found"));
    }
}
