package io.github.victoriaCat.callback_triage;

import java.nio.file.Path;

import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Points the datasource at a temporary SQLite file, so tests never touch callbacks.db, and turns on the "test"
 * profile ({@code application-test.yaml}), so tests never write to logs/callbacks.log.
 */
@ActiveProfiles("test")
public abstract class TestDatabase {

	@TempDir
	static Path tempDir;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + tempDir.resolve("test.db"));
	}
}
