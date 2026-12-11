package com.payflow.ledger;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The rules every transaction must follow before it goes in the ledger.
 * Kept separate from the db code so it is easy to unit test.
 */
public final class LedgerRules {

    private LedgerRules() {
    }

    // returns null if ok, otherwise the reason
    public static String check(Model.TransactionRequest t) {
        long debits = 0;
        long credits = 0;
        Set<String> accounts = new HashSet<>();
        for (Model.EntryRequest e : t.entries()) {
            if (e.amount() == null || e.amount() <= 0) {
                return "entry amounts must be positive";
            }
            if (e.direction().equals("debit")) {
                debits = Math.addExact(debits, e.amount());
            } else {
                credits = Math.addExact(credits, e.amount());
            }
            accounts.add(e.account());
        }
        if (debits != credits) {
            return "transaction is not balanced: debits=" + debits + " credits=" + credits;
        }
        if (accounts.size() < 2) {
            return "transaction must touch at least two accounts";
        }
        return null;
    }

    // same reference posted again with the same entries is a retry, not a conflict
    public static boolean sameEntries(Model.TransactionRequest req, Model.Transaction existing) {
        if (req.entries().size() != existing.entries().size()) {
            return false;
        }
        List<String> a = req.entries().stream().map(e -> e.account() + "|" + e.direction() + "|" + e.amount()).sorted().toList();
        List<String> b = existing.entries().stream().map(e -> e.account() + "|" + e.direction() + "|" + e.amount()).sorted().toList();
        return a.equals(b);
    }
}
