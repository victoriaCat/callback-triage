package io.github.victoriaCat.callback_triage.status;

import java.util.Locale;

/**
 * Payment statuses from the provider's transaction life cycle, plus UNKNOWN for anything else.
 */
public enum PaymentStatus {
    NEW,
    IN_PROGRESS,
    AUTHORIZED,
    COMPLETED,
    DECLINED,
    VOIDED,
    PARTIALLY_REFUNDED,
    REFUNDED,
    CHARGED_BACK,
    CHARGEBACK_RESOLVED,
    CANCELLED,
    TERMINATED,
    /**
     * A status this receiver doesn't know. Never stored in {@code payments}.
     */
    UNKNOWN;

    /**
     * Maps callback status text to a status; null for missing or blank text, UNKNOWN for anything unrecognised.
     */
    public static PaymentStatus from(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String name = text.strip().toUpperCase(Locale.ROOT);
        if (name.equals(UNKNOWN.name())) {
            return UNKNOWN;
        }
        try {
            return valueOf(name);
        } catch (IllegalArgumentException e) {
            return UNKNOWN;
        }
    }
}
