package io.github.victoriaCat.callback_triage.properties;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The test merchants this receiver accepts callbacks for, from {@code callback-triage.merchants}.
 */
@ConfigurationProperties("callback-triage")
public record MerchantProperties(List<String> merchants) {

    public MerchantProperties {
        merchants = merchants == null ? List.of() : List.copyOf(merchants);
    }

    public boolean isKnown(String merchantId) {
        return merchants.contains(merchantId);
    }
}
