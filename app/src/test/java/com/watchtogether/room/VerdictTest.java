package com.watchtogether.room;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class VerdictTest {

    @ParameterizedTest(name = "{0} members, {1} likes, {2} passes -> {3}")
    @DisplayName("Verdict follows the group's votes")
    @CsvSource({
            "2, 2, 0, MATCH",
            "4, 4, 0, MATCH",
            "1, 1, 0, NO_OBJECTION",
            "3, 2, 0, NO_OBJECTION",
            "3, 1, 0, NO_OBJECTION",
            "3, 2, 1, MAJORITY",
            "4, 2, 2, UNDECIDED",
            "2, 1, 1, UNDECIDED",
            "3, 0, 0, UNDECIDED",
            "3, 0, 3, UNDECIDED",
    })
    void verdict(int members, int likes, int passes, Verdict expected) {
        assertThat(Verdict.of(members, likes, passes)).isEqualTo(expected);
    }
}
