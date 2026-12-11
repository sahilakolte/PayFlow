package com.payflow.payments.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;

@Entity
@Table(name = "merchants")
public class Merchant {

    @Id
    private String id;
    private String name;
    @Column(name = "api_key_hash")
    private String apiKeyHash;
    @Column(name = "webhook_url")
    private String webhookUrl;
    @Column(name = "created_at")
    private OffsetDateTime createdAt = OffsetDateTime.now();

    protected Merchant() {
    }

    public Merchant(String id, String name, String apiKeyHash, String webhookUrl) {
        this.id = id;
        this.name = name;
        this.apiKeyHash = apiKeyHash;
        this.webhookUrl = webhookUrl;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getApiKeyHash() { return apiKeyHash; }
    public String getWebhookUrl() { return webhookUrl; }
    public void setWebhookUrl(String webhookUrl) { this.webhookUrl = webhookUrl; }
    public void setApiKeyHash(String apiKeyHash) { this.apiKeyHash = apiKeyHash; }
}
