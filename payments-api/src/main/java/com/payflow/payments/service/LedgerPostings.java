package com.payflow.payments.service;

import com.payflow.payments.model.PaymentIntent;
import com.payflow.payments.model.Refund;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds the double entry postings we send to ledger-service.
 *
 * capture of A:  debit platform:card_receivable A
 *                credit merchant:{id}:balance A - fee
 *                credit platform:fees fee
 * refund of R:   debit merchant:{id}:balance R
 *                credit platform:card_receivable R   (fee is not returned, like stripe)
 */
public final class LedgerPostings {

    public static final String RECEIVABLE = "platform:card_receivable";
    public static final String FEES = "platform:fees";

    public record Entry(String account, String direction, long amount) {
    }

    public record Transaction(String reference, String type, String currency, String description,
                              List<Entry> entries) {
    }

    private LedgerPostings() {
    }

    public static String merchantAccount(String merchantId) {
        return "merchant:" + merchantId + ":balance";
    }

    public static long fee(long amount, int percentBps, int fixed) {
        long fee = Math.round(amount * percentBps / 10000.0) + fixed;
        return Math.min(fee, amount);
    }

    public static Transaction capture(PaymentIntent p, long amount, long fee) {
        List<Entry> entries = new ArrayList<>();
        entries.add(new Entry(RECEIVABLE, "debit", amount));
        if (amount - fee > 0) {
            entries.add(new Entry(merchantAccount(p.getMerchantId()), "credit", amount - fee));
        }
        if (fee > 0) {
            entries.add(new Entry(FEES, "credit", fee));
        }
        return new Transaction(p.getId() + ":capture", "capture", p.getCurrency(),
                "capture " + p.getId(), entries);
    }

    public static Transaction refund(PaymentIntent p, Refund r) {
        List<Entry> entries = List.of(
                new Entry(merchantAccount(p.getMerchantId()), "debit", r.getAmount()),
                new Entry(RECEIVABLE, "credit", r.getAmount()));
        return new Transaction(r.getId() + ":refund", "refund", p.getCurrency(),
                "refund " + r.getId() + " for " + p.getId(), entries);
    }
}
