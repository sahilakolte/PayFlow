package com.payflow.webhooks;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SignerTest {

    private static final String SECRET = "whsec_test";
    private static final String BODY = "{\"id\":\"evt_1\",\"type\":\"payment_intent.succeeded\"}";

    @Test
    void signedPayloadVerifies() {
        String header = Signer.sign(SECRET, 1000, BODY);
        assertThat(header).startsWith("t=1000,v1=");
        assertThat(Signer.verify(SECRET, header, BODY, 1010, 300)).isTrue();
    }

    @Test
    void tamperedBodyFails() {
        String header = Signer.sign(SECRET, 1000, BODY);
        assertThat(Signer.verify(SECRET, header, BODY.replace("evt_1", "evt_2"), 1000, 300)).isFalse();
    }

    @Test
    void wrongSecretFails() {
        String header = Signer.sign("other", 1000, BODY);
        assertThat(Signer.verify(SECRET, header, BODY, 1000, 300)).isFalse();
    }

    @Test
    void oldSignatureIsRejected() {
        // replay of a payload from 10 minutes ago
        String header = Signer.sign(SECRET, 1000, BODY);
        assertThat(Signer.verify(SECRET, header, BODY, 1600, 300)).isFalse();
    }

    @Test
    void garbageHeaderFails() {
        assertThat(Signer.verify(SECRET, "nonsense", BODY, 1000, 300)).isFalse();
        assertThat(Signer.verify(SECRET, null, BODY, 1000, 300)).isFalse();
        assertThat(Signer.verify(SECRET, "t=abc,v1=00", BODY, 1000, 300)).isFalse();
    }
}
