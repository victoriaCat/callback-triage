package io.github.victoriaCat.callback_triage.callback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import io.github.victoriaCat.callback_triage.TestDatabase;

/**
 * The one-line-per-callback log.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class CallbackLogTests extends TestDatabase {

    @Autowired
    MockMvc mvc;

    @Test
    void declinedCallbackLogsItsDeclineCode(CapturedOutput output) throws Exception {
        send("""
                {"callback_time":"2026-11-29T10:00:00Z",
                 "payment_data":{"id":"log-declined","status":"DECLINED","amount":20.00,"currency":"EUR",
                                 "created":"2026-11-29T09:59:00Z","decline_code":"13",
                                 "decline_reason":"Insufficient funds"}}
                """);

        assertThat(output).contains(
                "callback type=payment merchant=m-alpha payment=log-declined refund=- status=DECLINED outcome=applied code=13");
    }

    @Test
    void callbackWithoutDeclineCodeLogsNoCode(CapturedOutput output) throws Exception {
        send("""
                {"callback_time":"2026-11-29T10:00:00Z",
                 "payment_data":{"id":"log-new","status":"NEW","amount":20.00,"currency":"EUR",
                                 "created":"2026-11-29T09:59:00Z"}}
                """);

        assertThat(output).contains("payment=log-new refund=- status=NEW outcome=applied")
                .doesNotContain("payment=log-new refund=- status=NEW outcome=applied code=");
    }

    @Test
    void declineCodeComesBeforeTheNote(CapturedOutput output) throws Exception {
        send("""
                {"callback_time":"2026-11-29T10:00:00Z",
                 "payment_data":{"id":"log-odd","status":"DECLINED","amount":-1,"currency":"EUR",
                                 "created":"2026-11-29T09:59:00Z","decline_code":"19"}}
                """);

        assertThat(output).contains("payment=log-odd refund=- status=DECLINED outcome=logged code=19 note=invalid_amount");
    }

    private void send(String body) throws Exception {
        mvc.perform(post("/callbacks/m-alpha").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }
}
