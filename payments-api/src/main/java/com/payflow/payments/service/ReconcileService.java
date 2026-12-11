package com.payflow.payments.service;

import com.payflow.payments.infra.LedgerClient;
import com.payflow.payments.infra.Outbox;
import com.payflow.payments.model.PaymentIntent;
import com.payflow.payments.model.PaymentIntentRepository;
import com.payflow.payments.model.Refund;
import com.payflow.payments.model.RefundRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Checks that every captured payment and refund has exactly the matching
 * ledger transaction. Used by the deploy gate in jenkins.
 */
@Service
public class ReconcileService {

    private final PaymentIntentRepository payments;
    private final RefundRepository refunds;
    private final LedgerClient ledger;
    private final Outbox outbox;

    public ReconcileService(PaymentIntentRepository payments, RefundRepository refunds, LedgerClient ledger,
                            Outbox outbox) {
        this.payments = payments;
        this.refunds = refunds;
        this.ledger = ledger;
        this.outbox = outbox;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> reconcile() {
        Map<String, Long> expected = new HashMap<>();
        for (PaymentIntent p : payments.findByAmountCapturedGreaterThan(0)) {
            expected.put(p.getId() + ":capture", p.getAmountCaptured());
        }
        List<Refund> allRefunds = refunds.findAll();
        for (Refund r : allRefunds) {
            expected.put(r.getId() + ":refund", r.getAmount());
        }

        Map<String, Long> inLedger = new HashMap<>();
        for (Map<String, Object> row : ledger.references()) {
            inLedger.put((String) row.get("reference"), ((Number) row.get("amount")).longValue());
        }

        List<String> missing = new ArrayList<>();
        List<String> mismatched = new ArrayList<>();
        for (var e : expected.entrySet()) {
            Long got = inLedger.get(e.getKey());
            if (got == null) {
                missing.add(e.getKey());
            } else if (!got.equals(e.getValue())) {
                mismatched.add(e.getKey() + " expected=" + e.getValue() + " ledger=" + got);
            }
        }
        List<String> unknown = inLedger.keySet().stream().filter(k -> !expected.containsKey(k)).toList();
        long duplicateKeys = payments.countDuplicateKeys();
        long pending = outbox.pending(Outbox.LEDGER);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", missing.isEmpty() && mismatched.isEmpty() && unknown.isEmpty() && duplicateKeys == 0);
        out.put("payments_checked", expected.size() - allRefunds.size());
        out.put("refunds_checked", allRefunds.size());
        out.put("pending_ledger_postings", pending);
        out.put("duplicate_idempotency_keys", duplicateKeys);
        out.put("missing", limit(missing));
        out.put("mismatched", limit(mismatched));
        out.put("unknown", limit(unknown));
        return out;
    }

    private static List<String> limit(List<String> l) {
        return l.size() > 50 ? l.subList(0, 50) : l;
    }
}
