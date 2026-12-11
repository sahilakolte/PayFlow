create table webhook_attempts (
    id           bigserial primary key,
    event_id     varchar(40) not null,
    event_type   varchar(60) not null,
    merchant_id  varchar(40) not null,
    url          varchar(500) not null,
    attempt      integer not null,
    status_code  integer,
    success      boolean not null,
    error        varchar(500),
    duration_ms  integer,
    next_retry_at timestamptz,
    created_at   timestamptz not null default now()
);
create index idx_attempts_merchant on webhook_attempts(merchant_id, created_at desc);
create index idx_attempts_event on webhook_attempts(event_id);
