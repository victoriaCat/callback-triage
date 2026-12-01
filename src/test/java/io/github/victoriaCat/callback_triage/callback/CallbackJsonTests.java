package io.github.victoriaCat.callback_triage.callback;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * How callback JSON is read into {@link Callback}.
 */
class CallbackJsonTests {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void readsTheFlatCardShapeOfPaymentCallbacks() {
        Callback.CardAccount card = cardAccount("""
                {"card_account":{"card_brand":"VISA","issuing_country_code":"DE","masked_pan":"411111...1111"}}
                """);
        assertThat(card.brand()).isEqualTo("VISA");
        assertThat(card.countryCode()).isEqualTo("DE");
    }

    @Test
    void readsTheNestedCardShapeOfRefundCallbacks() {
        Callback.CardAccount card = cardAccount("""
                {"card_account":{"card":{"card_brand":"MASTERCARD","issuing_country_code":"RS"}}}
                """);
        assertThat(card.brand()).isEqualTo("MASTERCARD");
        assertThat(card.countryCode()).isEqualTo("RS");
    }

    @Test
    void flatFieldsWinWhenBothShapesArePresent() {
        Callback.CardAccount card = cardAccount("""
                {"card_account":{"card_brand":"VISA","card":{"card_brand":"MASTERCARD","issuing_country_code":"RS"}}}
                """);
        assertThat(card.brand()).isEqualTo("VISA");
        assertThat(card.countryCode()).isEqualTo("RS");
    }

    @Test
    void cardFieldsAreEmptyWhenNeitherShapeHasThem() {
        Callback.CardAccount card = cardAccount("{\"card_account\":{\"card\":{}}}");
        assertThat(card.brand()).isNull();
        assertThat(card.countryCode()).isNull();
    }

    private Callback.CardAccount cardAccount(String json) {
        return mapper.readValue(json, Callback.class).cardAccount();
    }
}
