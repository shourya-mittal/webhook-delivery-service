package com.shourya.webhooks.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class WebhookSignerTest {

    @Test
    void matchesASignatureComputedOutsideJava() {
        // From Python: hmac.new(b"test-secret", b'1700000000.{"id":1}', hashlib.sha256).hexdigest()
        assertThat(WebhookSigner.sign("test-secret", 1700000000, "{\"id\":1}"))
                .isEqualTo("v1=7e20f4d04901c5d68deb886cfd7eec01a01825b08d20aeffeb37820a7ee2c068");
    }

    @Test
    void anyChangeGivesADifferentSignature() {
        String original = WebhookSigner.sign("test-secret", 1700000000, "{\"id\":1}");

        assertThat(WebhookSigner.sign("test-secret", 1700000000, "{\"id\":2}")).isNotEqualTo(original);
        assertThat(WebhookSigner.sign("test-secret", 1700000001, "{\"id\":1}")).isNotEqualTo(original);
        assertThat(WebhookSigner.sign("other-secret", 1700000000, "{\"id\":1}")).isNotEqualTo(original);
    }
}
