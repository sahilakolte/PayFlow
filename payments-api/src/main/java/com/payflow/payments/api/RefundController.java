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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/refunds")
public class RefundController {

    private final PaymentService service;
    private final IdempotencyService idempotency;
    private final ObjectMapper mapper;

    public RefundController(PaymentService service, IdempotencyService idempotency, ObjectMapper mapper) {
        this.service = service;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    @PostMapping
    public ResponseEntity<String> create(@RequestAttribute(ApiKeyFilter.MERCHANT_ATTR) Merchant m,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                         @Valid @RequestBody Requests.CreateRefund body,
                                         HttpServletRequest req) {
        return idempotency.run(m.getId(), key, RequestUtil.fingerprint(mapper, req, body), HttpStatus.OK,
                () -> Views.RefundView.of(service.refund(m, body)));
    }

    @GetMapping
    public Views.ListView<Views.RefundView> list(@RequestAttribute(ApiKeyFilter.MERCHANT_ATTR) Merchant m,
                                                 @RequestParam(name = "payment_intent", required = false) String pi) {
        return Views.ListView.of(service.refunds(m, pi).stream().map(Views.RefundView::of).toList());
    }
}
