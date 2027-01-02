package com.watchtogether.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExistingTestsTest {

    @Test
    void readsTheNamesOfTestMethodsOnly(@TempDir Path directory) throws IOException {
        Files.writeString(directory.resolve("RoomTest.java"), """
                class RoomTest {
                    @BeforeEach
                    void setUp() {}
                    @Test
                    void hostStarts() throws Exception {}
                    @ParameterizedTest
                    @ValueSource(strings = {"a", "b"})
                    void refusesBadCodes(String code) {}
                    private void helper() {}
                }
                """);

        assertThat(ExistingTests.in(directory)).containsExactly("RoomTest.hostStarts", "RoomTest.refusesBadCodes");
    }
}
