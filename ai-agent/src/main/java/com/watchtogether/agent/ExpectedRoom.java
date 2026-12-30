package com.watchtogether.agent;

import com.watchtogether.agent.AppClient.Movie;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The agent's own record of what happened in a room, kept independently of the application. */
class ExpectedRoom {

    private final List<Movie> movies;
    private final Map<Integer, Map<Integer, Boolean>> votesByMovie = new HashMap<>();
    private final Set<Integer> watched = new HashSet<>();
    private int memberCount;
    private int maxRuntime = Integer.MAX_VALUE;

    ExpectedRoom(List<Movie> movies, int memberCount) {
        this.movies = List.copyOf(movies);
        this.memberCount = memberCount;
    }

    List<Movie> movies() {
        return movies;
    }

    void memberJoined() {
        memberCount++;
    }

    void voted(int member, int movieId, boolean liked) {
        votesByMovie.computeIfAbsent(movieId, id -> new HashMap<>()).put(member, liked);
    }

    void voteTakenBack(int member, int movieId) {
        votes(movieId).remove(member);
    }

    void watched(int movieId) {
        watched.add(movieId);
    }

    void runtimeLimited(int minutes) {
        maxRuntime = minutes;
    }

    int maxRuntime() {
        return maxRuntime;
    }

    boolean isWatched(int movieId) {
        return watched.contains(movieId);
    }

    boolean fitsFilter(Movie movie) {
        return maxRuntime == Integer.MAX_VALUE || movie.runtime() != null && movie.runtime() <= maxRuntime;
    }

    boolean hasVoted(int member, int movieId) {
        return votes(movieId).containsKey(member);
    }

    int likes(int movieId) {
        return (int) votes(movieId).values().stream().filter(liked -> liked).count();
    }

    int passes(int movieId) {
        return votes(movieId).size() - likes(movieId);
    }

    boolean isMatch(int movieId) {
        return memberCount >= 2 && likes(movieId) == memberCount;
    }

    private Map<Integer, Boolean> votes(int movieId) {
        return votesByMovie.getOrDefault(movieId, new HashMap<>());
    }
}
