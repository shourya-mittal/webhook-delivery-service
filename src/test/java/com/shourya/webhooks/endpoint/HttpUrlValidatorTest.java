package com.shourya.webhooks.endpoint;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HttpUrlValidatorTest {

    private final HttpUrlValidator validator = new HttpUrlValidator();

    @ParameterizedTest
    @ValueSource(strings = {"https://example.com/hook", "http://localhost:9000", "HTTPS://example.com/a?b=c"})
    void acceptsHttpUrls(String url) {
        assertThat(validator.isValid(url, null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "example.com/hook", "ftp://example.com", "file:///etc/passwd", "javascript:alert(1)",
            "http://", "http:///hook", "https://user:pass@example.com", "http://example.com:99999", "http://exa mple.com"})
    void rejectsEverythingElse(String url) {
        assertThat(validator.isValid(url, null)).isFalse();
    }
}
