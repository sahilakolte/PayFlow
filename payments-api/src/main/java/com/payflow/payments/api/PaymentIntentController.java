package com.payflow.payments.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.payments.model.Merchant;
import com.payflow.payments.service.IdempotencyService;
import com.payflow.payments.service.PaymentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1")
public class PaymentIntentController {

    private final PaymentService service;
    private final IdempotencyService idempotency;
    private final ObjectMapper mapper;

    public PaymentIntentController(PaymentService service, IdempotencyService idempotency, ObjectMapper mapper) {
        this.service = service;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    @PostMapping("/payment_intents")
    public ResponseEntity<String> create(@RequestAttribute(ApiKeyFilter.MERCHANT_ATTR) Merchant m,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                         @Valid @RequestBody Requests.CreatePayment body,
                                         HttpServletRequest req) {
        return idempotency.run(m.getId(), key, fingerprint(req, body), HttpStatus.OK,
                () -> Views.PaymentView.of(service.create(m, body, key, clientIp(req))));
    }

    @GetMapping("/payment_intents")
    public Views.ListView<Views.PaymentView> list(@RequestAttribute(ApiKeyFilter.MERCHANT_ATTR) Merchant m,
                                                  @RequestParam(required = false) String status,
                                                  @RequestParam(defaultValue = "20") int limit) {
        return Views.ListView.of(service.list(m, status, limit).stream().map(Views.PaymentView::of).toList());
    }

    @GetMapping("/payment_intents/{id}")
    public Views.PaymentView get(@RequestAttribute(ApiKeyFilter.MERCHANT_ATTR) Merchant m, @PathVariable String id) {
        return Views.PaymentView.of(service.get(m, id));
    }

    @PostMapping("/payment_intents/{id}/confirm")
    public ResponseEntity<String> confirm(@RequestAttribute(ApiKeyFilter.MERCHANT_ATTR) Merchant m,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                          @PathVariable String id,
                                          @Valid @RequestBody Requests.Confirm body,
                                          HttpServletRequest req) {
        return idempotency.run(m.getId(), key, fingerprint(req, body), HttpStatus.OK,
                () -> Views.PaymentView.of(service.confirm(m, id, body, clientIp(req))));
    }

    @PostMapping("/payment_intents/{id}/capture")
    public ResponseEntity<String> capture(@RequestAttribute(ApiKeyFilter.MERCHANT_ATTR) Merchant m,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                          @PathVariable String id,
                                          @Valid @RequestBody(required = false) Requests.Capture body,
                                          HttpServletRequest req) {
        return idempotency.run(m.getId(), key, fingerprint(req, body), HttpStatus.OK,
                () -> Views.PaymentView.of(service.capture(m, id, body)));
    }

    @PostMapping("/payment_intents/{id}/cancel")
    public ResponseEntity<String> cancel(@RequestAttribute(ApiKeyFilter.MERCHANT_ATTR) Merchant m,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                         @PathVariable String id,
                                         HttpServletRequest req) {
        return idempotency.run(m.getId(), key, fingerprint(req, null), HttpStatus.OK,
                () -> Views.PaymentView.of(service.cancel(m, id)));
    }

    private String fingerprint(HttpServletRequest req, Object body) {
        return RequestUtil.fingerprint(mapper, req, body);
    }

    private static String clientIp(HttpServletRequest req) {
        return RequestUtil.clientIp(req);
    }
}
