package io.github.victoriaCat.callback_triage.status;

import java.util.Locale;

/**
 * What the receiver did with a callback; stored in {@code callback_events.outcome}.
 * <p>
 * Only APPLIED, STALE and UNEXPECTED come from {@link StatusRules}, which compares two statuses. LOGGED and
 * INVALID are about the callback itself (unreadable, a refund, or missing fields), so {@code CallbackController}
 * and {@code CallbackService} decide them before any status is compared.
 */
public enum Outcome {
    /**
     * The status moved forward (or stayed the same) and was written to {@code payments}.
     */
    APPLIED,
    /**
     * An older status arrived late; the stored one is kept.
     */
    STALE,
    /**
     * The move breaks the life cycle, or the status is unknown; the stored one is kept.
     */
    UNEXPECTED,
    /**
     * Stored as an event only: refund and other callbacks, or a payment callback missing required fields.
     */
    LOGGED,
    /**
     * The body wasn't valid callback JSON.
     */
    INVALID;

    public String dbValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
