-- Trzosik-specific profile on top of the generic auth_user (CLAUDE.md §6, §7).
create table app_user (
    id           bigint primary key references auth_user (id) on delete cascade,
    household_id bigint      not null references household (id),
    display_name text        not null,
    created_at   timestamptz not null default now()
);
create index app_user_household_ix on app_user (household_id);

-- One-time links that let a second person join a household.
create table household_invite (
    id           bigint generated always as identity primary key,
    household_id bigint      not null references household (id),
    token_hash   text        not null unique,             -- SHA-256 hex; the token itself is never stored
    created_by   bigint      not null references app_user (id),
    expires_at   timestamptz not null,
    used_at      timestamptz,
    used_by      bigint references app_user (id),
    created_at   timestamptz not null default now()
);
