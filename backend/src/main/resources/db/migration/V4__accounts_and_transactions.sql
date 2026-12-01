-- Milestone 2: bank accounts, import batches and transactions (CLAUDE.md §5–§7).
-- Account numbers and counterparties are HMACs; names and descriptions are
-- encrypted (Tink AEAD, data key "household:<id>"). Money is grosze in bigint.

create table account (
    id            bigint generated always as identity primary key,
    household_id  bigint      not null references household (id),
    owner_user_id bigint      not null references app_user (id),
    bank          text        not null,                     -- MILLENNIUM, PKO_BP, PEKAO
    label         text        not null,
    type          text        not null default 'CHECKING' check (type in ('CHECKING', 'SAVINGS', 'CREDIT')),
    currency      char(3)     not null default 'PLN',
    number_hmac   bytea       not null,                     -- HMAC of the normalized account number
    created_at    timestamptz not null default now(),
    unique (household_id, number_hmac)
);

-- One uploaded file. A Millennium file can hold two accounts, so the batch
-- belongs to the household and each row names its account. The file itself
-- is never stored: only its SHA-256, to refuse the same file twice.
create table import_batch (
    id           bigint generated always as identity primary key,
    household_id bigint      not null references household (id),
    created_by   bigint      not null references app_user (id),
    recipe       text        not null,                      -- built-in recipe name, e.g. millennium-csv
    file_sha256  text        not null,
    period_from  date        not null,
    period_to    date        not null,
    row_count    int         not null,                      -- rows in the file
    added_count  int         not null,                      -- rows that were new (the rest were duplicates)
    created_at   timestamptz not null default now(),
    unique (household_id, file_sha256)
);

create table transaction (
    id               bigint generated always as identity primary key,
    household_id     bigint      not null references household (id),
    account_id       bigint      not null references account (id),
    import_batch_id  bigint      not null references import_batch (id),
    booking_date     date        not null,
    amount_minor     bigint      not null,                  -- negative = money out
    currency         char(3)     not null,
    counterparty_key bytea,                                 -- HMAC of the counterparty account number, else of its name
    raw_key          bytea       not null,                  -- HMAC of the raw counterparty + description
    counterparty_enc bytea,                                 -- kept only until a merchant is assigned (milestone 3)
    description_enc  bytea,                                 -- same
    is_internal      boolean     not null default false,
    dedup_key        bytea       not null unique,
    created_at       timestamptz not null default now()
);
create index transaction_household_date_ix on transaction (household_id, booking_date);
create index transaction_account_ix on transaction (account_id);
