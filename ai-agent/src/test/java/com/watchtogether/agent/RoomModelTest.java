package com.watchtogether.agent;

import static com.watchtogether.agent.Scenario.Action.GUEST_REMOVE;
import static com.watchtogether.agent.Scenario.Action.JOIN;
import static com.watchtogether.agent.Scenario.Action.LEAVE;
import static com.watchtogether.agent.Scenario.Action.MAYBE;
import static com.watchtogether.agent.Scenario.Action.NO;
import static com.watchtogether.agent.Scenario.Action.REMOVE;
import static com.watchtogether.agent.Scenario.Action.START;
import static com.watchtogether.agent.Scenario.Action.VOTE_REST;
import static com.watchtogether.agent.Scenario.Action.WANT;
import static org.assertj.core.api.Assertions.assertThat;

import com.watchtogether.agent.RoomModel.Outcome;
import com.watchtogether.agent.RoomModel.Status;
import com.watchtogether.agent.Scenario.Action;
import com.watchtogether.agent.Scenario.Step;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RoomModelTest {

    private final RoomModel room = new RoomModel(2);

    private Outcome apply(Action action, int member, int movie) {
        Step step = new Step(action, member, movie);
        assertThat(room.problem(step)).isEmpty();
        return room.apply(step);
    }

    private void started() {
        assertThat(apply(START, 1, 0).status()).isEqualTo(200);
        room.dealt(List.of(10L, 20L));
    }

    @Test
    void onlyTheHostStartsAndOnlyOnce() {
        assertThat(apply(START, 2, 0)).satisfies(o -> assertThat(o.status()).isEqualTo(403))
                .satisfies(o -> assertThat(o.exercised()).containsExactly("R1"));
        assertThat(room.status()).isEqualTo(Status.LOBBY);
        started();
        assertThat(room.status()).isEqualTo(Status.SWIPING);
        assertThat(apply(START, 1, 0).status()).isEqualTo(409);
    }

    @Test
    void oneMemberCannotStart() {
        RoomModel single = new RoomModel(1);
        assertThat(single.apply(new Step(START, 1, 0)).status()).isEqualTo(409);
        assertThat(single.status()).isEqualTo(Status.LOBBY);
    }

    @Test
    void joiningWorksOnlyBeforeTheStart() {
        assertThat(apply(JOIN, 0, 0).status()).isEqualTo(200);
        assertThat(room.members()).containsExactly(1, 2, 3);
        started();
        Outcome late = apply(JOIN, 0, 0);
        assertThat(late.status()).isEqualTo(409);
        assertThat(late.exercised()).containsExactly("R2");
        assertThat(room.members()).containsExactly(1, 2, 3);
    }

    @Test
    void aVoteTakesTheMovieOutOfOneDeckAndCountsOnce() {
        assertThat(apply(WANT, 1, 1).status()).isEqualTo(409);
        started();
        assertThat(apply(WANT, 1, 1).status()).isEqualTo(200);
        assertThat(room.remaining(1)).containsExactly(20L);
        assertThat(room.remaining(2)).containsExactlyInAnyOrder(10L, 20L);
        Outcome again = apply(NO, 1, 1);
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.exercised()).containsExactly("R4");
        assertThat(room.objections()).containsEntry(10L, 0);
        assertThat(room.votes(1)).isEqualTo(1);
    }

    @Test
    void theLastVoteFinishesTheRoom() {
        started();
        apply(WANT, 1, 1);
        apply(MAYBE, 2, 1);
        apply(VOTE_REST, 1, 0);
        assertThat(room.status()).isEqualTo(Status.SWIPING);
        assertThat(apply(VOTE_REST, 0, 0).exercised()).contains("R5", "R6", "R7");
        assertThat(room.status()).isEqualTo(Status.FINISHED);
        assertThat(room.objections()).isEqualTo(Map.of(10L, 0, 20L, 2));
        assertThat(apply(WANT, 1, 1).status()).isEqualTo(409);
        assertThat(apply(LEAVE, 1, 0).status()).isEqualTo(409);
    }

    @Test
    void leavingPassesTheHostOnDropsVotesAndCanFinishTheRoom() {
        apply(JOIN, 0, 0);
        started();
        apply(NO, 1, 1);
        apply(VOTE_REST, 2, 0);
        apply(VOTE_REST, 3, 0);
        Outcome left = apply(LEAVE, 1, 0);
        assertThat(left.status()).isEqualTo(204);
        assertThat(left.exercised()).contains("R8", "R5");
        assertThat(room.host()).isEqualTo(2);
        assertThat(room.status()).isEqualTo(Status.FINISHED);
        assertThat(room.objections()).containsEntry(10L, 2);
    }

    @Test
    void onlyTheHostRemovesOthers() {
        assertThat(apply(GUEST_REMOVE, 2, 0).status()).isEqualTo(403);
        assertThat(apply(REMOVE, 2, 0).status()).isEqualTo(204);
        assertThat(room.members()).containsExactly(1);
    }

    @Test
    void stepsThatCannotBeExecutedAreNamed() {
        assertThat(room.problem(new Step(WANT, 3, 1))).isPresent();
        assertThat(room.problem(new Step(WANT, 1, 0))).isPresent();
        assertThat(room.problem(new Step(WANT, 1, Scenario.MOVIES + 1))).isPresent();
        assertThat(room.problem(new Step(VOTE_REST, 1, 0))).isPresent(); // not started
        assertThat(room.problem(new Step(REMOVE, 1, 0))).isPresent();
        assertThat(room.problem(new Step(GUEST_REMOVE, 1, 0))).isPresent();
        room.apply(new Step(REMOVE, 2, 0));
        assertThat(room.problem(new Step(WANT, 2, 1))).isPresent();
        assertThat(room.problem(new Step(LEAVE, 1, 0))).isPresent(); // would delete the room
    }
}
