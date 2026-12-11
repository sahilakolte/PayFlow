package com.payflow.payments.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.OffsetDateTime;

@Entity
@Table(name = "payment_intents")
public class PaymentIntent {

    // statuses (kept as plain strings, same names as stripe)
    public static final String REQUIRES_CONFIRMATION = "requires_confirmation";
    public static final String REQUIRES_CAPTURE = "requires_capture";
    public static final String SUCCEEDED = "succeeded";
    public static final String FAILED = "failed";
    public static final String CANCELED = "canceled";

    @Id
    private String id;
    @Column(name = "merchant_id")
    private String merchantId;
    private long amount;
    private String currency;
    private String status;
    @Column(name = "capture_method")
    private String captureMethod;
    private String description;
    @Column(name = "customer_email")
    private String customerEmail;
    @Column(name = "card_brand")
    private String cardBrand;
    @Column(name = "card_last4")
    private String cardLast4;
    @Column(name = "card_country")
    private String cardCountry;
    @Column(name = "decline_code")
    private String declineCode;
    @Column(name = "risk_verdict")
    private String riskVerdict;
    @Column(name = "risk_score")
    private Integer riskScore;
    @Column(name = "amount_captured")
    private long amountCaptured;
    @Column(name = "amount_refunded")
    private long amountRefunded;
    @Column(name = "idempotency_key")
    private String idempotencyKey;
    @Version
    private Integer version;
    @Column(name = "created_at")
    private OffsetDateTime createdAt = OffsetDateTime.now();
    @Column(name = "updated_at")
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    protected PaymentIntent() {
    }

    public PaymentIntent(String id, String merchantId, long amount, String currency, String captureMethod) {
        this.id = id;
        this.merchantId = merchantId;
        this.amount = amount;
        this.currency = currency;
        this.captureMethod = captureMethod;
        this.status = REQUIRES_CONFIRMATION;
    }

    @PreUpdate
    void touch() {
        updatedAt = OffsetDateTime.now();
    }

    public long refundable() {
        return amountCaptured - amountRefunded;
    }

    public String getId() { return id; }
    public String getMerchantId() { return merchantId; }
    public long getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getCaptureMethod() { return captureMethod; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getCustomerEmail() { return customerEmail; }
    public void setCustomerEmail(String customerEmail) { this.customerEmail = customerEmail; }
    public String getCardBrand() { return cardBrand; }
    public void setCardBrand(String cardBrand) { this.cardBrand = cardBrand; }
    public String getCardLast4() { return cardLast4; }
    public void setCardLast4(String cardLast4) { this.cardLast4 = cardLast4; }
    public String getCardCountry() { return cardCountry; }
    public void setCardCountry(String cardCountry) { this.cardCountry = cardCountry; }
    public String getDeclineCode() { return declineCode; }
    public void setDeclineCode(String declineCode) { this.declineCode = declineCode; }
    public String getRiskVerdict() { return riskVerdict; }
    public void setRiskVerdict(String riskVerdict) { this.riskVerdict = riskVerdict; }
    public Integer getRiskScore() { return riskScore; }
    public void setRiskScore(Integer riskScore) { this.riskScore = riskScore; }
    public long getAmountCaptured() { return amountCaptured; }
    public void setAmountCaptured(long amountCaptured) { this.amountCaptured = amountCaptured; }
    public long getAmountRefunded() { return amountRefunded; }
    public void setAmountRefunded(long amountRefunded) { this.amountRefunded = amountRefunded; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
}
