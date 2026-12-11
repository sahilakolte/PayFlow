package com.payflow.payments.service;

import com.payflow.payments.api.ApiException;
import com.payflow.payments.api.Requests;
import org.junit.jupiter.api.Test;

import java.time.Year;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CardNetworkTest {

    private final CardNetwork network = new CardNetwork();
    private final int nextYear = Year.now().getValue() + 1;

    private Requests.Card card(String number) {
        return new Requests.Card(number, 12, nextYear, "123", "IN");
    }

    @Test
    void approvesTestCard() {
        var r = network.authorize(card("4242424242424242"), 1000);
        assertThat(r.approved()).isTrue();
        assertThat(r.brand()).isEqualTo("visa");
        assertThat(r.last4()).isEqualTo("4242");
    }

    @Test
    void declinesKnownDeclineCards() {
        assertThat(network.authorize(card("4000000000000002"), 1000).declineCode()).isEqualTo("generic_decline");
        assertThat(network.authorize(card("4000000000009995"), 1000).declineCode()).isEqualTo("insufficient_funds");
    }

    @Test
    void expiredCardIsDeclined() {
        var r = network.authorize(new Requests.Card("4242424242424242", 1, 2020, "123", null), 1000);
        assertThat(r.approved()).isFalse();
        assertThat(r.declineCode()).isEqualTo("expired_card");
    }

    @Test
    void badNumberFailsLuhn() {
        assertThatThrownBy(() -> network.authorize(card("4242424242424241"), 1000))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> network.authorize(card("abcd"), 1000)).isInstanceOf(ApiException.class);
    }

    @Test
    void cardToStringIsMasked() {
        assertThat(card("4242424242424242").toString()).doesNotContain("424242424242").contains("4242");
    }

    @Test
    void brands() {
        assertThat(CardNetwork.brand("5555555555554444")).isEqualTo("mastercard");
        assertThat(CardNetwork.brand("378282246310005")).isEqualTo("amex");
    }
}
