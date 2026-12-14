package com.payflow.ledger;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@Validated
public class LedgerController {

    private final LedgerService ledger;

    @Value("${info.app.version:dev}")
    private String version;

    public LedgerController(LedgerService ledger) {
        this.ledger = ledger;
    }

    @PostMapping("/v1/transactions")
    public ResponseEntity<Model.Transaction> post(@Valid @RequestBody Model.TransactionRequest req) {
        var result = ledger.post(req);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.transaction());
    }

    @GetMapping("/v1/transactions")
    public List<Model.Transaction> recent(@RequestParam(required = false) String account,
                                          @RequestParam(defaultValue = "50") int limit) {
        return ledger.recent(account, limit);
    }

    @GetMapping("/v1/transactions/{reference}")
    public Model.Transaction get(@PathVariable String reference) {
        return ledger.get(reference);
    }

    @PostMapping("/internal/transactions/lookup")
    public List<Model.Transaction> lookup(
            @RequestBody @Size(min = 1, max = 1000) List<@NotBlank @Size(max = 100) String> references) {
        return ledger.findByReferences(references);
    }

    @GetMapping("/v1/accounts")
    public List<Map<String, Object>> accounts() {
        return ledger.accounts();
    }

    @GetMapping("/v1/accounts/{account}/balance")
    public Map<String, Object> balance(@PathVariable String account) {
        return ledger.balance(account);
    }

    @GetMapping("/v1/references")
    public List<Map<String, Object>> references() {
        return ledger.references();
    }

    @GetMapping("/v1/integrity")
    public ResponseEntity<Map<String, Object>> integrity() {
        Map<String, Object> result = ledger.integrity();
        // 409 when broken so a plain curl -f in the pipeline fails
        boolean ok = (Boolean) result.get("balanced");
        return ResponseEntity.status(ok ? HttpStatus.OK : HttpStatus.CONFLICT).body(result);
    }

    @GetMapping("/version")
    public Map<String, String> version() {
        return Map.of("service", "ledger-service", "version", version);
    }
}
