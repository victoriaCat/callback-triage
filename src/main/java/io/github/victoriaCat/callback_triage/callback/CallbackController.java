package io.github.victoriaCat.callback_triage.callback;

import io.github.victoriaCat.callback_triage.properties.MerchantProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Receives callbacks at one path per test merchant. Replies 200 "OK" for every accepted callback, whatever its
 * outcome, because the provider retries anything else for about 37 hours.
 */
@RestController
class CallbackController {

    private static final Logger log = LoggerFactory.getLogger("callbacks");

    private final CallbackService service;
    private final MerchantProperties merchants;
    private final ObjectMapper mapper;

    CallbackController(CallbackService service, MerchantProperties merchants, ObjectMapper mapper) {
        this.service = service;
        this.merchants = merchants;
        this.mapper = mapper;
    }

    @PostMapping(path = "/callbacks/{merchantId}", produces = MediaType.TEXT_PLAIN_VALUE)
    ResponseEntity<String> receive(@PathVariable String merchantId, @RequestBody(required = false) byte[] body) {
        if (!merchants.isKnown(merchantId)) {
            log.warn("callback rejected merchant={} reason=unknown_merchant", CallbackService.clean(merchantId));
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Unknown merchant");
        }
        // The raw bytes are kept as received for the signature check; parsing never changes them.
        Callback callback;
        try {
            callback = body == null || body.length == 0 ? null : mapper.readValue(body, Callback.class);
        } catch (JacksonException e) {
            callback = null;
        }
        if (callback == null) {
            service.recordInvalid(merchantId, body);
            return ResponseEntity.badRequest().body("Invalid JSON");
        }
        service.process(merchantId, callback);
        return ResponseEntity.ok("OK");
    }
}
