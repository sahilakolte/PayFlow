# PayFlow architecture

```mermaid
flowchart LR
    Merchant["Merchant browser"] --> Ingress["Ingress / nginx"]
    MerchantAPI["Merchant API client"] --> Ingress
    Ingress --> Dashboard["React merchant dashboard"]
    Dashboard -->|same-origin read API| Payments["Payments API"]
    Ingress --> Payments
    Payments --> Risk["Python risk service"]
    Payments -->|dedupe and rate limits| Redis
    Payments -->|payment state and outbox| Postgres
    Payments --> Ledger["Double-entry ledger"]
    Ledger --> Postgres
    Payments -->|payment events| RabbitMQ
    RabbitMQ --> Webhooks["Webhook dispatcher"]
    Payments -->|merchant-scoped attempts| Webhooks
    Webhooks -->|attempt history| Postgres
    Webhooks -->|signed delivery| Receiver["Mock merchant receiver"]
    Logs["Service container JSON logs"] --> Filebeat --> Logstash["Logstash / card redaction"] --> Elasticsearch --> Kibana
    GitHub --> Jenkins --> DockerHub["Docker Hub"]
    Jenkins --> Ansible --> Kubernetes["Kubernetes rolling updates and payments HPA"]
    DockerHub --> Kubernetes
    Vault -->|DB and API credentials| Kubernetes
    Vault -->|registry and test credentials| Jenkins
```
