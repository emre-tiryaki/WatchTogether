package com.watchtogether.movie;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class MovieRepository {

    private final JdbcClient jdbc;

    MovieRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Movie> findCachedSince(Collection<Integer> ids, Instant since) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("select * from movies where id in (:ids) and cached_at > :since")
                .param("ids", ids)
                .param("since", Timestamp.from(since))
                .query((rs, row) -> mapMovie(rs))
                .list();
    }

    public void saveAll(Collection<Movie> movies) {
        // A fixed lock order keeps concurrent upserts of the same movies from deadlocking.
        movies.stream().sorted(Comparator.comparing(Movie::id)).forEach(this::save);
    }

    private void save(Movie movie) {
        jdbc.sql("""
                insert into movies (id, title, overview, poster_path, release_year, runtime,
                                    genre_ids, provider_ids, rating)
                values (:id, :title, :overview, :posterPath, :year, :runtime,
                        cast(:genreIds as int[]), cast(:providerIds as int[]), :rating)
                on conflict (id) do update set
                    title = excluded.title, overview = excluded.overview, poster_path = excluded.poster_path,
                    release_year = excluded.release_year, runtime = excluded.runtime,
                    genre_ids = excluded.genre_ids, provider_ids = excluded.provider_ids,
                    rating = excluded.rating, cached_at = now()
                """)
                .param("id", movie.id())
                .param("title", movie.title())
                .param("overview", movie.overview())
                .param("posterPath", movie.posterPath())
                .param("year", movie.year())
                .param("runtime", movie.runtime())
                .param("genreIds", toArrayLiteral(movie.genreIds()))
                .param("providerIds", toArrayLiteral(movie.providerIds()))
                .param("rating", movie.rating())
                .update();
    }

    public static Movie mapMovie(ResultSet rs) throws SQLException {
        return new Movie(
                rs.getInt("id"),
                rs.getString("title"),
                rs.getString("overview"),
                rs.getString("poster_path"),
                rs.getObject("release_year", Integer.class),
                rs.getObject("runtime", Integer.class),
                toSet(rs.getArray("genre_ids")),
                toSet(rs.getArray("provider_ids")),
                rs.getDouble("rating"));
    }

    public static Set<Integer> toSet(Array array) throws SQLException {
        return Set.of((Integer[]) array.getArray());
    }

    public static String toArrayLiteral(Set<Integer> values) {
        return values.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
    }
}
