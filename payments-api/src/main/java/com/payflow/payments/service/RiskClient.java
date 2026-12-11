package com.payflow.payments.service;

import com.payflow.payments.PayflowProperties;
import com.payflow.payments.model.PaymentIntent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Calls risk-service (python, owned by the other teammate).
 * POST /v1/score -> {"verdict": "allow|review|block", "score": 0-100, "reasons": [...]}
 * If it is down or disabled we let the payment through so payments don't stop.
 */
@Component
public class RiskClient {

    private static final Logger log = LoggerFactory.getLogger(RiskClient.class);

    public record Verdict(String verdict, Integer score, List<String> reasons) {
        public boolean blocked() {
            return "block".equals(verdict);
        }
    }

    private final PayflowProperties props;
    private final RestClient http;

    public RiskClient(PayflowProperties props) {
        this.props = props;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(500);
        factory.setReadTimeout(800);
        this.http = RestClient.builder().baseUrl(props.risk().url()).requestFactory(factory).build();
    }

    public Verdict score(PaymentIntent p, String cardCountry, String ip) {
        if (!props.risk().enabled()) {
            return new Verdict("allow", null, List.of("risk_disabled"));
        }
        Map<String, Object> body = new HashMap<>();
        body.put("payment_intent", p.getId());
        body.put("merchant_id", p.getMerchantId());
        body.put("amount", p.getAmount());
        body.put("currency", p.getCurrency());
        body.put("email", p.getCustomerEmail());
        body.put("card_last4", p.getCardLast4());
        body.put("card_country", cardCountry);
        body.put("ip", ip);
        try {
            Verdict v = http.post().uri("/v1/score").body(body).retrieve().body(Verdict.class);
            if (v == null || v.verdict() == null) {
                return new Verdict("allow", null, List.of("risk_empty_response"));
            }
            return v;
        } catch (Exception e) {
            log.warn("risk-service call failed, allowing payment: {}", e.getMessage());
            return new Verdict("allow", null, List.of("risk_unavailable"));
        }
    }
}
