package com.payflow.payments.api;

import com.payflow.payments.infra.LedgerClient;
import com.payflow.payments.model.Merchant;
import com.payflow.payments.model.RefundRepository;
import com.payflow.payments.service.PaymentService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
public class PaymentActivityController {

    private final PaymentService payments;
    private final RefundRepository refunds;
    private final LedgerClient ledger;
    private final RestClient webhooks;

    public PaymentActivityController(PaymentService payments, RefundRepository refunds, LedgerClient ledger,
                                     @Value("${payflow.webhook-service-url}") String webhookServiceUrl) {
        this.payments = payments;
        this.refunds = refunds;
        this.ledger = ledger;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1000);
        factory.setReadTimeout(3000);
        this.webhooks = RestClient.builder().baseUrl(webhookServiceUrl).requestFactory(factory).build();
    }

    @GetMapping("/v1/payment_intents/{id}/ledger")
    public Views.ListView<Map<String, Object>> ledger(@RequestAttribute(ApiKeyFilter.MERCHANT_ATTR) Merchant merchant,
                                                     @PathVariable String id) {
        var payment = payments.get(merchant, id);
        if (payment.getAmountCaptured() == 0) {
            return Views.ListView.of(List.of());
        }

        List<String> references = new ArrayList<>();
        references.add(payment.getId() + ":capture");
        for (var refund : refunds.findByPaymentIntentIdOrderByCreatedAtDesc(payment.getId())) {
            references.add(refund.getId() + ":refund");
        }

        try {
            List<Map<String, Object>> transactions = new ArrayList<>();
            for (int offset = 0; offset < references.size(); offset += 1000) {
                int end = Math.min(offset + 1000, references.size());
                transactions.addAll(ledger.transactions(references.subList(offset, end)));
            }
            return Views.ListView.of(transactions);
        } catch (RestClientException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "api_error", "ledger_unavailable",
                    "Ledger entries are not available right now");
        }
    }

    @GetMapping("/v1/webhook_attempts")
    public Map<String, Object> attempts(@RequestAttribute(ApiKeyFilter.MERCHANT_ATTR) Merchant merchant,
                                        @RequestParam(defaultValue = "50") int limit) {
        try {
            return webhooks.get().uri(builder -> builder.path("/v1/webhook_attempts")
                    .queryParam("merchant_id", merchant.getId())
                    .queryParam("limit", limit).build())
                    .retrieve().body(new ParameterizedTypeReference<>() {});
        } catch (RestClientException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "api_error", "webhooks_unavailable",
                    "Webhook attempts are not available right now");
        }
    }
}
