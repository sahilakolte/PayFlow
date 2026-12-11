create table ledger_transactions (
    id           bigserial primary key,
    reference    varchar(100) not null unique,
    type         varchar(30) not null,
    currency     varchar(3) not null,
    description  varchar(500),
    created_at   timestamptz not null default now()
);

create table ledger_entries (
    id              bigserial primary key,
    transaction_id  bigint not null references ledger_transactions(id),
    account         varchar(120) not null,
    direction       varchar(6) not null check (direction in ('debit', 'credit')),
    amount          bigint not null check (amount > 0),
    currency        varchar(3) not null,
    created_at      timestamptz not null default now()
);
create index idx_entries_account on ledger_entries(account);
create index idx_entries_txn on ledger_entries(transaction_id);

-- ledger is append only, fixing a mistake means posting a new reversing transaction
create function ledger_no_change() returns trigger as $$
begin
    raise exception 'ledger is append-only, % not allowed on %', tg_op, tg_table_name;
end;
$$ language plpgsql;

create trigger trg_txn_no_update before update or delete on ledger_transactions
    for each row execute function ledger_no_change();
create trigger trg_entry_no_update before update or delete on ledger_entries
    for each row execute function ledger_no_change();
