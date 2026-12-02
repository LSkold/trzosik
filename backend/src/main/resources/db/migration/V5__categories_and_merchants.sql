-- Milestone 3: categories, merchants and the category of each transaction.
-- Categorization is deterministic code (CLAUDE.md §5 "Categorization"), no AI.

-- Fixed list with fixed ids: the code refers to categories by these ids (category/CategoryCode.java).
create table category (
    id      bigint primary key,
    code    text not null unique,
    name_pl text not null,
    kind    text not null check (kind in ('SPENDING', 'INCOME', 'NONE')),
    sort    int  not null
);

insert into category (id, code, name_pl, kind, sort) values
    (1,  'GROCERIES',     'Spożywcze',                          'SPENDING', 10),
    (2,  'ONLINE',        'Zakupy online',                      'SPENDING', 20),
    (3,  'EATING_OUT',    'Restauracje i jedzenie na wynos',    'SPENDING', 30),
    (4,  'TRANSPORT',     'Transport i paliwo',                 'SPENDING', 40),
    (5,  'HOME',          'Dom i rachunki',                     'SPENDING', 50),
    (6,  'HEALTH',        'Zdrowie',                            'SPENDING', 60),
    (7,  'KIDS',          'Dzieci',                             'SPENDING', 70),
    (8,  'CLOTHES',       'Ubrania',                            'SPENDING', 80),
    (9,  'FUN',           'Rozrywka i hobby',                   'SPENDING', 90),
    (10, 'SUBSCRIPTIONS', 'Subskrypcje',                        'SPENDING', 100),
    (11, 'LOANS',         'Kredyt i raty',                      'SPENDING', 110),
    (12, 'OTHER',         'Inne',                               'SPENDING', 120),
    (13, 'INCOME',        'Wpływy',                             'INCOME',   130),
    (14, 'UNCATEGORIZED', 'Bez kategorii',                      'NONE',     140);

-- One merchant per normalized name per household. The name can be a person
-- (a transfer), so it is encrypted; name_key (HMAC) is used for lookups.
create table merchant (
    id           bigint generated always as identity primary key,
    household_id bigint      not null references household (id),
    name_key     bytea       not null,                 -- HMAC of the normalized name
    name_enc     bytea       not null,                 -- display name, encrypted
    category_id  bigint      references category (id), -- the household's own choice; null = not chosen yet
    is_sensitive boolean     not null default false,   -- e.g. pharmacy: never named in notifications
    created_at   timestamptz not null default now(),
    unique (household_id, name_key)
);

alter table transaction
    add column merchant_id     bigint references merchant (id),
    add column category_id     bigint references category (id),
    add column category_source text check (category_source in ('USER', 'DICTIONARY', 'DIRECTION', 'NONE'));

create index transaction_merchant_ix on transaction (merchant_id);
