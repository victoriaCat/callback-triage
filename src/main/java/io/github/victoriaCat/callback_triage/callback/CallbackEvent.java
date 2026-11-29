package io.github.victoriaCat.callback_triage.callback;

import io.github.victoriaCat.callback_triage.status.Outcome;

/** One row of {@code callback_events}. Times are raw callback text; the store normalises them. */
record CallbackEvent(CallbackType type, String merchantId, String paymentId, String refundId,
		String merchantOrderId, String status, String callbackTime, Outcome outcome) {
}
