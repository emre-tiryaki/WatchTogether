package com.watchtogether.room;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RoomCodeGeneratorTest {

    @RepeatedTest(20)
    void generatesSixCharactersFromTheAlphabet() {
        String code = new RoomCodeGenerator().generate(c -> false);

        assertThat(code).hasSize(RoomCodeGenerator.LENGTH);
        assertThat(code.chars()).allMatch(ch -> RoomCodeGenerator.ALPHABET.indexOf(ch) >= 0);
        assertThat(RoomCodeGenerator.isValid(code)).isTrue();
    }

    @Test
    void retriesUntilCodeIsFree() {
        Set<String> seen = new HashSet<>();
        AtomicInteger calls = new AtomicInteger();

        String code = new RoomCodeGenerator(new Random(42)).generate(c -> {
            seen.add(c);
            return calls.incrementAndGet() <= 3;
        });

        assertThat(calls.get()).isEqualTo(4);
        assertThat(seen).contains(code);
    }

    @Test
    void sameSeedGivesSameCode() {
        assertThat(new RoomCodeGenerator(new Random(7)).generate(c -> false))
                .isEqualTo(new RoomCodeGenerator(new Random(7)).generate(c -> false));
    }

    @Test
    void failsAfterMaxAttempts() {
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> new RoomCodeGenerator().generate(c -> {
            calls.incrementAndGet();
            return true;
        })).isInstanceOf(IllegalStateException.class);
        assertThat(calls.get()).isEqualTo(RoomCodeGenerator.MAX_ATTEMPTS);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ABCDEF", "XYZ234", "222222"})
    void acceptsValidCodes(String code) {
        assertThat(RoomCodeGenerator.isValid(code)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"ABCDE", "ABCDEFG", "abcdef", "ABCDE0", "ABCDEO", "ABCDE1", "ABCDEI", "ABC DE", "ABC-EF"})
    void rejectsInvalidCodes(String code) {
        assertThat(RoomCodeGenerator.isValid(code)).isFalse();
    }
}
