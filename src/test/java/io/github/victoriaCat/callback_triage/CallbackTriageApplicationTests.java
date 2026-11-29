package io.github.victoriaCat.callback_triage;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
class CallbackTriageApplicationTests extends TestDatabase {

	@Autowired
	JdbcClient jdbc;

	@Autowired
	MerchantProperties merchants;

	@Autowired
	Environment environment;

	@Test
	void contextLoads() {
	}

	@Test
	void testsDoNotWriteTheLogFile() {
		// application-test.yaml clears the log file that /diagnose reads.
		assertThat(environment.getProperty("logging.file.name")).isEmpty();
	}

	@Test
	void schemaCreatesBothTables() {
		var tables = jdbc.sql("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name")
			.query(String.class).list();
		assertThat(tables).contains("callback_events", "payments");
	}

	@Test
	void testMerchantsComeFromConfig() {
		assertThat(merchants.merchants()).containsExactly("m-alpha", "m-beta");
		assertThat(merchants.isKnown("m-alpha")).isTrue();
		assertThat(merchants.isKnown("m-beta")).isTrue();
		assertThat(merchants.isKnown("m-gamma")).isFalse();
	}

	@Test
	void datetimeNormalisesIsoTimestamps() {
		// Callback times arrive as ISO-8601 with T and Z; stored values use datetime() so they compare with datetime('now').
		String stored = jdbc.sql("SELECT datetime(:t)").param("t", "2026-11-29T09:10:49Z").query(String.class).single();
		assertThat(stored).isEqualTo("2026-11-29 09:10:49");
	}
}
