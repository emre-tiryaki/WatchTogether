package com.watchtogether.agent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Collects the names of the project's JUnit tests, which say what each one checks. */
final class ExistingTests {

    /** The method after a test annotation, whatever other annotations are in between. */
    private static final Pattern TEST =
            Pattern.compile("@(?:Parameterized)?Test\\b.*?\\bvoid (\\w+)\\(", Pattern.DOTALL);

    private ExistingTests() {
    }

    static List<String> in(Path directory) {
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(file -> file.toString().endsWith(".java"))
                    .sorted()
                    .flatMap(file -> TEST.matcher(read(file)).results()
                            .map(match -> file.getFileName().toString().replace(".java", ".") + match.group(1)))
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
