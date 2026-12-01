package io.github.victoriaCat.callback_triage.callback;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import io.github.victoriaCat.callback_triage.status.Outcome;
import io.github.victoriaCat.callback_triage.status.PaymentStatus;
import io.github.victoriaCat.callback_triage.status.StatusRules;

/**
 * Classifies and stores callbacks. Writes one log line per callback:
 * {@code callback type=<type> merchant=<id> payment=<id> refund=<id> status=<status> outcome=<outcome>}
 * then {@code code=<decline code>} when a payment callback has one, and an optional {@code note=...} or
 * {@code body="..."} at the end.
 */
@Service
public class CallbackService {

    private static final Logger log = LoggerFactory.getLogger("callbacks");
    private static final int LOGGED_BODY_BYTES = 200;

    private final CallbackStore store;

    CallbackService(CallbackStore store) {
        this.store = store;
    }

    /**
     * Reads the stored status, classifies the callback, upserts the payment and records the event, all in one transaction.
     */
    @Transactional
    public Outcome process(String merchantId, Callback callback) {
        if (callback.refundData() != null) {
            Callback.RefundData r = callback.refundData();
            return record(
                    new CallbackEvent(CallbackType.REFUND, merchantId, callback.paymentId(), r.id(),
                            callback.merchantOrderId(), r.status(), callback.callbackTime(), Outcome.LOGGED
                    ), null, null
            );
        }
        if (callback.paymentData() == null) {
            return record(
                    new CallbackEvent(CallbackType.OTHER, merchantId, null, null, callback.merchantOrderId(),
                            null, callback.callbackTime(), Outcome.LOGGED
                    ), null, "no_payment_data"
            );
        }

        Callback.PaymentData p = callback.paymentData();
        PaymentStatus incoming = PaymentStatus.from(p.status());
        if (isBlank(p.id()) || incoming == null) {
            return paymentEvent(merchantId, callback, Outcome.LOGGED,
                    isBlank(p.id()) ? "missing_payment_id" : "missing_status");
        }

        var storedPayment = store.storedPayment(p.id());
        if (storedPayment.isPresent() && !storedPayment.get().merchantId().equals(merchantId)) {
            // The payment ID belongs to another merchant: never let one merchant's callback change it.
            return paymentEvent(merchantId, callback, Outcome.UNEXPECTED, "other_merchant");
        }
        PaymentStatus stored = storedPayment.map(sp -> PaymentStatus.from(sp.status())).orElse(null);
        Outcome outcome = StatusRules.classify(stored, incoming);
        if (outcome != Outcome.APPLIED) {
            return paymentEvent(merchantId, callback, outcome, incoming == PaymentStatus.UNKNOWN ? "unknown_status" : null);
        }

        boolean hasTime = store.normaliseTime(callback.callbackTime()).isPresent();
        if (stored == null) {
            boolean complete = hasTime && p.amount() != null && !isBlank(p.currency())
                    && store.normaliseTime(p.created()).isPresent();
            if (!complete) {
                return paymentEvent(merchantId, callback, Outcome.LOGGED, "missing_required_fields");
            }
            if (!PaymentChecks.validAmount(p.amount())) {
                return paymentEvent(merchantId, callback, Outcome.LOGGED, "invalid_amount");
            }
            if (!PaymentChecks.validCurrency(p.currency())) {
                return paymentEvent(merchantId, callback, Outcome.LOGGED, "invalid_currency");
            }
            store.insertPayment(merchantId, callback, incoming);
        } else {
            if (!hasTime) {
                return paymentEvent(merchantId, callback, Outcome.LOGGED, "missing_callback_time");
            }
            store.updatePayment(merchantId, callback, incoming);
        }
        return paymentEvent(merchantId, callback, Outcome.APPLIED, null);
    }

    /**
     * Records a body that isn't valid callback JSON and logs its first bytes.
     */
    @Transactional
    public void recordInvalid(String merchantId, byte[] body) {
        store.insertEvent(new CallbackEvent(CallbackType.OTHER, merchantId, null, null, null, null, null,
                Outcome.INVALID));
        log.warn("callback type=other merchant={} payment=- refund=- status=- outcome=invalid body=\"{}\"",
                clean(merchantId), bodyPreview(body));
    }

    private Outcome paymentEvent(String merchantId, Callback callback, Outcome outcome, String note) {
        Callback.PaymentData p = callback.paymentData();
        return record(new CallbackEvent(CallbackType.PAYMENT, merchantId, p.id(), null, callback.merchantOrderId(),
                p.status() == null ? null : p.status().strip(), callback.callbackTime(), outcome), p.declineCode(), note);
    }

    private Outcome record(CallbackEvent e, String declineCode, String note) {
        store.insertEvent(e);
        boolean hasCode = !isBlank(declineCode);
        String line = "callback type={} merchant={} payment={} refund={} status={} outcome={}"
                + (hasCode ? " code={}" : "") + (note == null ? "" : " note=" + note);
        List<Object> values = new ArrayList<>(List.of(e.type().dbValue(), clean(e.merchantId()),
                clean(e.paymentId()), clean(e.refundId()), clean(e.status()), e.outcome().dbValue()));
        if (hasCode) {
            values.add(clean(declineCode));
        }
        Object[] args = values.toArray();
        if (e.outcome() == Outcome.UNEXPECTED || (note != null && e.outcome() == Outcome.LOGGED
                && e.type() == CallbackType.PAYMENT)) {
            log.warn(line, args);
        } else {
            log.info(line, args);
        }
        return e.outcome();
    }

    /**
     * Keeps a value on one log line: missing becomes "-", whitespace and control characters become "_".
     */
    static String clean(String value) {
        if (value == null || value.isBlank()) {
            return "-";
        }
        return value.strip().replaceAll("[\\s\\p{Cntrl}]", "_");
    }

    static String bodyPreview(byte[] body) {
        if (body == null || body.length == 0) {
            return "";
        }
        byte[] head = Arrays.copyOf(body, Math.min(body.length, LOGGED_BODY_BYTES));
        return new String(head, StandardCharsets.UTF_8)
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replaceAll("\\p{Cntrl}", "?");
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
