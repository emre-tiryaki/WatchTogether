package com.watchtogether.movie;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;

/**
 * TMDB's discover endpoint returns neither runtime nor streaming platforms, so every movie needs a
 * detail call. Details are cached in the movies table.
 */
class TmdbMovieCatalog implements MovieCatalog {

    private static final Logger log = LoggerFactory.getLogger(TmdbMovieCatalog.class);

    private static final String REGION = "TR";
    private static final String LANGUAGE = "tr-TR";
    private static final Duration DETAIL_TTL = Duration.ofDays(7);
    private static final Duration OPTIONS_TTL = Duration.ofDays(1);
    private static final Duration MAX_RETRY_WAIT = Duration.ofSeconds(5);
    private static final int MAX_PAGE = 500;
    private static final int PARALLEL_DETAIL_CALLS = 8;

    private record Genre(int id, String name) {
    }

    private record GenreList(List<Genre> genres) {
    }

    private record Provider(
            @JsonProperty("provider_id") int id,
            @JsonProperty("provider_name") String name,
            @JsonProperty("display_priority") Integer priority) {
    }

    private record ProviderList(List<Provider> results) {
    }

    private record DiscoverItem(int id) {
    }

    private record DiscoverPage(List<DiscoverItem> results, @JsonProperty("total_pages") int totalPages) {
    }

    private record RegionProviders(List<Provider> flatrate) {
    }

    private record WatchProviders(Map<String, RegionProviders> results) {
    }

    private record Detail(
            int id,
            String title,
            String overview,
            @JsonProperty("poster_path") String posterPath,
            @JsonProperty("release_date") String releaseDate,
            Integer runtime,
            List<Genre> genres,
            @JsonProperty("vote_average") Double rating,
            @JsonProperty("watch/providers") WatchProviders watchProviders) {

        Movie toMovie() {
            RegionProviders region = watchProviders == null || watchProviders.results() == null
                    ? null : watchProviders.results().get(REGION);
            List<Provider> flatrate = region == null || region.flatrate() == null ? List.of() : region.flatrate();
            return new Movie(
                    id,
                    title,
                    overview == null ? "" : overview,
                    posterPath,
                    releaseDate == null || releaseDate.length() < 4
                            ? null : Integer.valueOf(releaseDate.substring(0, 4)),
                    runtime == null || runtime == 0 ? null : runtime,
                    genres == null ? Set.of() : genres.stream().map(Genre::id).collect(Collectors.toSet()),
                    flatrate.stream().map(Provider::id).collect(Collectors.toSet()),
                    rating == null ? 0 : rating);
        }
    }

    private record CachedOptions(Options options, Instant expiresAt) {
    }

    private final RestClient client;
    private final MovieRepository movies;
    private volatile CachedOptions cachedOptions;

    TmdbMovieCatalog(TmdbProperties properties, MovieRepository movies) {
        var requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .defaultHeaders(headers -> headers.setBearerAuth(properties.token()))
                .build();
        this.movies = movies;
    }

    @Override
    public Options options() {
        CachedOptions cached = cachedOptions;
        if (cached == null || Instant.now().isAfter(cached.expiresAt())) {
            cached = new CachedOptions(fetchOptions(), Instant.now().plus(OPTIONS_TTL));
            cachedOptions = cached;
        }
        return cached.options();
    }

    private Options fetchOptions() {
        GenreList genres = get(GenreList.class, uri -> uri.path("/genre/movie/list").queryParam("language", LANGUAGE));
        ProviderList providers = get(ProviderList.class, uri -> uri.path("/watch/providers/movie")
                .queryParam("language", LANGUAGE)
                .queryParam("watch_region", REGION));
        return new Options(
                genres.genres().stream().map(genre -> new Option(genre.id(), genre.name())).toList(),
                providers.results().stream()
                        .sorted(Comparator.comparing(
                                provider -> Objects.requireNonNullElse(provider.priority(), Integer.MAX_VALUE)))
                        .map(provider -> new Option(provider.id(), provider.name()))
                        .toList(),
                false);
    }

    @Override
    public Page discover(MovieFilters filters, int page) {
        DiscoverPage result = get(DiscoverPage.class, uri -> discoverUri(uri, filters, page));
        List<Integer> ids = result.results().stream().map(DiscoverItem::id).toList();
        List<Movie> matching = details(ids).stream().filter(filters::matches).toList();
        return new Page(matching, page < Math.min(result.totalPages(), MAX_PAGE));
    }

    private static UriBuilder discoverUri(UriBuilder uri, MovieFilters filters, int page) {
        uri.path("/discover/movie")
                .queryParam("language", LANGUAGE)
                .queryParam("watch_region", REGION)
                .queryParam("sort_by", "popularity.desc")
                .queryParam("vote_count.gte", 200)
                .queryParam("page", page);
        if (!filters.genreIds().isEmpty()) {
            uri.queryParam("with_genres", anyOf(filters.genreIds()));
        }
        if (filters.yearFrom() != null) {
            uri.queryParam("primary_release_date.gte", filters.yearFrom() + "-01-01");
        }
        if (filters.yearTo() != null) {
            uri.queryParam("primary_release_date.lte", filters.yearTo() + "-12-31");
        }
        if (filters.maxRuntime() != null) {
            uri.queryParam("with_runtime.lte", filters.maxRuntime());
        }
        if (!filters.providerIds().isEmpty()) {
            uri.queryParam("with_watch_providers", anyOf(filters.providerIds()))
                    .queryParam("with_watch_monetization_types", "flatrate");
        }
        return uri;
    }

    private static String anyOf(Set<Integer> ids) {
        return ids.stream().sorted().map(String::valueOf).collect(Collectors.joining("|"));
    }

    private List<Movie> details(List<Integer> ids) {
        Map<Integer, Movie> known = movies.findCachedSince(ids, Instant.now().minus(DETAIL_TTL)).stream()
                .collect(Collectors.toMap(Movie::id, Function.identity()));
        List<Callable<Optional<Movie>>> calls = ids.stream()
                .filter(id -> !known.containsKey(id))
                .map(id -> (Callable<Optional<Movie>>) () -> detail(id))
                .toList();
        List<Movie> fetched = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_DETAIL_CALLS)) {
            for (Future<Optional<Movie>> future : executor.invokeAll(calls)) {
                future.get().ifPresent(fetched::add);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CatalogUnavailableException("Interrupted while loading movie details", e);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof CatalogUnavailableException unavailable
                    ? unavailable
                    : new CatalogUnavailableException("Loading movie details failed", e.getCause());
        }
        movies.saveAll(fetched);
        fetched.forEach(movie -> known.put(movie.id(), movie));
        return ids.stream().map(known::get).filter(Objects::nonNull).distinct().toList();
    }

    private Optional<Movie> detail(int id) {
        try {
            return Optional.of(get(Detail.class, uri -> uri.path("/movie/{id}")
                    .queryParam("language", LANGUAGE)
                    .queryParam("append_to_response", "watch/providers"), id).toMovie());
        } catch (CatalogUnavailableException e) {
            if (e.getCause() instanceof HttpClientErrorException.NotFound) {
                log.info("TMDB lists movie {} but has no detail record, skipping it", id);
                return Optional.empty();
            }
            throw e;
        }
    }

    private <T> T get(Class<T> type, Function<UriBuilder, UriBuilder> uri, Object... variables) {
        try {
            try {
                return fetch(type, uri, variables);
            } catch (HttpClientErrorException.TooManyRequests e) {
                Thread.sleep(retryDelay(e));
                return fetch(type, uri, variables);
            }
        } catch (RestClientException e) {
            throw new CatalogUnavailableException("TMDB request failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CatalogUnavailableException("Interrupted while waiting for TMDB", e);
        }
    }

    private <T> T fetch(Class<T> type, Function<UriBuilder, UriBuilder> uri, Object... variables) {
        T body = client.get().uri(builder -> uri.apply(builder).build(variables)).retrieve().body(type);
        if (body == null) {
            throw new RestClientException("Empty response body");
        }
        return body;
    }

    private static Duration retryDelay(HttpClientErrorException e) {
        String header = e.getResponseHeaders() == null ? null : e.getResponseHeaders().getFirst("Retry-After");
        try {
            Duration requested = Duration.ofSeconds(Math.max(0, Long.parseLong(header)));
            return requested.compareTo(MAX_RETRY_WAIT) < 0 ? requested : MAX_RETRY_WAIT;
        } catch (NumberFormatException notSeconds) {
            return Duration.ofSeconds(1);
        }
    }
}
