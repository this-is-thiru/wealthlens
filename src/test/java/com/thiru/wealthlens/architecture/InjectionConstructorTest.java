package com.thiru.wealthlens.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A Spring bean takes its dependencies through {@code @RequiredArgsConstructor} (CLAUDE.md, Conventions): only its {@code final}
 * fields are injected, so a field added without {@code final} is not silently made a constructor argument. Lombok's annotations
 * are kept only in source, which ArchUnit never sees, so the source is read (W-444).
 */
class InjectionConstructorTest {

    private static final Path MAIN = Path.of("src/main/java");
    private static final Pattern BEAN = Pattern.compile("(?m)^@(Service|Component|Controller|RestController|Configuration)\\b");
    private static final Pattern ALL_ARGS = Pattern.compile("(?m)^@AllArgsConstructor\\b");

    @Test
    void springBeans_whenTheyTakeDependencies_useRequiredArgsConstructor() throws IOException {
        // Given
        List<String> offenders;
        try (Stream<Path> files = Files.walk(MAIN)) {
            offenders = files.filter(file -> file.toString().endsWith(".java"))
                    .filter(InjectionConstructorTest::isBeanWithAllArgsConstructor)
                    .map(file -> MAIN.relativize(file).toString())
                    .sorted()
                    .toList();
        }

        // Then
        assertThat(offenders).as("Spring beans with @AllArgsConstructor; use @RequiredArgsConstructor").isEmpty();
    }

    private static boolean isBeanWithAllArgsConstructor(Path file) {
        try {
            String source = Files.readString(file);
            return BEAN.matcher(source).find() && ALL_ARGS.matcher(source).find();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
