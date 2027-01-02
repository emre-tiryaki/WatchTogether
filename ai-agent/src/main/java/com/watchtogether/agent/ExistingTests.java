package com.watchtogether.agent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Collects the display names of the project's JUnit tests. */
final class ExistingTests {

    private static final Pattern DISPLAY_NAME = Pattern.compile("@DisplayName\\(\"([^\"]+)\"\\)");

    private ExistingTests() {
    }

    static List<String> in(Path directory) {
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(file -> file.toString().endsWith(".java"))
                    .sorted()
                    .flatMap(file -> DISPLAY_NAME.matcher(read(file)).results().map(match -> match.group(1)))
                    .toList();
        } catch (IOException e) {
            throw new AgentException("Cannot read the existing tests in " + directory, e);
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new AgentException("Cannot read " + file, e);
        }
    }
}
