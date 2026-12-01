package io.github.victoriaCat.callback_triage.callback;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * Sanity checks on the amount and currency of a new payment, so odd values are logged instead of stored.
 * These are this project's own rules, not the provider's.
 */
final class PaymentChecks {

    /**
     * At most 3 decimals (enough for currencies like KWD) and 15 digits before the decimal point.
     */
    private static final int MAX_DECIMALS = 3;
    private static final int MAX_WHOLE_DIGITS = 15;
    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");

    private PaymentChecks() {
    }

    /**
     * True for a positive amount with at most 3 decimals and 15 whole digits; trailing zeros don't count.
     */
    static boolean validAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            return false;
        }
        BigDecimal plain = amount.stripTrailingZeros();
        int decimals = Math.max(plain.scale(), 0);
        int wholeDigits = plain.precision() - plain.scale();
        return decimals <= MAX_DECIMALS && wholeDigits <= MAX_WHOLE_DIGITS;
    }

    /**
     * True for a three-letter upper-case code such as EUR (the ISO 4217 shape).
     */
    static boolean validCurrency(String currency) {
        return currency != null && CURRENCY.matcher(currency).matches();
    }
}
