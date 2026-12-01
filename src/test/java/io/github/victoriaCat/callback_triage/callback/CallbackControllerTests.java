package io.github.victoriaCat.callback_triage.callback;

import io.github.victoriaCat.callback_triage.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CallbackControllerTests extends TestDatabase {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    CallbackService service;

    @Autowired
    ObjectMapper mapper;

    @MockitoSpyBean
    CallbackStore store;

    @SuppressWarnings("SqlWithoutWhere")
    @BeforeEach
    void emptyTables() {
        jdbc.sql("DELETE FROM payments").update();
        jdbc.sql("DELETE FROM callback_events").update();
    }

    // --- payment callbacks ---

    @Test
    void firstCallbackWithNothingStoredIsAppliedAndStored() throws Exception {
        send("m-alpha", payment("pay-1", "NEW", "10:00:00"));

        Map<String, Object> row = payment("pay-1");
        assertThat(row).containsEntry("merchant_id", "m-alpha")
                .containsEntry("merchant_order_id", "order-pay-1")
                .containsEntry("payment_method", "BANKCARD")
                .containsEntry("status", "NEW")
                .containsEntry("amount", "10.50")
                .containsEntry("currency", "EUR")
                .containsEntry("card_brand", "VISA")
                .containsEntry("issuing_country_code", "DE")
                .containsEntry("rrn", "rrn-1")
                .containsEntry("created_at", "2026-11-29 09:59:00")
                .containsEntry("callback_time", "2026-11-29 10:00:00");
        assertThat(outcomes()).containsExactly("applied");
    }

    @Test
    void forwardMovesAreAppliedEvenWithSkippedSteps() throws Exception {
        send("m-alpha", payment("pay-1", "IN_PROGRESS", "10:00:00"));
        send("m-alpha", payment("pay-1", "COMPLETED", "10:01:00"));

        assertThat(payment("pay-1")).containsEntry("status", "COMPLETED")
                .containsEntry("callback_time", "2026-11-29 10:01:00");
        assertThat(outcomes()).containsExactly("applied", "applied");
    }

    @Test
    void sameStatusAgainIsApplied() throws Exception {
        send("m-alpha", payment("pay-1", "COMPLETED", "10:00:00"));
        send("m-alpha", payment("pay-1", "COMPLETED", "10:00:00"));

        assertThat(outcomes()).containsExactly("applied", "applied");
    }

    @Test
    void staleCallbackLeavesPaymentUnchanged() throws Exception {
        send("m-alpha", payment("pay-1", "COMPLETED", "10:01:00"));
        Map<String, Object> before = payment("pay-1");

        send("m-alpha", payment("pay-1", "AUTHORIZED", "10:00:00"));

        assertThat(payment("pay-1")).isEqualTo(before);
        assertThat(outcomes()).containsExactly("applied", "stale");
    }

    @Test
    void unexpectedCallbackLeavesPaymentUnchanged() throws Exception {
        send("m-alpha", declined("pay-1", "13", "10:00:00"));
        Map<String, Object> before = payment("pay-1");

        send("m-alpha", payment("pay-1", "COMPLETED", "10:01:00"));

        assertThat(payment("pay-1")).isEqualTo(before).containsEntry("status", "DECLINED")
                .containsEntry("decline_code", "13");
        assertThat(outcomes()).containsExactly("applied", "unexpected");
    }

    @Test
    void callbackOnAnotherMerchantsPathLeavesThePaymentUnchanged() throws Exception {
        send("m-alpha", payment("pay-1", "NEW", "10:00:00"));
        Map<String, Object> before = payment("pay-1");

        send("m-beta", payment("pay-1", "COMPLETED", "10:01:00"));

        assertThat(payment("pay-1")).isEqualTo(before).containsEntry("merchant_id", "m-alpha")
                .containsEntry("status", "NEW");
        assertThat(events()).last().satisfies(e -> assertThat(e).containsEntry("merchant_id", "m-beta")
                .containsEntry("payment_id", "pay-1").containsEntry("status", "COMPLETED")
                .containsEntry("outcome", "unexpected"));
    }

    @Test
    void paymentStatusIsStoredUnderItsStandardName() throws Exception {
        send("m-alpha", payment("pay-1", " in_progress ", "10:00:00"));
        assertThat(payment("pay-1")).containsEntry("status", "IN_PROGRESS");

        send("m-alpha", payment("pay-1", "completed", "10:01:00"));

        assertThat(payment("pay-1")).containsEntry("status", "COMPLETED");
        // The event keeps the callback's own spelling (trimmed), as evidence.
        assertThat(events()).extracting(e -> e.get("status")).containsExactly("in_progress", "completed");
        assertThat(outcomes()).containsExactly("applied", "applied");
    }

    @Test
    void unknownStatusIsUnexpectedAndKeepsStoredStatus() throws Exception {
        send("m-alpha", payment("pay-1", "AUTHORIZED", "10:00:00"));
        Map<String, Object> before = payment("pay-1");

        send("m-alpha", payment("pay-1", "SOMETHING_NEW", "10:01:00"));

        assertThat(payment("pay-1")).isEqualTo(before);
        assertThat(outcomes()).containsExactly("applied", "unexpected");
    }

    @Test
    void unknownStatusWithNothingStoredCreatesNoPayment() throws Exception {
        send("m-alpha", payment("pay-1", "SOMETHING_NEW", "10:00:00"));

        assertThat(paymentCount()).isZero();
        assertThat(outcomes()).containsExactly("unexpected");
    }

    @Test
    void callbackWithoutStatusIsLogged() throws Exception {
        send("m-alpha", """
                {"callback_time":"2026-11-29T10:00:00Z","merchant_order":{"id":"order-1"},
                 "payment_data":{"id":"pay-1","amount":10.50,"currency":"EUR","created":"2026-11-29T09:59:00Z"}}
                """);

        assertThat(paymentCount()).isZero();
        assertThat(events()).singleElement().satisfies(e -> {
            assertThat(e).containsEntry("callback_type", "payment").containsEntry("payment_id", "pay-1")
                    .containsEntry("outcome", "logged");
            assertThat(e.get("status")).isNull();
        });
    }

    @Test
    void callbackWithoutPaymentIdIsLogged() throws Exception {
        // A cancel callback leaves out the transaction ID.
        send("m-alpha", """
                {"callback_time":"2026-11-29T10:00:00Z","merchant_order":{"id":"order-1"},
                 "payment_data":{"status":"CANCELLED","amount":10.50,"currency":"EUR"}}
                """);

        assertThat(paymentCount()).isZero();
        assertThat(events()).singleElement().satisfies(e -> assertThat(e)
                .containsEntry("merchant_order_id", "order-1").containsEntry("status", "CANCELLED")
                .containsEntry("outcome", "logged"));
    }

    @Test
    void firstCallbackMissingAmountIsLoggedNotStored() throws Exception {
        send("m-alpha", """
                {"callback_time":"2026-11-29T10:00:00Z",
                 "payment_data":{"id":"pay-1","status":"NEW","currency":"EUR","created":"2026-11-29T09:59:00Z"}}
                """);

        assertThat(paymentCount()).isZero();
        assertThat(outcomes()).containsExactly("logged");
    }

    @Test
    void firstCallbackWithAnOddAmountIsLoggedNotStored() throws Exception {
        for (String amount : List.of("-5.00", "0", "1e5000", "0.0001")) {
            send("m-alpha", """
                    {"callback_time":"2026-11-29T10:00:00Z",
                     "payment_data":{"id":"pay-%s","status":"NEW","amount":%s,"currency":"EUR",
                                     "created":"2026-11-29T09:59:00Z"}}
                    """.formatted(amount, amount));
        }

        assertThat(paymentCount()).isZero();
        assertThat(outcomes()).containsExactly("logged", "logged", "logged", "logged");
    }

    @Test
    void firstCallbackWithABadCurrencyIsLoggedNotStored() throws Exception {
        send("m-alpha", """
                {"callback_time":"2026-11-29T10:00:00Z",
                 "payment_data":{"id":"pay-1","status":"NEW","amount":10.50,"currency":"euro!!",
                                 "created":"2026-11-29T09:59:00Z"}}
                """);

        assertThat(paymentCount()).isZero();
        assertThat(outcomes()).containsExactly("logged");
    }

    @Test
    void rrnAndArnKeepStoredValuesWhenLeftOut() throws Exception {
        send("m-alpha", payment("pay-1", "AUTHORIZED", "10:00:00"));
        send("m-alpha", """
                {"callback_time":"2026-11-29T10:05:00Z",
                 "payment_data":{"id":"pay-1","status":"COMPLETED","amount":10.50,"currency":"EUR",
                                 "created":"2026-11-29T09:59:00Z","arn":"arn-1"}}
                """);

        assertThat(payment("pay-1")).containsEntry("status", "COMPLETED").containsEntry("rrn", "rrn-1")
                .containsEntry("arn", "arn-1").containsEntry("card_brand", "VISA");
    }

    @Test
    void customerBlockAndHolderAreNotStored() throws Exception {
        send("m-alpha", """
                {"callback_time":"2026-11-29T10:00:00Z",
                 "customer":{"email":"someone@example.com","phone":"+100000000","ip":"192.0.2.1"},
                 "card_account":{"holder":"Đorđe Petrović","masked_pan":"411111...1111","card_brand":"VISA"},
                 "payment_data":{"id":"pay-1","status":"NEW","amount":10.50,"currency":"EUR",
                                 "created":"2026-11-29T09:59:00Z","some_new_field":true}}
                """);

        String everything = payment("pay-1").toString() + events();
        assertThat(everything).doesNotContain("example.com", "Petrovi", "192.0.2.1", "411111");
    }

    // --- refund, other and invalid callbacks ---

    @Test
    void refundCallbackIsLoggedWithoutTouchingPayments() throws Exception {
        send("m-alpha", payment("pay-1", "COMPLETED", "10:00:00"));
        Map<String, Object> before = payment("pay-1");

        send("m-alpha", """
                {"callback_time":"2026-11-29T11:00:00Z","merchant_order":{"id":"order-pay-1"},
                 "payment_data":{"id":"pay-1","remaining_amount":5.50},
                 "refund_data":{"id":"ref-1","status":"COMPLETED","amount":5.00,"currency":"EUR",
                                "created":"2026-11-29T10:59:00Z"}}
                """);

        assertThat(payment("pay-1")).isEqualTo(before);
        assertThat(events()).last().satisfies(e -> assertThat(e).containsEntry("callback_type", "refund")
                .containsEntry("payment_id", "pay-1").containsEntry("refund_id", "ref-1")
                .containsEntry("status", "COMPLETED").containsEntry("callback_time", "2026-11-29 11:00:00")
                .containsEntry("outcome", "logged"));
    }

    @Test
    void refundCallbackWithNestedCardIsLoggedWithoutTouchingPayments() throws Exception {
        send("m-alpha", payment("pay-1", "COMPLETED", "10:00:00"));
        Map<String, Object> before = payment("pay-1");

        send("m-alpha", """
                {"callback_time":"2026-11-29T11:00:00Z",
                 "card_account":{"card":{"card_brand":"MASTERCARD","issuing_country_code":"RS","masked_pan":"5555...4444"}},
                 "payment_data":{"id":"pay-1","remaining_amount":5.50},
                 "refund_data":{"id":"ref-1","status":"COMPLETED","amount":5.00,"currency":"EUR",
                                "created":"2026-11-29T10:59:00Z"}}
                """);

        assertThat(payment("pay-1")).isEqualTo(before);
        assertThat(outcomes()).containsExactly("applied", "logged");
    }

    @Test
    void nestedCardShapeIsStoredForAPayment() throws Exception {
        send("m-alpha", """
                {"callback_time":"2026-11-29T10:00:00Z",
                 "card_account":{"card":{"card_brand":"MASTERCARD","issuing_country_code":"RS"}},
                 "payment_data":{"id":"pay-1","status":"NEW","amount":10.50,"currency":"EUR",
                                 "created":"2026-11-29T09:59:00Z"}}
                """);

        assertThat(payment("pay-1")).containsEntry("card_brand", "MASTERCARD").containsEntry("issuing_country_code", "RS");
    }

    @Test
    void paymentWithoutCardLeavesCardFieldsEmpty() throws Exception {
        send("m-alpha", """
                {"callback_time":"2026-11-29T10:00:00Z","payment_method":"EWALLET",
                 "payment_data":{"id":"pay-1","status":"NEW","amount":10.50,"currency":"EUR",
                                 "created":"2026-11-29T09:59:00Z"}}
                """);
        send("m-alpha", """
                {"callback_time":"2026-11-29T10:01:00Z","payment_method":"EWALLET",
                 "payment_data":{"id":"pay-1","status":"COMPLETED","amount":10.50,"currency":"EUR",
                                 "created":"2026-11-29T09:59:00Z"}}
                """);

        Map<String, Object> row = payment("pay-1");
        assertThat(row).containsEntry("status", "COMPLETED").containsEntry("payment_method", "EWALLET");
        assertThat(row.get("card_brand")).isNull();
        assertThat(row.get("issuing_country_code")).isNull();
        assertThat(row.get("rrn")).isNull();
        assertThat(row.get("arn")).isNull();
        assertThat(outcomes()).containsExactly("applied", "applied");
    }

    @Test
    void callbackWithoutPaymentDataIsLoggedAsOther() throws Exception {
        send("m-alpha", "{\"callback_time\":\"2026-11-29T10:00:00Z\"}");

        assertThat(events()).singleElement().satisfies(e -> assertThat(e).containsEntry("callback_type", "other")
                .containsEntry("outcome", "logged"));
    }

    @Test
    void invalidJsonIsRecordedAndGets400() throws Exception {
        for (String body : List.of("{not json", "", "null", "[1,2]", "{\"payment_data\":{\"amount\":\"lots\"}}")) {
            mvc.perform(post("/callbacks/m-alpha").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }

        assertThat(events()).hasSize(5).allSatisfy(e -> assertThat(e).containsEntry("callback_type", "other")
                .containsEntry("merchant_id", "m-alpha").containsEntry("outcome", "invalid"));
        assertThat(paymentCount()).isZero();
    }

    @Test
    void logPreviewIsCutTo200BytesOnOneLine() {
        String preview = CallbackService.bodyPreview(("{\"a\":\"line\nbreak\"" + "x".repeat(500)).getBytes());
        assertThat(preview).hasSizeLessThanOrEqualTo(220).doesNotContain("\n").startsWith("{\\\"a\\\"");
    }

    @Test
    void unknownMerchantGets404AndNothingIsStored() throws Exception {
        mvc.perform(post("/callbacks/m-gamma").contentType(MediaType.APPLICATION_JSON)
                        .content(payment("pay-1", "NEW", "10:00:00")))
                .andExpect(status().isNotFound());

        assertThat(paymentCount()).isZero();
        assertThat(events()).isEmpty();
    }

    @Test
    void everyOutcomeWritesOneEventRow() throws Exception {
        List<String> bodies = List.of(
                payment("pay-1", "AUTHORIZED", "10:00:00"),           // applied
                payment("pay-1", "IN_PROGRESS", "10:01:00"),          // stale
                declined("pay-2", "10", "10:02:00"),                  // applied
                payment("pay-2", "COMPLETED", "10:03:00"),            // unexpected
                "{\"payment_data\":{\"id\":\"pay-3\"}}",              // logged (no status)
                "{\"refund_data\":{\"id\":\"ref-1\",\"status\":\"AUTHORIZED\"}}"); // logged (refund)
        for (String body : bodies) {
            send("m-beta", body);
        }
        mvc.perform(post("/callbacks/m-beta").content("{oops")).andExpect(status().isBadRequest());

        assertThat(outcomes()).containsExactly("applied", "stale", "applied", "unexpected", "logged", "logged",
                "invalid");
        assertThat(events()).allSatisfy(e -> assertThat(e).containsEntry("merchant_id", "m-beta")
                .containsEntry("signature_valid", 1));
    }

    @Test
    void paymentUpsertRollsBackWhenEventInsertFails() {
        doThrow(new IllegalStateException("disk full")).when(store).insertEvent(any());
        Callback callback = mapper.readValue(payment("pay-1", "NEW", "10:00:00"), Callback.class);

        assertThatThrownBy(() -> service.process("m-alpha", callback)).hasMessage("disk full");

        assertThat(paymentCount()).isZero();
    }

    // --- helpers ---

    private void send(String merchantId, String body) throws Exception {
        mvc.perform(post("/callbacks/" + merchantId).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(content().string("OK"));
    }

    private static String payment(String id, String status, String time) {
        return """
                {"callback_time":"2026-11-29T%sZ","payment_method":"BANKCARD",
                 "merchant_order":{"id":"order-%s","description":"Test order"},
                 "card_account":{"card_brand":"VISA","issuing_country_code":"DE","holder":"Test Holder"},
                 "payment_data":{"id":"%s","status":"%s","amount":10.50,"currency":"EUR",
                                 "created":"2026-11-29T09:59:00Z","rrn":"rrn-1"}}
                """.formatted(time, id, id, status);
    }

    private static String declined(String id, String code, String time) {
        return """
                {"callback_time":"2026-11-29T%sZ","payment_method":"BANKCARD",
                 "payment_data":{"id":"%s","status":"DECLINED","amount":20.00,"currency":"EUR",
                                 "created":"2026-11-29T09:59:00Z","decline_code":"%s",
                                 "decline_reason":"Declined by bank"}}
                """.formatted(time, id, code);
    }

    private Map<String, Object> payment(String id) {
        return jdbc.sql("SELECT * FROM payments WHERE id = :id").param("id", id).query().singleRow();
    }

    private long paymentCount() {
        return jdbc.sql("SELECT COUNT(*) FROM payments").query(Long.class).single();
    }

    private List<Map<String, Object>> events() {
        return jdbc.sql("SELECT * FROM callback_events ORDER BY id").query().listOfRows();
    }

    private List<String> outcomes() {
        return jdbc.sql("SELECT outcome FROM callback_events ORDER BY id").query(String.class).list();
    }
}
