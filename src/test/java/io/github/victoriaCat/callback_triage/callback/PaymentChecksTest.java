package io.github.victoriaCat.callback_triage.callback;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentChecksTest {

    @ParameterizedTest
    @ValueSource(strings = {"10.50", "0.01", "0.001", "25.000000", "1", "999999999999999.99"})
    void acceptsSensibleAmounts(String amount) {
        assertThat(PaymentChecks.validAmount(new BigDecimal(amount))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0",                      // nothing to pay
            "0.00",
            "-5.00",                  // negative
            "0.0001",                 // more than 3 decimals
            "1e5000",                 // would be stored as a 5,001-digit number
            "1000000000000000",       // 16 digits before the point
    })
    void rejectsOddAmounts(String amount) {
        assertThat(PaymentChecks.validAmount(new BigDecimal(amount))).isFalse();
    }

    @Test
    void rejectsAMissingAmount() {
        assertThat(PaymentChecks.validAmount(null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"EUR", "RSD", "USD", "JPY"})
    void acceptsThreeLetterCurrencyCodes(String currency) {
        assertThat(PaymentChecks.validCurrency(currency)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"eur", "EURO", "EU", "E1R", "euro!!", "", " EUR"})
    void rejectsAnythingElseAsCurrency(String currency) {
        assertThat(PaymentChecks.validCurrency(currency)).isFalse();
    }

    @Test
    void rejectsAMissingCurrency() {
        assertThat(PaymentChecks.validCurrency(null)).isFalse();
    }
}
