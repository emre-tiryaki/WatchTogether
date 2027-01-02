package com.watchtogether.agent;

import static com.watchtogether.agent.Scenario.Action.NO;
import static com.watchtogether.agent.Scenario.Action.START;
import static com.watchtogether.agent.Scenario.Action.VOTE_REST;
import static com.watchtogether.agent.Scenario.Action.WANT;
import static org.assertj.core.api.Assertions.assertThat;

import com.watchtogether.agent.AppClient.Member;
import com.watchtogether.agent.AppClient.Movie;
import com.watchtogether.agent.AppClient.RoomView;
import com.watchtogether.agent.Scenario.Action;
import com.watchtogether.agent.Scenario.Step;
import com.watchtogether.agent.ScenarioResult.Violation;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Feeds the oracle views of a broken application and expects it to notice. */
class OracleTest {

    private static final Map<Integer, String> NAMES = Map.of(1, "ann", 2, "bob");

    private final RoomModel room = new RoomModel(2);

    private void step(Action action, int member, int movie) {
        room.apply(new Step(action, member, movie));
        if (action == START) {
            room.dealt(List.of(10L, 20L));
        }
    }

    /** Movie 10 has no objection, movie 20 has two. */
    private void finished() {
        step(START, 1, 0);
        step(WANT, 1, 1);
        step(WANT, 2, 1);
        step(VOTE_REST, 0, 0);
    }

    private List<String> rules(RoomView view, Set<Long> deck) {
        return Oracle.check(room, NAMES, 1, view, deck, "step").stream().map(Violation::rule).distinct().toList();
    }

    private static RoomView view(String status, String host, int annVotes, int bobVotes, Long result, boolean unanimous) {
        return new RoomView("ABCDEF", status, host,
                List.of(new Member("ann", annVotes, annVotes == 2), new Member("bob", bobVotes, bobVotes == 2)),
                result == null ? null : new Movie(result, "M" + result), unanimous);
    }

    @Test
    void acceptsCorrectViews() {
        assertThat(rules(view("LOBBY", "ann", 0, 0, null, false), null)).isEmpty();
        step(START, 1, 0);
        assertThat(rules(view("SWIPING", "ann", 0, 0, null, false), Set.of(10L, 20L))).isEmpty();
        step(WANT, 1, 1);
        assertThat(rules(view("SWIPING", "ann", 1, 0, null, false), Set.of(20L))).isEmpty();
    }

    @Test
    void acceptsACorrectResult() {
        finished();
        assertThat(rules(view("FINISHED", "ann", 2, 2, 10L, true), Set.of())).isEmpty();
    }

    @Test
    void reportsAWrongStart() {
        assertThat(rules(view("SWIPING", "ann", 0, 0, null, false), null)).containsExactly("R1");
    }

    @Test
    void reportsAWrongDeck() {
        step(START, 1, 0);
        step(WANT, 1, 1);
        assertThat(rules(view("SWIPING", "ann", 1, 0, null, false), Set.of(10L, 20L))).containsExactly("R3");
        assertThat(rules(view("SWIPING", "ann", 1, 0, null, false), Set.of())).containsExactly("R3");
    }

    @Test
    void reportsAWrongVoteCount() {
        step(START, 1, 0);
        step(WANT, 1, 1);
        assertThat(rules(view("SWIPING", "ann", 2, 0, null, false), Set.of(20L))).containsExactly("R4");
    }

    @Test
    void reportsARoomThatFinishesTooEarlyOrTooLate() {
        step(START, 1, 0);
        assertThat(rules(view("FINISHED", "ann", 0, 0, null, false), Set.of(10L, 20L))).containsExactly("R5");
        step(VOTE_REST, 0, 0);
        assertThat(rules(view("SWIPING", "ann", 2, 2, null, false), Set.of())).containsExactly("R5");
    }

    @Test
    void reportsAWrongChoice() {
        finished();
        assertThat(rules(view("FINISHED", "ann", 2, 2, 20L, false), Set.of())).contains("R6");
        assertThat(rules(view("FINISHED", "ann", 2, 2, null, false), Set.of())).containsExactly("R6");
        assertThat(rules(view("FINISHED", "ann", 2, 2, 99L, true), Set.of())).contains("R6");
    }

    @Test
    void reportsAChoiceAlthoughEverybodyObjects() {
        step(START, 1, 0);
        step(VOTE_REST, 0, 0);
        assertThat(rules(view("FINISHED", "ann", 2, 2, null, false), Set.of())).isEmpty();
        assertThat(rules(view("FINISHED", "ann", 2, 2, 10L, false), Set.of())).containsExactly("R6");
    }

    @Test
    void reportsAWrongUnanimousFlag() {
        finished();
        assertThat(rules(view("FINISHED", "ann", 2, 2, 10L, false), Set.of())).containsExactly("R7");
    }

    @Test
    void reportsAnObjectionThatCountsAsUnanimous() {
        step(START, 1, 0);
        step(WANT, 1, 1);
        step(NO, 2, 1);
        step(VOTE_REST, 0, 0);
        assertThat(rules(view("FINISHED", "ann", 2, 2, 10L, true), Set.of())).containsExactly("R7");
    }

    @Test
    void reportsWrongMembersAndHosts() {
        assertThat(rules(view("LOBBY", "bob", 0, 0, null, false), null)).containsExactly("R8");
        assertThat(rules(new RoomView("ABCDEF", "LOBBY", "ann", List.of(new Member("ann", 0, false)), null, false),
                null)).containsExactly("R8");
    }
}
