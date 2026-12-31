package com.watchtogether.room;

import com.watchtogether.domain.Choice;
import com.watchtogether.movie.Movie;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Picks the movie of a room once every member has voted for the whole deck. Pure logic, no I/O. */
@Component
public class MatchCalculator {

    /**
     * How much more a member counts for a movie they want than for one they would not mind. The taste of a member moves
     * a movie by at most as much: 0 to 1 from the profile and -1 to 1 from the votes.
     */
    public static final int WANT_WEIGHT = 3;

    /**
     * Returns the movie that the fewest members have seen or refused. Among those, the one that fits the wishes and
     * the taste of all members best wins (ties: deck order). Empty when everyone objects to every movie.
     *
     * @param members taste by user id
     */
    public Optional<MatchResult> evaluate(List<Movie> deck, Map<Long, MemberTaste> members, Collection<Vote> votes) {
        if (members.isEmpty()) {
            throw new IllegalArgumentException("a room needs at least one member");
        }
        Map<Long, Map<Long, Choice>> choices = new HashMap<>();
        for (Vote vote : votes) {
            choices.computeIfAbsent(vote.userId(), id -> new HashMap<>()).put(vote.movieId(), vote.choice());
        }
        Map<Long, Map<Integer, Double>> recentTastes = new HashMap<>();
        members.keySet().forEach(user -> recentTastes.put(user, recentTaste(deck, choices.getOrDefault(user, Map.of()))));

        Movie best = null;
        long fewestObjections = members.size();
        double bestScore = 0;
        for (Movie movie : deck) {
            long objections = 0;
            double score = 0;
            for (Map.Entry<Long, MemberTaste> member : members.entrySet()) {
                Choice choice = choices.getOrDefault(member.getKey(), Map.of()).get(movie.id());
                if (choice == Choice.NO || choice == Choice.WATCHED) {
                    objections++;
                }
                score += (choice == Choice.WANT ? WANT_WEIGHT : 0) + profileFit(movie, member.getValue())
                        + average(movie, recentTastes.get(member.getKey()));
            }
            if (objections < fewestObjections
                    || best != null && objections == fewestObjections && score > bestScore) {
                best = movie;
                fewestObjections = objections;
                bestScore = score;
            }
        }
        return best == null ? Optional.empty() : Optional.of(new MatchResult(best.id(), fewestObjections == 0));
    }

    /**
     * What the votes of one member say about each genre, from -1 (refused all its movies) to 1 (wants them all).
     * Movies they have seen are left out: that says nothing about whether they liked them.
     */
    private static Map<Integer, Double> recentTaste(List<Movie> deck, Map<Long, Choice> choices) {
        record Opinion(int genre, int value) {
        }
        return deck.stream()
                .filter(movie -> choices.containsKey(movie.id()) && choices.get(movie.id()) != Choice.WATCHED)
                .flatMap(movie -> movie.genreIds().stream().map(genre -> new Opinion(genre, value(choices.get(movie.id())))))
                .collect(Collectors.groupingBy(Opinion::genre, Collectors.averagingInt(Opinion::value)));
    }

    private static int value(Choice choice) {
        return choice == Choice.WANT ? 1 : choice == Choice.NO ? -1 : 0;
    }

    /** 1 for a movie they like already, otherwise the share of its genres that they like. */
    private static double profileFit(Movie movie, MemberTaste taste) {
        if (taste.liked().contains(movie.id())) {
            return 1;
        }
        return average(movie, taste.genres().stream().collect(Collectors.toMap(genre -> genre, genre -> 1.0)));
    }

    /** The average over the genres of the movie, so movies with many genres have no advantage. */
    private static double average(Movie movie, Map<Integer, Double> genreValues) {
        return movie.genreIds().stream().mapToDouble(genre -> genreValues.getOrDefault(genre, 0.0)).average().orElse(0);
    }
}
