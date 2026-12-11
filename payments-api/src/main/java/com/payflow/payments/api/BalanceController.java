package com.payflow.payments.api;

import com.payflow.payments.infra.LedgerClient;
import com.payflow.payments.model.Merchant;
import com.payflow.payments.service.LedgerPostings;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class BalanceController {

    private final LedgerClient ledger;

    public BalanceController(LedgerClient ledger) {
        this.ledger = ledger;
    }

    // balance comes straight from the ledger, payments-api does not keep its own copy
    @GetMapping("/v1/balance")
    public Map<String, Object> balance(@RequestAttribute(ApiKeyFilter.MERCHANT_ATTR) Merchant m) {
        try {
            return ledger.balance(LedgerPostings.merchantAccount(m.getId()));
        } catch (Exception e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "api_error", "ledger_unavailable",
                    "Balance is not available right now");
        }
    }
}
