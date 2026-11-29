package io.github.victoriaCat.callback_triage.status;

import static io.github.victoriaCat.callback_triage.status.Outcome.APPLIED;
import static io.github.victoriaCat.callback_triage.status.Outcome.STALE;
import static io.github.victoriaCat.callback_triage.status.Outcome.UNEXPECTED;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class StatusRulesTest {

	@ParameterizedTest(name = "{0} -> {1} is {2}")
	@CsvSource({
		// direct moves from the life cycle table
		"NEW, IN_PROGRESS, APPLIED",
		"NEW, DECLINED, APPLIED",
		"IN_PROGRESS, AUTHORIZED, APPLIED",
		"IN_PROGRESS, DECLINED, APPLIED",
		"AUTHORIZED, COMPLETED, APPLIED",
		"AUTHORIZED, VOIDED, APPLIED",
		"COMPLETED, PARTIALLY_REFUNDED, APPLIED",
		"COMPLETED, REFUNDED, APPLIED",
		"COMPLETED, CHARGED_BACK, APPLIED",
		"PARTIALLY_REFUNDED, REFUNDED, APPLIED",
		"PARTIALLY_REFUNDED, PARTIALLY_REFUNDED, APPLIED",
		"CHARGED_BACK, CHARGEBACK_RESOLVED, APPLIED",
		// forward with skipped steps
		"IN_PROGRESS, COMPLETED, APPLIED",
		"NEW, COMPLETED, APPLIED",
		"NEW, CHARGEBACK_RESOLVED, APPLIED",
		"AUTHORIZED, REFUNDED, APPLIED",
		// same status again
		"COMPLETED, COMPLETED, APPLIED",
		"DECLINED, DECLINED, APPLIED",
		// backward: the stored status could have come from the incoming one
		"COMPLETED, AUTHORIZED, STALE",
		"COMPLETED, NEW, STALE",
		"AUTHORIZED, IN_PROGRESS, STALE",
		"DECLINED, IN_PROGRESS, STALE",
		"REFUNDED, PARTIALLY_REFUNDED, STALE",
		"CHARGEBACK_RESOLVED, COMPLETED, STALE",
		"CANCELLED, AUTHORIZED, STALE",
		// breaks the life cycle
		"DECLINED, COMPLETED, UNEXPECTED",
		"VOIDED, COMPLETED, UNEXPECTED",
		"REFUNDED, CHARGED_BACK, UNEXPECTED",
		"DECLINED, AUTHORIZED, UNEXPECTED",
		"VOIDED, REFUNDED, UNEXPECTED",
		// CANCELLED and TERMINATED: final, reachable from NEW, IN_PROGRESS or AUTHORIZED
		"NEW, CANCELLED, APPLIED",
		"IN_PROGRESS, TERMINATED, APPLIED",
		"AUTHORIZED, CANCELLED, APPLIED",
		"COMPLETED, CANCELLED, UNEXPECTED",
		"CANCELLED, COMPLETED, UNEXPECTED",
		"TERMINATED, CANCELLED, UNEXPECTED",
	})
	void classifiesMoves(PaymentStatus stored, PaymentStatus incoming, Outcome expected) {
		assertThat(StatusRules.classify(stored, incoming)).isEqualTo(expected);
	}

	@ParameterizedTest
	@EnumSource(value = PaymentStatus.class, names = "UNKNOWN", mode = EnumSource.Mode.EXCLUDE)
	void firstCallbackWithNothingStoredIsApplied(PaymentStatus incoming) {
		assertThat(StatusRules.classify(null, incoming)).isEqualTo(APPLIED);
	}

	@Test
	void unknownIncomingStatusIsUnexpected() {
		assertThat(StatusRules.classify(null, PaymentStatus.UNKNOWN)).isEqualTo(UNEXPECTED);
		assertThat(StatusRules.classify(PaymentStatus.NEW, PaymentStatus.UNKNOWN)).isEqualTo(UNEXPECTED);
	}

	@Test
	void unknownStoredStatusIsUnexpected() {
		assertThat(StatusRules.classify(PaymentStatus.UNKNOWN, PaymentStatus.COMPLETED)).isEqualTo(UNEXPECTED);
	}

	@ParameterizedTest(name = "\"{0}\" -> {1}")
	@CsvSource({
		"COMPLETED, COMPLETED",
		"completed, COMPLETED",
		"' IN_PROGRESS ', IN_PROGRESS",
		"CONFIRMED, UNKNOWN",
		"SOMETHING_NEW, UNKNOWN",
	})
	void mapsStatusText(String text, PaymentStatus expected) {
		assertThat(PaymentStatus.from(text)).isEqualTo(expected);
	}

	@Test
	void missingStatusTextMapsToNull() {
		assertThat(PaymentStatus.from(null)).isNull();
		assertThat(PaymentStatus.from("  ")).isNull();
	}

	@Test
	void staleAndUnexpectedOutcomesAreNamedForTheDatabase() {
		assertThat(STALE.dbValue()).isEqualTo("stale");
		assertThat(Outcome.INVALID.dbValue()).isEqualTo("invalid");
	}

	@Test
	void classifyOnlyEverReturnsStatusOrderOutcomes() {
		List<PaymentStatus> stored = new ArrayList<>(Arrays.asList(PaymentStatus.values()));
		stored.add(null);
		var seen = EnumSet.noneOf(Outcome.class);
		for (PaymentStatus s : stored) {
			for (PaymentStatus incoming : PaymentStatus.values()) {
				seen.add(StatusRules.classify(s, incoming));
			}
		}
		assertThat(seen).containsExactlyInAnyOrder(APPLIED, STALE, UNEXPECTED);
	}
}
