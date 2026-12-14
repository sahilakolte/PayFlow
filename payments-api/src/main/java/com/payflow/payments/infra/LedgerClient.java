package com.payflow.payments.infra;

import com.payflow.payments.PayflowProperties;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

@Component
public class LedgerClient {

    private final RestClient http;

    public LedgerClient(PayflowProperties props) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1000);
        factory.setReadTimeout(3000);
        this.http = RestClient.builder().baseUrl(props.ledgerUrl()).requestFactory(factory).build();
    }

    // ledger dedupes on reference so sending the same posting twice is safe
    public void post(String json) {
        http.post().uri("/v1/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .body(json)
                .retrieve()
                .toBodilessEntity();
    }

    public Map<String, Object> balance(String account) {
        return http.get().uri("/v1/accounts/{account}/balance", account)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    public List<Map<String, Object>> transactions(List<String> references) {
        return http.post().uri("/internal/transactions/lookup")
                .contentType(MediaType.APPLICATION_JSON).body(references)
                .retrieve().body(new ParameterizedTypeReference<>() {});
    }

    // reference -> total amount, used by reconcile
    public List<Map<String, Object>> references() {
        return http.get().uri("/v1/references")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }
}
