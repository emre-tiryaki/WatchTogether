package com.watchtogether.movie;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;

import java.net.URI;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Catalog backed by the TMDB v3 REST API. Failures degrade to empty results so the app stays up. */
public class TmdbMovieCatalog implements MovieCatalog {

    public static final String IMAGE_BASE = "https://image.tmdb.org/t/p/w500";
    public static final int SEARCH_LIMIT = 20;
    public static final int DISCOVER_LIMIT = 40;
    private static final int DISCOVER_PAGES = 2;

    private static final Logger log = LoggerFactory.getLogger(TmdbMovieCatalog.class);

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TmdbMovie(long id, String title, String overview,
                     @JsonProperty("poster_path") String posterPath,
                     @JsonProperty("release_date") String releaseDate,
                     @JsonProperty("genre_ids") List<Integer> genreIds,
                     List<Genre> genres,
                     @JsonProperty("vote_average") Double voteAverage) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Page(List<TmdbMovie> results) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record GenreList(List<Genre> genres) {
    }

    private final RestClient client;
    private final boolean bearer;
    private final String apiKey;
    private final String language;
    private final Map<Long, Movie> cache = new ConcurrentHashMap<>();
    private volatile List<Genre> genres;

    /**
     * @param builder RestClient builder (base URL is set here)
     * @param apiKey  TMDB v3 API key, or a v4 read access token (sent as Bearer)
     */
    public TmdbMovieCatalog(RestClient.Builder builder, String baseUrl, String apiKey, String language) {
        this.apiKey = apiKey;
        this.language = language;
        this.bearer = apiKey.startsWith("eyJ");
        RestClient.Builder configured = builder.baseUrl(baseUrl);
        if (bearer) {
            configured = configured.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey);
        }
        this.client = configured.build();
    }

    @Override
    public List<Genre> genres() {
        List<Genre> cached = genres;
        if (cached != null) {
            return cached;
        }
        try {
            GenreList list = get(b -> b.path("/genre/movie/list").build(), GenreList.class);
            List<Genre> loaded = list == null || list.genres() == null ? List.of() : List.copyOf(list.genres());
            genres = loaded;
            return loaded;
        } catch (RestClientException e) {
            log.warn("TMDB genre request failed: {}", e.getMessage());
            return List.of();
        }
    }

    @Override
    public List<Movie> search(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        return page(b -> b.path("/search/movie").queryParam("query", query.trim())).stream()
                .limit(SEARCH_LIMIT)
                .toList();
    }

    @Override
    public Optional<Movie> findById(long id) {
        Movie cached = cache.get(id);
        if (cached != null) {
            return Optional.of(cached);
        }
        try {
            TmdbMovie found = get(b -> b.path("/movie/{id}").build(id), TmdbMovie.class);
            return Optional.ofNullable(found).map(this::remember);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (RestClientException e) {
            log.warn("TMDB movie {} request failed: {}", id, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public List<Movie> discover(Collection<Integer> genreIds) {
        String withGenres = genreIds.stream().sorted().map(String::valueOf).collect(Collectors.joining("|"));
        Map<Long, Movie> movies = new LinkedHashMap<>();
        for (int page = 1; page <= DISCOVER_PAGES; page++) {
            int current = page;
            List<Movie> results = pageOrNull(b -> {
                b.path("/discover/movie")
                        .queryParam("sort_by", "popularity.desc")
                        .queryParam("include_adult", "false")
                        .queryParam("page", current);
                if (!withGenres.isEmpty()) {
                    b.queryParam("with_genres", withGenres);
                }
                return b;
            });
            if (results == null) {
                break;
            }
            results.forEach(m -> movies.putIfAbsent(m.id(), m));
        }
        return movies.values().stream().limit(DISCOVER_LIMIT).toList();
    }

    @Override
    public List<Movie> similarTo(long movieId) {
        return page(b -> b.path("/movie/" + movieId + "/similar")).stream()
                .filter(m -> m.id() != movieId)
                .limit(SEARCH_LIMIT)
                .toList();
    }

    private List<Movie> page(Function<UriBuilder, UriBuilder> request) {
        List<Movie> movies = pageOrNull(request);
        return movies == null ? List.of() : movies;
    }

    /** One result page, or null when the request failed. */
    private List<Movie> pageOrNull(Function<UriBuilder, UriBuilder> request) {
        try {
            Page page = get(b -> request.apply(b).build(), Page.class);
            if (page == null || page.results() == null) {
                return List.of();
            }
            return page.results().stream().map(this::remember).toList();
        } catch (RestClientException e) {
            log.warn("TMDB list request failed: {}", e.getMessage());
            return null;
        }
    }

    private <T> T get(Function<UriBuilder, URI> uri, Class<T> type) {
        return client.get()
                .uri(b -> uri.apply(withAuth(b)))
                .retrieve()
                .body(type);
    }

    private UriBuilder withAuth(UriBuilder builder) {
        builder.queryParam("language", language);
        if (!bearer) {
            builder.queryParam("api_key", apiKey);
        }
        return builder;
    }

    private Movie remember(TmdbMovie m) {
        Movie movie = toMovie(m);
        cache.put(movie.id(), movie);
        return movie;
    }

    static Movie toMovie(TmdbMovie m) {
        List<Integer> genreIds = m.genreIds() != null ? m.genreIds()
                : m.genres() != null ? m.genres().stream().map(Genre::id).toList()
                : List.of();
        Integer year = m.releaseDate() != null && m.releaseDate().length() >= 4
                ? Integer.valueOf(m.releaseDate().substring(0, 4)) : null;
        String poster = m.posterPath() == null || m.posterPath().isBlank() ? null : IMAGE_BASE + m.posterPath();
        return new Movie(m.id(), m.title() == null ? "" : m.title(), m.overview() == null ? "" : m.overview(),
                poster, year, genreIds, m.voteAverage() == null ? 0 : m.voteAverage());
    }
}
