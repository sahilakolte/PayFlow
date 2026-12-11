create table merchants (
    id            varchar(40) primary key,
    name          varchar(120) not null,
    api_key_hash  varchar(64) not null unique,
    webhook_url   varchar(500),
    created_at    timestamptz not null default now()
);

create table payment_intents (
    id               varchar(40) primary key,
    merchant_id      varchar(40) not null references merchants(id),
    amount           bigint not null check (amount > 0),
    currency         varchar(3) not null,
    status           varchar(30) not null,
    capture_method   varchar(20) not null,
    description      varchar(500),
    customer_email   varchar(200),
    card_brand       varchar(20),
    card_last4       varchar(4),
    card_country     varchar(2),
    decline_code     varchar(50),
    risk_verdict     varchar(20),
    risk_score       integer,
    amount_captured  bigint not null default 0,
    amount_refunded  bigint not null default 0,
    idempotency_key  varchar(255),
    version          integer not null default 0,
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now(),
    check (amount_refunded <= amount_captured),
    check (amount_captured <= amount)
);
create index idx_pi_merchant on payment_intents(merchant_id, created_at desc);
-- backup check, a key should never create two payments
create unique index uq_pi_idem on payment_intents(merchant_id, idempotency_key) where idempotency_key is not null;

create table refunds (
    id                 varchar(40) primary key,
    payment_intent_id  varchar(40) not null references payment_intents(id),
    merchant_id        varchar(40) not null references merchants(id),
    amount             bigint not null check (amount > 0),
    reason             varchar(100),
    status             varchar(20) not null,
    created_at         timestamptz not null default now()
);
create index idx_refund_pi on refunds(payment_intent_id);

-- one row per (merchant, key). the primary key is what stops two
-- concurrent requests with the same key from both going through
create table idempotency_keys (
    merchant_id    varchar(40) not null,
    idem_key       varchar(255) not null,
    request_hash   varchar(64) not null,
    status         varchar(20) not null,
    response_code  integer,
    response_body  text,
    created_at     timestamptz not null default now(),
    primary key (merchant_id, idem_key)
);

-- outbox: ledger postings and events are written in the same db
-- transaction as the payment, then sent by a background poller
create table outbox (
    id          bigserial primary key,
    kind        varchar(20) not null,
    ref         varchar(100) not null,
    payload     text not null,
    status      varchar(20) not null default 'PENDING',
    attempts    integer not null default 0,
    next_try_at timestamptz not null default now(),
    last_error  varchar(500),
    created_at  timestamptz not null default now(),
    sent_at     timestamptz
);
create index idx_outbox_pending on outbox(status, next_try_at);
