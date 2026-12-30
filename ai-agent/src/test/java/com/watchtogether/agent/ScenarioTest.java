package com.watchtogether.agent;

import static com.watchtogether.agent.Scenario.Action.GUEST_FILTER;
import static com.watchtogether.agent.Scenario.Action.JOIN;
import static com.watchtogether.agent.Scenario.Action.LIKE;
import static org.assertj.core.api.Assertions.assertThat;

import com.watchtogether.agent.Scenario.Step;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ScenarioTest {

    @Test
    @DisplayName("A joined member can act, one who is not there cannot")
    void memberNumbers() {
        assertThat(scenario(new Step(JOIN, 0, 0), new Step(LIKE, 3, 1)).problems()).isEmpty();
        assertThat(scenario(new Step(LIKE, 3, 1), new Step(JOIN, 0, 0)).problems()).hasSize(1);
        assertThat(scenario(new Step(LIKE, 0, 1)).problems()).hasSize(1);
    }

    @Test
    @DisplayName("Unknown movies, a host acting as guest and empty scenarios are rejected")
    void invalidSteps() {
        assertThat(scenario(new Step(LIKE, 1, 0)).problems()).hasSize(1);
        assertThat(scenario(new Step(GUEST_FILTER, 1, 0)).problems()).hasSize(1);
        assertThat(scenario().problems()).hasSize(1);
    }

    private static Scenario scenario(Step... steps) {
        return new Scenario("name", "goal", 2, List.of(steps));
    }
}
