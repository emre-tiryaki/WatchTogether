package com.watchtogether.room;

import static java.util.Comparator.comparing;
import static java.util.Comparator.comparingInt;

import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieFilters;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Turns a room's movies and votes into each member's deck and the group's ranked results. */
final class GroupMatcher {

    record Result(Movie movie, Verdict verdict, int likes, int passes) {
    }

    private final int memberCount;
    private final List<Movie> candidates;
    private final Map<Integer, List<Vote>> votesByMovie;
    private final GenreTaste taste;

    GroupMatcher(int memberCount, MovieFilters filters, List<RoomMovie> roomMovies, Collection<Vote> votes) {
        this.memberCount = memberCount;
        this.candidates = roomMovies.stream()
                .filter(roomMovie -> !roomMovie.watched())
                .map(RoomMovie::movie)
                .filter(filters::matches)
                .toList();
        this.votesByMovie = votes.stream().collect(Collectors.groupingBy(Vote::movieId));
        this.taste = new GenreTaste(
                roomMovies.stream().map(RoomMovie::movie).collect(Collectors.toMap(Movie::id, Function.identity())),
                votes);
    }

    /** Movies this member has not voted on; the ones closest to a match come first. */
    List<Movie> deckFor(long memberId) {
        return candidates.stream()
                .filter(movie -> votes(movie).stream().noneMatch(vote -> vote.memberId() == memberId))
                .sorted(Comparator.<Movie, Boolean>comparing(movie -> passes(movie) > 0)
                        .thenComparing(comparingInt(this::likes).reversed())
                        .thenComparing(comparing(taste::affinity).reversed()))
                .toList();
    }

    List<Result> results() {
        return candidates.stream()
                .map(movie -> new Result(
                        movie, Verdict.of(memberCount, likes(movie), passes(movie)), likes(movie), passes(movie)))
                .filter(result -> result.verdict() != Verdict.UNDECIDED)
                .sorted(comparing(Result::verdict)
                        .thenComparing(comparingInt(Result::likes).reversed())
                        .thenComparing(Comparator.<Result>comparingDouble(r -> taste.affinity(r.movie())).reversed())
                        .thenComparing(Comparator.<Result>comparingDouble(r -> r.movie().rating()).reversed())
                        .thenComparing(result -> result.movie().id()))
                .toList();
    }

    private List<Vote> votes(Movie movie) {
        return votesByMovie.getOrDefault(movie.id(), List.of());
    }

    private int likes(Movie movie) {
        return (int) votes(movie).stream().filter(Vote::liked).count();
    }

    private int passes(Movie movie) {
        return votes(movie).size() - likes(movie);
    }
}
