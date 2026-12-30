package com.watchtogether.room;

import static com.watchtogether.movie.MovieRepository.toArrayLiteral;
import static com.watchtogether.movie.MovieRepository.toSet;

import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieFilters;
import com.watchtogether.movie.MovieRepository;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class RoomRepository {

    private final JdbcClient jdbc;

    RoomRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    long insertRoom(String code, String name, MovieFilters filters, int nextPage) {
        return jdbc.sql("""
                insert into rooms (code, name, genre_ids, year_from, year_to, max_runtime, provider_ids, next_page)
                values (:code, :name, cast(:genreIds as int[]), :yearFrom, :yearTo, :maxRuntime,
                        cast(:providerIds as int[]), :nextPage)
                returning id
                """)
                .param("code", code)
                .param("name", name)
                .param("genreIds", toArrayLiteral(filters.genreIds()))
                .param("yearFrom", filters.yearFrom())
                .param("yearTo", filters.yearTo())
                .param("maxRuntime", filters.maxRuntime())
                .param("providerIds", toArrayLiteral(filters.providerIds()))
                .param("nextPage", nextPage)
                .query(Long.class)
                .single();
    }

    Optional<Room> findByCode(String code) {
        return jdbc.sql("select * from rooms where code = :code")
                .param("code", code)
                .query((rs, row) -> new Room(
                        rs.getLong("id"),
                        rs.getString("code"),
                        rs.getString("name"),
                        new MovieFilters(
                                toSet(rs.getArray("genre_ids")),
                                rs.getObject("year_from", Integer.class),
                                rs.getObject("year_to", Integer.class),
                                rs.getObject("max_runtime", Integer.class),
                                toSet(rs.getArray("provider_ids"))),
                        rs.getInt("next_page")))
                .optional();
    }

    void updateFilters(long roomId, MovieFilters filters, int nextPage) {
        jdbc.sql("""
                update rooms set genre_ids = cast(:genreIds as int[]), year_from = :yearFrom, year_to = :yearTo,
                    max_runtime = :maxRuntime, provider_ids = cast(:providerIds as int[]), next_page = :nextPage
                where id = :id
                """)
                .param("genreIds", toArrayLiteral(filters.genreIds()))
                .param("yearFrom", filters.yearFrom())
                .param("yearTo", filters.yearTo())
                .param("maxRuntime", filters.maxRuntime())
                .param("providerIds", toArrayLiteral(filters.providerIds()))
                .param("nextPage", nextPage)
                .param("id", roomId)
                .update();
    }

    /** Does nothing when another request already moved the room to a different page. */
    void advancePage(Room from, int nextPage) {
        jdbc.sql("update rooms set next_page = :next where id = :id and next_page = :current")
                .param("next", nextPage)
                .param("id", from.id())
                .param("current", from.nextPage())
                .update();
    }

    void insertMember(long roomId, String nickname, String tokenHash, boolean host) {
        jdbc.sql("""
                insert into members (room_id, nickname, token_hash, is_host)
                values (:roomId, :nickname, :tokenHash, :host)
                """)
                .param("roomId", roomId)
                .param("nickname", nickname)
                .param("tokenHash", tokenHash)
                .param("host", host)
                .update();
    }

    Optional<Member> findMember(long roomId, String tokenHash) {
        return jdbc.sql("""
                select id, nickname, is_host as host from members
                where room_id = :roomId and token_hash = :tokenHash
                """)
                .param("roomId", roomId)
                .param("tokenHash", tokenHash)
                .query(Member.class)
                .optional();
    }

    List<Member> members(long roomId) {
        return jdbc.sql("select id, nickname, is_host as host from members where room_id = :roomId order by id")
                .param("roomId", roomId)
                .query(Member.class)
                .list();
    }

    void addMovies(long roomId, Collection<Movie> movies) {
        for (Movie movie : movies) {
            jdbc.sql("""
                    insert into room_movies (room_id, movie_id) values (:roomId, :movieId)
                    on conflict do nothing
                    """)
                    .param("roomId", roomId)
                    .param("movieId", movie.id())
                    .update();
        }
    }

    List<RoomMovie> movies(long roomId) {
        return jdbc.sql("""
                select m.*, rm.watched_at is not null as watched
                from room_movies rm join movies m on m.id = rm.movie_id
                where rm.room_id = :roomId
                order by rm.position
                """)
                .param("roomId", roomId)
                .query((rs, row) -> new RoomMovie(MovieRepository.mapMovie(rs), rs.getBoolean("watched")))
                .list();
    }

    /** Empty when the movie does not belong to the room. */
    Optional<Boolean> findWatched(long roomId, int movieId) {
        return jdbc.sql("""
                select watched_at is not null from room_movies where room_id = :roomId and movie_id = :movieId
                """)
                .param("roomId", roomId)
                .param("movieId", movieId)
                .query(Boolean.class)
                .optional();
    }

    void markWatched(long roomId, int movieId) {
        jdbc.sql("""
                update room_movies set watched_at = coalesce(watched_at, now())
                where room_id = :roomId and movie_id = :movieId
                """)
                .param("roomId", roomId)
                .param("movieId", movieId)
                .update();
    }

    List<Vote> votes(long roomId) {
        return jdbc.sql("select member_id, movie_id, liked from votes where room_id = :roomId")
                .param("roomId", roomId)
                .query(Vote.class)
                .list();
    }

    void saveVote(long roomId, Vote vote) {
        jdbc.sql("""
                insert into votes (member_id, room_id, movie_id, liked)
                values (:memberId, :roomId, :movieId, :liked)
                on conflict (member_id, movie_id) do update set liked = excluded.liked
                """)
                .param("memberId", vote.memberId())
                .param("roomId", roomId)
                .param("movieId", vote.movieId())
                .param("liked", vote.liked())
                .update();
    }

    void deleteVote(long memberId, int movieId) {
        jdbc.sql("delete from votes where member_id = :memberId and movie_id = :movieId")
                .param("memberId", memberId)
                .param("movieId", movieId)
                .update();
    }
}
