package com.payflow.ledger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static net.logstash.logback.argument.StructuredArguments.kv;

@Service
public class LedgerService {

    private static final Logger log = LoggerFactory.getLogger(LedgerService.class);

    public record PostResult(Model.Transaction transaction, boolean created) {
    }

    private final LedgerRepository repo;
    private final Set<String> assetAccounts;

    public LedgerService(LedgerRepository repo, @Value("${ledger.asset-accounts}") Set<String> assetAccounts) {
        this.repo = repo;
        this.assetAccounts = assetAccounts;
    }

    @Transactional
    public PostResult post(Model.TransactionRequest req) {
        String problem = LedgerRules.check(req);
        if (problem != null) {
            log.warn("rejected ledger transaction", kv("reference", req.reference()), kv("reason", problem));
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, problem);
        }
        var id = repo.insertTransaction(req);
        Model.Transaction t = repo.findByReference(req.reference()).orElseThrow();
        if (id.isEmpty()) {
            // reference already posted. a retry is fine, different entries is a bug on the caller side
            if (!LedgerRules.sameEntries(req, t)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "reference " + req.reference() + " already posted with different entries");
            }
            log.info("duplicate ledger post ignored", kv("reference", req.reference()));
            return new PostResult(t, false);
        }
        log.info("ledger transaction posted", kv("reference", t.reference()), kv("type", t.type()),
                kv("entries", t.entries().size()));
        return new PostResult(t, true);
    }

    public Model.Transaction get(String reference) {
        return repo.findByReference(reference)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no such transaction"));
    }

    public List<Model.Transaction> findByReferences(List<String> references) {
        return repo.findByReferences(references);
    }

    public List<Model.Transaction> recent(String account, int limit) {
        return repo.recent(account, Math.min(Math.max(limit, 1), 200));
    }

    // stripe like balance object for one account
    public Map<String, Object> balance(String account) {
        List<Model.Money> available = new ArrayList<>();
        for (var t : repo.accountTotals(account)) {
            available.add(new Model.Money(t.currency(), signed(t)));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("object", "balance");
        out.put("account", account);
        out.put("available", available);
        return out;
    }

    public List<Map<String, Object>> accounts() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (var t : repo.accountTotals(null)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("account", t.account());
            row.put("currency", t.currency());
            row.put("debits", t.debits());
            row.put("credits", t.credits());
            row.put("balance", signed(t));
            out.add(row);
        }
        return out;
    }

    private long signed(LedgerRepository.AccountTotal t) {
        return assetAccounts.contains(t.account()) ? t.debits() - t.credits() : t.credits() - t.debits();
    }

    public List<Map<String, Object>> references() {
        return repo.references();
    }

    /**
     * The money invariant: total debits == total credits and every single
     * transaction balances. Jenkins checks this after each deploy.
     */
    public Map<String, Object> integrity() {
        Map<String, Object> totals = repo.totals();
        long debits = ((Number) totals.get("total_debits")).longValue();
        long credits = ((Number) totals.get("total_credits")).longValue();
        List<String> unbalanced = repo.unbalancedReferences();
        List<String> empty = repo.transactionsWithoutEntries();
        boolean ok = debits == credits && unbalanced.isEmpty() && empty.isEmpty();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("balanced", ok);
        out.putAll(totals);
        out.put("unbalanced_transactions", unbalanced);
        out.put("transactions_without_entries", empty);
        out.put("checked_at", OffsetDateTime.now().toString());
        if (!ok) {
            log.error("ledger integrity check failed", kv("total_debits", debits), kv("total_credits", credits),
                    kv("unbalanced", unbalanced.size()));
        }
        return out;
    }
}
