package com.watchtogether.agent;

import static com.watchtogether.agent.Scenario.Action.JOIN;
import static com.watchtogether.agent.Scenario.Action.LEAVE;
import static com.watchtogether.agent.Scenario.Action.START;
import static com.watchtogether.agent.Scenario.Action.VOTE_REST;
import static com.watchtogether.agent.Scenario.Action.WANT;
import static org.assertj.core.api.Assertions.assertThat;

import com.watchtogether.agent.Scenario.Step;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScenarioTest {

    @Test
    void aJoinedMemberCanActOneWhoIsNotThereCannot() {
        // The model fills in any member number for JOIN. That crashed the agent once.
        assertThat(scenario(new Step(JOIN, 4, 0), new Step(START, 1, 0), new Step(WANT, 3, 1)).problems()).isEmpty();
        assertThat(scenario(new Step(START, 1, 0), new Step(JOIN, 3, 0), new Step(WANT, 3, 1)).problems()).hasSize(1);
        assertThat(scenario(new Step(LEAVE, 2, 0), new Step(WANT, 2, 1)).problems()).hasSize(1);
        assertThat(scenario(new Step(START, 1, 0), new Step(VOTE_REST, 9, 0)).problems()).hasSize(1);
    }

    @Test
    void stepsAfterTheEndOfTheVotingAreStillExecutable() {
        assertThat(scenario(new Step(START, 1, 0), new Step(VOTE_REST, 0, 0), new Step(WANT, 1, 1)).problems())
                .isEmpty();
    }

    @Test
    void incompleteScenariosAreRejected() {
        assertThat(scenario().problems()).hasSize(1);
        assertThat(scenario(new Step(null, 1, 1)).problems()).hasSize(1);
        assertThat(scenario((Step) null).problems()).hasSize(1);
        assertThat(new Scenario("n", "g", 0, List.of(new Step(START, 1, 0))).problems()).isNotEmpty();
        assertThat(new Scenario("n", "g", 2, null).problems()).hasSize(1);
    }

    private static Scenario scenario(Step... steps) {
        return new Scenario("name", "goal", 2, Arrays.asList(steps));
    }
}
