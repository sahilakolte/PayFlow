package com.payflow.payments.service;

import com.payflow.payments.model.PaymentIntent;
import com.payflow.payments.model.Refund;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LedgerPostingsTest {

    static long debits(LedgerPostings.Transaction t) {
        return t.entries().stream().filter(e -> e.direction().equals("debit")).mapToLong(LedgerPostings.Entry::amount).sum();
    }

    static long credits(LedgerPostings.Transaction t) {
        return t.entries().stream().filter(e -> e.direction().equals("credit")).mapToLong(LedgerPostings.Entry::amount).sum();
    }

    @Test
    void feeIsPercentPlusFixed() {
        assertThat(LedgerPostings.fee(10000, 290, 30)).isEqualTo(320);
        // fee can't be more than the payment
        assertThat(LedgerPostings.fee(50, 290, 100)).isEqualTo(50);
    }

    @Test
    void captureIsBalanced() {
        PaymentIntent p = new PaymentIntent("pi_1", "mer_1", 10000, "inr", "automatic");
        var t = LedgerPostings.capture(p, 10000, 320);
        assertThat(t.reference()).isEqualTo("pi_1:capture");
        assertThat(debits(t)).isEqualTo(10000).isEqualTo(credits(t));
    }

    @Test
    void refundIsBalanced() {
        PaymentIntent p = new PaymentIntent("pi_1", "mer_1", 10000, "inr", "automatic");
        var t = LedgerPostings.refund(p, new Refund("re_1", "pi_1", "mer_1", 2500, null));
        assertThat(t.reference()).isEqualTo("re_1:refund");
        assertThat(debits(t)).isEqualTo(2500).isEqualTo(credits(t));
    }
}
