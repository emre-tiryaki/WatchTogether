package com.watchtogether.movie;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.watchtogether.error.ServiceUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Catalog backed by the TMDB v3 REST API. Failures degrade to empty results so the app stays up. */
public class TmdbMovieCatalog implements MovieCatalog {

    public static final String IMAGE_BASE = "https://image.tmdb.org/t/p/w500";
    public static final int SEARCH_LIMIT = 20;
    /** The most popular movies, which every discover call asks for. */
    private static final int FIRST_PAGES = 2;
    /** One more page up to this one is picked at random, so that decks differ. Rare genres can have fewer pages. */
    private static final int MAX_PAGE = 20;
    /** Callers make many calls in a row, some holding a DB lock: they must not wait for a timeout each time. */
    static final Duration FAILURE_PAUSE = Duration.ofSeconds(5);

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
    private final LongSupplier nanoTime;
    private final IntSupplier randomPage;
    /** No request before this {@code nanoTime}. */
    private volatile long retryAt;

    /** Thrown instead of asking TMDB during the pause. */
    private static class PausedException extends ResourceAccessException {
        PausedException() {
            super("TMDB did not answer a moment ago");
        }
    }

    /**
     * @param builder RestClient builder (base URL is set here)
     * @param apiKey  TMDB v3 API key, or a v4 read access token (sent as Bearer)
     */
    public TmdbMovieCatalog(RestClient.Builder builder, String baseUrl, String apiKey, String language) {
        this(builder, baseUrl, apiKey, language, System::nanoTime,
                () -> ThreadLocalRandom.current().nextInt(FIRST_PAGES + 1, MAX_PAGE + 1));
    }

    /** The clock is a parameter so tests can skip the pause without sleeping, the page so they can predict it. */
    TmdbMovieCatalog(RestClient.Builder builder, String baseUrl, String apiKey, String language,
                     LongSupplier nanoTime, IntSupplier randomPage) {
        this.randomPage = randomPage;
        this.nanoTime = nanoTime;
        this.retryAt = nanoTime.getAsLong();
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
            logFailure("genre", e);
            return List.of();
        }
    }

    @Override
    public List<Movie> search(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        return page(b -> b.path("/search/movie").queryParam("query", "{query}").build(query.trim())).stream()
                .limit(SEARCH_LIMIT)
                .toList();
    }

    @Override
    public Optional<Movie> findById(long id) {
        try {
            return findByIdOrFail(id);
        } catch (ServiceUnavailableException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<Movie> findByIdOrFail(long id) {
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
            logFailure("movie " + id, e);
            if (isBrokenMovie(e)) {
                return Optional.empty();
            }
            throw new ServiceUnavailableException("Movies cannot be loaded right now, try again later");
        }
    }

    @Override
    public List<Movie> discover(Collection<Integer> genreIds) {
        String withGenres = genreIds.stream().sorted().map(String::valueOf).collect(Collectors.joining("|"));
        Map<Long, Movie> movies = new LinkedHashMap<>();
        List<Integer> pages = IntStream.rangeClosed(1, FIRST_PAGES).boxed().collect(Collectors.toList());
        pages.add(randomPage.getAsInt());
        for (int page : pages) {
            List<Movie> results = pageOrNull(b -> {
                b.path("/discover/movie")
                        .queryParam("sort_by", "popularity.desc")
                        .queryParam("include_adult", "false")
                        .queryParam("page", page);
                if (!withGenres.isEmpty()) {
                    b.queryParam("with_genres", withGenres);
                }
                return b.build();
            });
            if (results == null) {
                break;
            }
            results.forEach(m -> movies.putIfAbsent(m.id(), m));
        }
        return List.copyOf(movies.values());
    }

    @Override
    public List<Movie> similarTo(long movieId) {
        return page(b -> b.path("/movie/{id}/similar").build(movieId)).stream()
                .filter(m -> m.id() != movieId)
                .limit(SEARCH_LIMIT)
                .toList();
    }

    private List<Movie> page(Function<UriBuilder, URI> request) {
        List<Movie> movies = pageOrNull(request);
        return movies == null ? List.of() : movies;
    }

    /** One result page, or null when the request failed. */
    private List<Movie> pageOrNull(Function<UriBuilder, URI> request) {
        try {
            Page page = get(request, Page.class);
            if (page == null || page.results() == null) {
                return List.of();
            }
            return page.results().stream().map(this::remember).toList();
        } catch (RestClientException e) {
            logFailure("list", e);
            return null;
        }
    }

    private <T> T get(Function<UriBuilder, URI> uri, Class<T> type) {
        // Compare the difference, not the values: nanoTime may overflow.
        if (nanoTime.getAsLong() - retryAt < 0) {
            throw new PausedException();
        }
        try {
            return client.get()
                    .uri(b -> uri.apply(withAuth(b)))
                    .retrieve()
                    .body(type);
        } catch (RestClientException e) {
            if (isConnectionFailure(e) || isOutage(e)) {
                retryAt = nanoTime.getAsLong() + FAILURE_PAUSE.toNanos();
            }
            throw e;
        }
    }

    /** Looks at the cause: a timeout in the body is not a ResourceAccessException, and bad JSON is an IOException. */
    private static boolean isConnectionFailure(RestClientException e) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(e);
        return cause instanceof IOException && !(cause instanceof JsonProcessingException);
    }

    /**
     * Any 5xx, except a 500 with a body: TMDB also sends that for one bad movie id.
     * An empty 500 counts because RestClient hides a timeout in an error body and reports the body as empty.
     */
    private static boolean isOutage(RestClientException e) {
        return e instanceof HttpServerErrorException && !isBrokenMovie(e);
    }

    private static boolean isBrokenMovie(RestClientException e) {
        return e instanceof HttpServerErrorException error
                && error.getStatusCode().value() == 500 && error.getResponseBodyAsByteArray().length > 0;
    }

    /** The failure that started the pause is already logged, so skipped calls stay silent. */
    private static void logFailure(String request, RestClientException e) {
        if (!(e instanceof PausedException)) {
            log.warn("TMDB {} request failed: {}", request, e.getMessage());
        }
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
