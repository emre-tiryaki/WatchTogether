package com.watchtogether.movie;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Offline catalog read from a JSON file on the classpath. Used when no TMDB key is set and in tests. */
public class SeedMovieCatalog implements MovieCatalog {

    public static final String DEFAULT_RESOURCE = "/movies-seed.json";
    public static final int SEARCH_LIMIT = 20;
    public static final int DISCOVER_LIMIT = 40;

    private static final Comparator<Movie> BY_RATING =
            Comparator.comparingDouble(Movie::rating).reversed().thenComparingLong(Movie::id);

    private record SeedFile(List<Genre> genres, List<Movie> movies) {
    }

    private final List<Genre> genres;
    private final Map<Long, Movie> movies = new LinkedHashMap<>();

    public SeedMovieCatalog(ObjectMapper mapper) {
        this(mapper, SeedMovieCatalog.class.getResourceAsStream(DEFAULT_RESOURCE));
    }

    public SeedMovieCatalog(ObjectMapper mapper, InputStream json) {
        if (json == null) {
            throw new IllegalStateException("Seed movie file not found");
        }
        try (json) {
            SeedFile file = mapper.readValue(json, SeedFile.class);
            this.genres = List.copyOf(file.genres());
            file.movies().forEach(m -> movies.put(m.id(), m));
        } catch (IOException e) {
            throw new IllegalStateException("Seed movie file is invalid", e);
        }
    }

    @Override
    public List<Genre> genres() {
        return genres;
    }

    @Override
    public List<Movie> search(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        return movies.values().stream()
                .filter(m -> m.title().toLowerCase(Locale.ROOT).contains(needle))
                .sorted(BY_RATING)
                .limit(SEARCH_LIMIT)
                .toList();
    }

    @Override
    public Optional<Movie> findById(long id) {
        return Optional.ofNullable(movies.get(id));
    }

    @Override
    public List<Movie> discover(Collection<Integer> genreIds) {
        Set<Integer> wanted = Set.copyOf(genreIds);
        return movies.values().stream()
                .filter(m -> wanted.isEmpty() || m.genreIds().stream().anyMatch(wanted::contains))
                .sorted(BY_RATING)
                .limit(DISCOVER_LIMIT)
                .toList();
    }

    @Override
    public List<Movie> similarTo(long movieId) {
        Movie base = movies.get(movieId);
        if (base == null) {
            return List.of();
        }
        Comparator<Movie> byOverlap = Comparator.comparingLong((Movie m) -> overlap(base, m)).reversed();
        return movies.values().stream()
                .filter(m -> m.id() != movieId && overlap(base, m) > 0)
                .sorted(byOverlap.thenComparing(BY_RATING))
                .limit(SEARCH_LIMIT)
                .toList();
    }

    private static long overlap(Movie a, Movie b) {
        return a.genreIds().stream().filter(b.genreIds()::contains).count();
    }
}
