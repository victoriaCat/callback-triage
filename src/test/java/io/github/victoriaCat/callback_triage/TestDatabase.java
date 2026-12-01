package io.github.victoriaCat.callback_triage;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Gives each test application context its own SQLite file under {@code target/test-databases/}, so tests never
 * touch callbacks.db, and turns on the "test" profile ({@code application-test.yaml}), so tests never write to
 * logs/callbacks.log.
 * <p>
 * The files are never deleted while tests run: Spring keeps each context, and its open database connection, alive
 * until the test JVM ends, and Windows can't delete a file that is still open. {@code target/} is the build folder,
 * so the files are git-ignored and removed by {@code mvn clean}.
 */
@ActiveProfiles("test")
public abstract class TestDatabase {

    static final Path DATABASE_DIR = Path.of("target", "test-databases");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        // Pick the file once per context; the supplier may be called more than once.
        Path file = newDatabaseFile();
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + file);
    }

    private static Path newDatabaseFile() {
        try {
            Files.createDirectories(DATABASE_DIR);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return DATABASE_DIR.resolve(UUID.randomUUID() + ".db").toAbsolutePath();
    }
}
