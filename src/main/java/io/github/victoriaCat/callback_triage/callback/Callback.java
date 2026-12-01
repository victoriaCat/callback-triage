package io.github.victoriaCat.callback_triage.callback;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * The parts of a payment or refund callback that the receiver stores. Everything else, including the
 * customer block and the cardholder name, is ignored and never read.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Callback(
        @JsonProperty("callback_time") String callbackTime,
        @JsonProperty("payment_method") String paymentMethod,
        @JsonProperty("merchant_order") MerchantOrder merchantOrder,
        @JsonProperty("payment_data") PaymentData paymentData,
        @JsonProperty("refund_data") RefundData refundData,
        @JsonProperty("card_account") CardAccount cardAccount) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MerchantOrder(@JsonProperty("id") String id) {
    }

    /**
     * In a refund callback only {@code id} and {@code remaining_amount} are present.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaymentData(
            @JsonProperty("id") String id,
            @JsonProperty("status") String status,
            @JsonProperty("amount") BigDecimal amount,
            @JsonProperty("currency") String currency,
            @JsonProperty("created") String created,
            @JsonProperty("decline_code") String declineCode,
            @JsonProperty("decline_reason") String declineReason,
            @JsonProperty("rrn") String rrn,
            @JsonProperty("arn") String arn,
            @JsonProperty("remaining_amount") BigDecimal remainingAmount) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RefundData(
            @JsonProperty("id") String id,
            @JsonProperty("status") String status,
            @JsonProperty("amount") BigDecimal amount,
            @JsonProperty("currency") String currency,
            @JsonProperty("created") String created) {
    }

    /**
     * Payment callbacks put the card fields on {@code card_account} itself; refund callbacks nest them under
     * {@code card_account.card}. {@link #brand()} and {@link #countryCode()} read either shape.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CardAccount(
            @JsonProperty("card_brand") String cardBrand,
            @JsonProperty("issuing_country_code") String issuingCountryCode,
            @JsonProperty("card") Card card) {

        /**
         * The card brand from the flat shape, or else from the nested one.
         */
        public String brand() {
            return cardBrand != null ? cardBrand : card == null ? null : card.cardBrand();
        }

        /**
         * The issuing country from the flat shape, or else from the nested one.
         */
        public String countryCode() {
            return issuingCountryCode != null ? issuingCountryCode : card == null ? null : card.issuingCountryCode();
        }
    }

    /**
     * {@code card_account.card} in refund callbacks.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Card(
            @JsonProperty("card_brand") String cardBrand,
            @JsonProperty("issuing_country_code") String issuingCountryCode) {
    }

    public String merchantOrderId() {
        return merchantOrder == null ? null : merchantOrder.id();
    }

    public String paymentId() {
        return paymentData == null ? null : paymentData.id();
    }
}
