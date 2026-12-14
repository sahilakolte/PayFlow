package com.payflow.payments.api;

import com.payflow.payments.model.PaymentIntent;
import com.payflow.payments.model.Refund;

import java.util.List;

// what we send back to clients
public final class Views {

    private Views() {
    }

    public record CardView(String brand, String last4, String country) {
    }

    public record PaymentView(String id, String object, long amount, long amountCaptured, long amountRefunded,
                              String currency, String status, String captureMethod, String description,
                              String customerEmail, CardView card, String declineCode, String riskVerdict,
                              Integer riskScore, long created, String idempotencyKey) {

        public static PaymentView of(PaymentIntent p) {
            CardView card = p.getCardLast4() == null ? null
                    : new CardView(p.getCardBrand(), p.getCardLast4(), p.getCardCountry());
            return new PaymentView(p.getId(), "payment_intent", p.getAmount(), p.getAmountCaptured(),
                    p.getAmountRefunded(), p.getCurrency(), p.getStatus(), p.getCaptureMethod(),
                    p.getDescription(), p.getCustomerEmail(), card, p.getDeclineCode(), p.getRiskVerdict(),
                    p.getRiskScore(), p.getCreatedAt().toEpochSecond(), p.getIdempotencyKey());
        }
    }

    public record RefundView(String id, String object, String paymentIntent, long amount, String reason,
                             String status, long created) {

        public static RefundView of(Refund r) {
            return new RefundView(r.getId(), "refund", r.getPaymentIntentId(), r.getAmount(), r.getReason(),
                    r.getStatus(), r.getCreatedAt().toEpochSecond());
        }
    }

    public record ListView<T>(String object, List<T> data) {

        public static <T> ListView<T> of(List<T> data) {
            return new ListView<>("list", data);
        }
    }
}
