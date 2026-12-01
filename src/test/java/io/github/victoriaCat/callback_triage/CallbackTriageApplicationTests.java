package io.github.victoriaCat.callback_triage;

import io.github.victoriaCat.callback_triage.properties.MerchantProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;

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
    void testsUseTheirOwnDatabaseFile() {
        String url = environment.getProperty("spring.datasource.url");
        assertThat(url).contains("test-databases").doesNotContain("callbacks.db");
    }

    @Test
    void testsDoNotWriteTheLogFile() {
        // application-test.yaml clears the log file.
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

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "2026-11-29T09:10:49Z,       2026-11-29 09:10:49",
            "2026-11-29T09:10:49.123Z,   2026-11-29 09:10:49",   // fractional seconds are dropped
            "2026-11-29T10:10:49+01:00,  2026-11-29 09:10:49",   // an offset is converted to UTC
            "2026-11-29T09:10:49,        2026-11-29 09:10:49",   // no zone: read as UTC
            "2026-11-29 09:10:49,        2026-11-29 09:10:49",   // already in datetime() format
    })
    void datetimeNormalisesTimestampShapes(String input, String expected) {
        String stored = jdbc.sql("SELECT datetime(:t)").param("t", input).query(String.class).single();
        assertThat(stored).isEqualTo(expected);
    }

    @Test
    void datetimeReturnsNullForTextItCannotRead() {
        // CallbackStore.normaliseTime relies on this: text SQLite can't read comes back empty, not as an error.
        assertThat(jdbc.sql("SELECT datetime(:t)").param("t", "29.11.2026").query(String.class).optional())
                .isEmpty();
    }

    @Test
    void plainTextComparisonGetsTheOrderWrongButDatetimeGetsItRight() {
        // 09:10 this morning is earlier than 18:00 the same day. As plain text, 'T' sorts after ' ', so the raw
        // callback time looks later; that's why times are stored with datetime() and compared as datetime(col).
        String morning = "2026-11-29T09:10:49Z";
        String evening = "2026-11-29 18:00:00"; // the shape datetime('now') returns
        Boolean asText = jdbc.sql("SELECT :morning < :evening").param("morning", morning).param("evening", evening)
                .query(Boolean.class).single();
        Boolean asDatetime = jdbc.sql("SELECT datetime(:morning) < datetime(:evening)").param("morning", morning)
                .param("evening", evening).query(Boolean.class).single();
        assertThat(asText).isFalse();
        assertThat(asDatetime).isTrue();
    }

    @Test
    void anHourAgoComparesAsEarlierThanNowWithDatetime() {
        Boolean earlier = jdbc.sql("""
                SELECT datetime(strftime('%Y-%m-%dT%H:%M:%SZ', 'now', '-1 hour')) < datetime('now', '-59 minutes')
                """).query(Boolean.class).single();
        assertThat(earlier).isTrue();
    }
}
