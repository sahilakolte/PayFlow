package com.payflow.ledger;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class LedgerRulesTest {

    static Model.EntryRequest e(String account, String dir, long amount) {
        return new Model.EntryRequest(account, dir, amount);
    }

    static Model.TransactionRequest txn(Model.EntryRequest... entries) {
        return new Model.TransactionRequest("ref", "capture", "inr", null, List.of(entries));
    }

    @Test
    void balancedTransactionIsOk() {
        assertThat(LedgerRules.check(txn(e("a", "debit", 100), e("b", "credit", 70), e("c", "credit", 30)))).isNull();
    }

    @Test
    void unbalancedIsRejected() {
        assertThat(LedgerRules.check(txn(e("a", "debit", 100), e("b", "credit", 99)))).contains("not balanced");
    }

    @Test
    void sameAccountBothSidesIsRejected() {
        assertThat(LedgerRules.check(txn(e("a", "debit", 100), e("a", "credit", 100)))).isNotNull();
    }

    @Test
    void retryWithSameEntriesMatches() {
        var req = txn(e("a", "debit", 100), e("b", "credit", 100));
        var existing = new Model.Transaction(1, "ref", "capture", "inr", null, OffsetDateTime.now(),
                List.of(new Model.Entry("b", "credit", 100, "inr"), new Model.Entry("a", "debit", 100, "inr")));
        assertThat(LedgerRules.sameEntries(req, existing)).isTrue();
        assertThat(LedgerRules.sameEntries(txn(e("a", "debit", 50), e("b", "credit", 50)), existing)).isFalse();
    }

    // random transactions: whatever passes the rules keeps the whole ledger at zero
    @Test
    void acceptedTransactionsAlwaysSumToZero() {
        Random rnd = new Random(7);
        Map<String, Long> balances = new HashMap<>();
        String[] accounts = {"platform:card_receivable", "platform:fees", "merchant:a:balance", "merchant:b:balance"};
        int accepted = 0;
        for (int i = 0; i < 1000; i++) {
            List<Model.EntryRequest> entries = new ArrayList<>();
            int n = 2 + rnd.nextInt(3);
            for (int j = 0; j < n; j++) {
                entries.add(e(accounts[rnd.nextInt(accounts.length)], rnd.nextBoolean() ? "debit" : "credit",
                        1 + rnd.nextInt(5)));
            }
            var t = new Model.TransactionRequest("r" + i, "x", "inr", null, entries);
            if (LedgerRules.check(t) == null) {
                accepted++;
                for (var en : entries) {
                    balances.merge(en.account(), en.direction().equals("debit") ? en.amount() : -en.amount(), Long::sum);
                }
            }
        }
        assertThat(accepted).isPositive();
        assertThat(balances.values().stream().mapToLong(Long::longValue).sum()).isZero();
    }
}
