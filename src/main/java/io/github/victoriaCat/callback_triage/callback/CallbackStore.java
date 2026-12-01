package io.github.victoriaCat.callback_triage.callback;

import io.github.victoriaCat.callback_triage.status.PaymentStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * SQLite access for callbacks. Every time is stored as {@code datetime(:value)}, so the ISO-8601 text from
 * callbacks ("2026-11-29T09:10:49Z") becomes "2026-11-29 09:10:49" and compares correctly with
 * {@code datetime('now')}.
 */
@Repository
public class CallbackStore {

    private final JdbcClient jdbc;

    CallbackStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The time in SQLite's datetime() format, or empty when SQLite can't read it.
     */
    public Optional<String> normaliseTime(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return jdbc.sql("SELECT datetime(:value)").param("value", value).query(String.class).optional();
    }

    /**
     * The merchant and status stored for a payment ID, if any.
     */
    public Optional<StoredPayment> storedPayment(String paymentId) {
        return jdbc.sql("SELECT merchant_id, status FROM payments WHERE id = :id")
                .param("id", paymentId)
                .query((rs, row) -> new StoredPayment(rs.getString("merchant_id"), rs.getString("status")))
                .optional();
    }

    public record StoredPayment(String merchantId, String status) {
    }

    /**
     * Stores a new payment; {@code status} is saved under its standard name, whatever the callback's spelling.
     */
    public void insertPayment(String merchantId, Callback callback, PaymentStatus status) {
        Callback.PaymentData p = callback.paymentData();
        jdbc.sql("""
                        INSERT INTO payments (id, merchant_id, merchant_order_id, payment_method, status, decline_code,
                                              decline_reason, amount, currency, card_brand, issuing_country_code, rrn, arn,
                                              created_at, callback_time)
                        VALUES (:id, :merchantId, :merchantOrderId, :paymentMethod, :status, :declineCode,
                                :declineReason, :amount, :currency, :cardBrand, :issuingCountryCode, :rrn, :arn,
                                datetime(:created), datetime(:callbackTime))
                        """)
                .param("id", p.id())
                .param("merchantId", merchantId)
                .param("merchantOrderId", callback.merchantOrderId())
                .param("paymentMethod", callback.paymentMethod())
                .param("status", status.name())
                .param("declineCode", p.declineCode())
                .param("declineReason", p.declineReason())
                .param("amount", decimalText(p.amount()))
                .param("currency", p.currency())
                .param("cardBrand", callback.cardAccount() == null ? null : callback.cardAccount().brand())
                .param("issuingCountryCode", callback.cardAccount() == null ? null : callback.cardAccount().countryCode())
                .param("rrn", p.rrn())
                .param("arn", p.arn())
                .param("created", p.created())
                .param("callbackTime", callback.callbackTime())
                .update();
    }

    /**
     * Applies a newer status. Optional fields keep their stored value when the callback leaves them out.
     */
    public void updatePayment(String merchantId, Callback callback, PaymentStatus status) {
        Callback.PaymentData p = callback.paymentData();
        jdbc.sql("""
                        UPDATE payments
                        SET status               = :status,
                            decline_code         = COALESCE(:declineCode, decline_code),
                            decline_reason       = COALESCE(:declineReason, decline_reason),
                            merchant_order_id    = COALESCE(:merchantOrderId, merchant_order_id),
                            payment_method       = COALESCE(:paymentMethod, payment_method),
                            card_brand           = COALESCE(:cardBrand, card_brand),
                            issuing_country_code = COALESCE(:issuingCountryCode, issuing_country_code),
                            rrn                  = COALESCE(:rrn, rrn),
                            arn                  = COALESCE(:arn, arn),
                            callback_time        = datetime(:callbackTime)
                        WHERE id = :id AND merchant_id = :merchantId
                        """)
                .param("id", p.id())
                .param("merchantId", merchantId)
                .param("status", status.name())
                .param("declineCode", p.declineCode())
                .param("declineReason", p.declineReason())
                .param("merchantOrderId", callback.merchantOrderId())
                .param("paymentMethod", callback.paymentMethod())
                .param("cardBrand", callback.cardAccount() == null ? null : callback.cardAccount().brand())
                .param("issuingCountryCode", callback.cardAccount() == null ? null : callback.cardAccount().countryCode())
                .param("rrn", p.rrn())
                .param("arn", p.arn())
                .param("callbackTime", callback.callbackTime())
                .update();
    }

    public void insertEvent(CallbackEvent event) {
        jdbc.sql("""
                        INSERT INTO callback_events (callback_type, merchant_id, payment_id, refund_id, merchant_order_id,
                                                     status, callback_time, received_at, outcome)
                        VALUES (:type, :merchantId, :paymentId, :refundId, :merchantOrderId,
                                :status, datetime(:callbackTime), datetime('now'), :outcome)
                        """)
                .param("type", event.type().dbValue())
                .param("merchantId", event.merchantId())
                .param("paymentId", event.paymentId())
                .param("refundId", event.refundId())
                .param("merchantOrderId", event.merchantOrderId())
                .param("status", event.status())
                .param("callbackTime", event.callbackTime())
                .param("outcome", event.outcome().dbValue())
                .update();
    }

    private static String decimalText(BigDecimal amount) {
        return amount == null ? null : amount.toPlainString();
    }
}
