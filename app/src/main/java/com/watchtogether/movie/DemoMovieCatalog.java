package com.watchtogether.movie;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

/** Small bundled catalog used when no TMDB token is configured (local runs, E2E and AI agent tests). */
class DemoMovieCatalog implements MovieCatalog {

    private static final int PAGE_SIZE = 12;

    private record Data(List<Option> genres, List<Option> providers, List<Movie> movies) {
    }

    private final Data data;

    DemoMovieCatalog(JsonMapper mapper) {
        try (InputStream in = new ClassPathResource("catalog/demo-movies.json").getInputStream()) {
            data = mapper.readValue(in, Data.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public Options options() {
        return new Options(data.genres(), data.providers(), true);
    }

    @Override
    public Page discover(MovieFilters filters, int page) {
        List<Movie> matching = data.movies().stream().filter(filters::matches).toList();
        int from = Math.min((page - 1) * PAGE_SIZE, matching.size());
        int to = Math.min(from + PAGE_SIZE, matching.size());
        return new Page(matching.subList(from, to), to < matching.size());
    }
}
