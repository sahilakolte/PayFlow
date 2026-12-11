package com.payflow.payments.service;

import com.payflow.payments.PayflowProperties;
import com.payflow.payments.api.ApiException;
import com.payflow.payments.api.Requests;
import com.payflow.payments.api.Views;
import com.payflow.payments.infra.Outbox;
import com.payflow.payments.model.Merchant;
import com.payflow.payments.model.PaymentIntent;
import com.payflow.payments.model.PaymentIntentRepository;
import com.payflow.payments.model.Refund;
import com.payflow.payments.model.RefundRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static net.logstash.logback.argument.StructuredArguments.kv;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentIntentRepository payments;
    private final RefundRepository refunds;
    private final CardNetwork cardNetwork;
    private final RiskClient risk;
    private final Outbox outbox;
    private final PayflowProperties props;

    public PaymentService(PaymentIntentRepository payments, RefundRepository refunds, CardNetwork cardNetwork,
                          RiskClient risk, Outbox outbox, PayflowProperties props) {
        this.payments = payments;
        this.refunds = refunds;
        this.cardNetwork = cardNetwork;
        this.risk = risk;
        this.outbox = outbox;
        this.props = props;
    }

    @Transactional
    public PaymentIntent create(Merchant m, Requests.CreatePayment req, String idemKey, String ip) {
        String captureMethod = req.captureMethod() == null ? "automatic" : req.captureMethod();
        PaymentIntent p = new PaymentIntent(Ids.next("pi"), m.getId(), req.amount(), req.currency(), captureMethod);
        p.setDescription(req.description());
        p.setCustomerEmail(req.customerEmail());
        p.setIdempotencyKey(idemKey);
        payments.save(p);
        log.info("payment created", kv("payment_intent", p.getId()), kv("amount", p.getAmount()),
                kv("currency", p.getCurrency()));

        if (Boolean.TRUE.equals(req.confirm())) {
            if (req.card() == null) {
                throw ApiException.invalid("parameter_missing", "card is required when confirm is true");
            }
            confirmInternal(m, p, req.card(), ip);
        }
        return p;
    }

    @Transactional
    public PaymentIntent confirm(Merchant m, String id, Requests.Confirm req, String ip) {
        PaymentIntent p = payments.lockById(id, m.getId()).orElseThrow(() -> ApiException.notFound("payment_intent"));
        if (!PaymentIntent.REQUIRES_CONFIRMATION.equals(p.getStatus())) {
            throw wrongState(p, "confirm");
        }
        if (req == null || req.card() == null) {
            throw ApiException.invalid("parameter_missing", "card is required");
        }
        confirmInternal(m, p, req.card(), ip);
        return p;
    }

    private void confirmInternal(Merchant m, PaymentIntent p, Requests.Card card, String ip) {
        CardNetwork.Result auth = cardNetwork.authorize(card, p.getAmount());
        p.setCardBrand(auth.brand());
        p.setCardLast4(auth.last4());
        p.setCardCountry(card.country());

        // fraud check before we ask the "bank"
        RiskClient.Verdict verdict = risk.score(p, card.country(), ip);
        p.setRiskVerdict(verdict.verdict());
        p.setRiskScore(verdict.score());
        log.info("risk verdict", kv("payment_intent", p.getId()), kv("risk_verdict", verdict.verdict()),
                kv("risk_score", verdict.score()));

        if (verdict.blocked()) {
            fail(m, p, "fraud_suspected");
            return;
        }
        if (!auth.approved()) {
            fail(m, p, auth.declineCode());
            return;
        }
        if ("automatic".equals(p.getCaptureMethod())) {
            doCapture(m, p, p.getAmount());
        } else {
            p.setStatus(PaymentIntent.REQUIRES_CAPTURE);
            payments.save(p);
            event(m, "payment_intent.amount_capturable_updated", Views.PaymentView.of(p));
        }
    }

    @Transactional
    public PaymentIntent capture(Merchant m, String id, Requests.Capture req) {
        PaymentIntent p = payments.lockById(id, m.getId()).orElseThrow(() -> ApiException.notFound("payment_intent"));
        if (!PaymentIntent.REQUIRES_CAPTURE.equals(p.getStatus())) {
            throw wrongState(p, "capture");
        }
        long amount = req == null || req.amountToCapture() == null ? p.getAmount() : req.amountToCapture();
        if (amount > p.getAmount()) {
            throw ApiException.invalid("amount_too_large", "amount_to_capture is more than the authorized amount");
        }
        doCapture(m, p, amount);
        return p;
    }

    private void doCapture(Merchant m, PaymentIntent p, long amount) {
        long fee = LedgerPostings.fee(amount, props.feePercentBps(), props.feeFixed());
        p.setAmountCaptured(amount);
        p.setStatus(PaymentIntent.SUCCEEDED);
        p.setDeclineCode(null);
        payments.save(p);

        outbox.add(Outbox.LEDGER, p.getId() + ":capture", LedgerPostings.capture(p, amount, fee));
        event(m, "payment_intent.succeeded", Views.PaymentView.of(p));
        log.info("payment captured", kv("payment_intent", p.getId()), kv("amount", amount), kv("fee", fee),
                kv("outcome", "succeeded"));
    }

    private void fail(Merchant m, PaymentIntent p, String declineCode) {
        p.setStatus(PaymentIntent.FAILED);
        p.setDeclineCode(declineCode);
        payments.save(p);
        event(m, "payment_intent.payment_failed", Views.PaymentView.of(p));
        log.info("payment declined", kv("payment_intent", p.getId()), kv("decline_code", declineCode),
                kv("outcome", "declined"));
    }

    @Transactional
    public PaymentIntent cancel(Merchant m, String id) {
        PaymentIntent p = payments.lockById(id, m.getId()).orElseThrow(() -> ApiException.notFound("payment_intent"));
        if (!PaymentIntent.REQUIRES_CONFIRMATION.equals(p.getStatus())
                && !PaymentIntent.REQUIRES_CAPTURE.equals(p.getStatus())) {
            throw wrongState(p, "cancel");
        }
        p.setStatus(PaymentIntent.CANCELED);
        payments.save(p);
        event(m, "payment_intent.canceled", Views.PaymentView.of(p));
        return p;
    }

    @Transactional
    public Refund refund(Merchant m, Requests.CreateRefund req) {
        PaymentIntent p = payments.lockById(req.paymentIntent(), m.getId())
                .orElseThrow(() -> ApiException.notFound("payment_intent"));
        if (!PaymentIntent.SUCCEEDED.equals(p.getStatus())) {
            throw wrongState(p, "refund");
        }
        long amount = req.amount() == null ? p.refundable() : req.amount();
        if (amount <= 0 || amount > p.refundable()) {
            throw ApiException.invalid("amount_too_large",
                    "Refund amount is more than what is left to refund (" + p.refundable() + ")");
        }
        Refund r = new Refund(Ids.next("re"), p.getId(), m.getId(), amount, req.reason());
        refunds.save(r);
        p.setAmountRefunded(p.getAmountRefunded() + amount);
        payments.save(p);

        outbox.add(Outbox.LEDGER, r.getId() + ":refund", LedgerPostings.refund(p, r));
        event(m, "refund.created", Views.RefundView.of(r));
        log.info("refund created", kv("payment_intent", p.getId()), kv("refund", r.getId()), kv("amount", amount));
        return r;
    }

    @Transactional(readOnly = true)
    public PaymentIntent get(Merchant m, String id) {
        return payments.findByIdAndMerchantId(id, m.getId()).orElseThrow(() -> ApiException.notFound("payment_intent"));
    }

    @Transactional(readOnly = true)
    public List<PaymentIntent> list(Merchant m, String status, int limit) {
        var page = PageRequest.of(0, Math.min(Math.max(limit, 1), 100));
        if (status == null) {
            return payments.findByMerchantIdOrderByCreatedAtDesc(m.getId(), page);
        }
        return payments.findByMerchantIdAndStatusOrderByCreatedAtDesc(m.getId(), status, page);
    }

    @Transactional(readOnly = true)
    public List<Refund> refunds(Merchant m, String paymentIntentId) {
        if (paymentIntentId != null) {
            get(m, paymentIntentId);
            return refunds.findByPaymentIntentIdOrderByCreatedAtDesc(paymentIntentId);
        }
        return refunds.findByMerchantIdOrderByCreatedAtDesc(m.getId());
    }

    private void event(Merchant m, String type, Object object) {
        String id = Ids.next("evt");
        Map<String, Object> evt = new LinkedHashMap<>();
        evt.put("id", id);
        evt.put("type", type);
        evt.put("created", Instant.now().getEpochSecond());
        evt.put("merchant_id", m.getId());
        evt.put("webhook_url", m.getWebhookUrl());
        evt.put("data", Map.of("object", object));
        outbox.add(Outbox.EVENT, id + ":" + type, evt);
    }

    private static ApiException wrongState(PaymentIntent p, String action) {
        return new ApiException(HttpStatus.BAD_REQUEST, "invalid_request_error", "payment_intent_unexpected_state",
                "Cannot " + action + " a payment_intent with status " + p.getStatus());
    }
}
