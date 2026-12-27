package com.watchtogether.room;

import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieFilters;
import java.util.List;

/** Everything one member sees in a room. */
public record RoomView(
        String code,
        String name,
        MovieFilters filters,
        boolean hasMore,
        MemberView me,
        List<MemberView> members,
        List<Movie> deck,
        List<ResultView> results,
        List<Movie> watched) {

    public record MemberView(String nickname, boolean host, int voteCount) {
    }

    public record ResultView(Movie movie, Verdict verdict, int likes, int passes, List<Ballot> ballots) {
    }

    /** @param liked null while the member has not voted */
    public record Ballot(String nickname, Boolean liked) {
    }
}
