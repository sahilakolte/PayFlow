package com.payflow.payments.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;

@Entity
@Table(name = "refunds")
public class Refund {

    @Id
    private String id;
    @Column(name = "payment_intent_id")
    private String paymentIntentId;
    @Column(name = "merchant_id")
    private String merchantId;
    private long amount;
    private String reason;
    private String status;
    @Column(name = "created_at")
    private OffsetDateTime createdAt = OffsetDateTime.now();

    protected Refund() {
    }

    public Refund(String id, String paymentIntentId, String merchantId, long amount, String reason) {
        this.id = id;
        this.paymentIntentId = paymentIntentId;
        this.merchantId = merchantId;
        this.amount = amount;
        this.reason = reason;
        this.status = "succeeded";
    }

    public String getId() { return id; }
    public String getPaymentIntentId() { return paymentIntentId; }
    public String getMerchantId() { return merchantId; }
    public long getAmount() { return amount; }
    public String getReason() { return reason; }
    public String getStatus() { return status; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
}
