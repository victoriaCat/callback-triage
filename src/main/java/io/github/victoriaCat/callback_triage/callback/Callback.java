package io.github.victoriaCat.callback_triage.callback;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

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

	/** In a refund callback only {@code id} and {@code remaining_amount} are present. */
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

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record CardAccount(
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
