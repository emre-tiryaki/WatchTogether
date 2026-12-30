package com.watchtogether.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.watchtogether.agent.AppClient.Movie;
import com.watchtogether.agent.AppClient.Result;
import com.watchtogether.agent.AppClient.RoomView;
import com.watchtogether.agent.ScenarioResult.Violation;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Feeds the oracle views of a broken application and expects it to notice. */
class OracleTest {

    private static final Movie A = new Movie(1, "A", 90);
    private static final Movie B = new Movie(2, "B", 150);

    private final ExpectedRoom room = new ExpectedRoom(List.of(A, B), 2);

    @Test
    @DisplayName("Oracle accepts a correct view")
    void correctView() {
        room.voted(1, 1, true);
        room.voted(2, 1, true);

        assertThat(rules(List.of(B), result(A, "MATCH", 2, 0))).isEmpty();
    }

    @Test
    @DisplayName("Oracle reports a match on a passed movie (R1)")
    void passedMatch() {
        room.voted(1, 1, true);
        room.voted(2, 1, false);

        assertThat(rules(List.of(B), result(A, "MATCH", 1, 1))).containsExactly("R1");
    }

    @Test
    @DisplayName("Oracle reports premature, missing and miscounted matches (R2)")
    void wrongMatch() {
        room.voted(1, 1, true);
        assertThat(rules(List.of(B), result(A, "MATCH", 1, 0))).containsExactly("R2");
        assertThat(rules(List.of(B), result(A, "NO_OBJECTION", 2, 0))).containsExactly("R2");

        room.voted(2, 1, true);
        assertThat(rules(List.of(B))).containsExactly("R2");
    }

    @Test
    @DisplayName("Oracle reports watched movies that are still shown (R3)")
    void watched() {
        room.watched(1);

        assertThat(rules(List.of(A, B))).containsExactly("R3");
    }

    @Test
    @DisplayName("Oracle reports movies outside the filters (R4)")
    void filteredOut() {
        room.runtimeLimited(100);

        assertThat(rules(List.of(A, B))).containsExactly("R4");
    }

    @Test
    @DisplayName("Oracle reports decks that do not follow the member's votes (R5)")
    void deck() {
        room.voted(1, 1, false);
        assertThat(rules(List.of(A, B))).containsExactly("R5");

        room.voteTakenBack(1, 1);
        assertThat(rules(List.of(B))).containsExactly("R5");
    }

    @Test
    @DisplayName("Oracle reports results in the wrong order (R7)")
    void order() {
        room.voted(1, 1, true);
        room.voted(2, 1, true);
        room.voted(1, 2, true);

        assertThat(rules(List.of(), result(B, "NO_OBJECTION", 1, 0), result(A, "MATCH", 2, 0)))
                .containsExactly("R7");
    }

    private List<String> rules(List<Movie> deck, Result... results) {
        return Oracle.check(room, 1, new RoomView(deck, List.of(results)), "step").stream()
                .map(Violation::rule).toList();
    }

    private static Result result(Movie movie, String verdict, int likes, int passes) {
        return new Result(movie, verdict, likes, passes);
    }
}
