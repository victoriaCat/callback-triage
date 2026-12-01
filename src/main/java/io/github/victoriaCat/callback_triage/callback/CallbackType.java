package io.github.victoriaCat.callback_triage.callback;

import java.util.Locale;

/**
 * Stored in {@code callback_events.callback_type}.
 */
public enum CallbackType {
    PAYMENT,
    REFUND,
    OTHER;

    public String dbValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
