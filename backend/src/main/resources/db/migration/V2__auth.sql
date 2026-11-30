-- Generic login (package app.trzosik.auth): credentials, 2FA and sessions.
-- Nothing here knows about households, so the module can move to other apps.

create table auth_user (
    id              bigint generated always as identity primary key,
    email           text        not null unique,          -- normalized to lower case
    password_hash   text        not null,                 -- BCrypt via DelegatingPasswordEncoder
    totp_secret_enc bytea,                                -- Tink AEAD, data key "auth-totp"
    totp_enabled    boolean     not null default false,
    totp_last_step  bigint      not null default 0,       -- blocks reuse of a TOTP code
    failed_attempts int         not null default 0,
    locked_until    timestamptz,
    created_at      timestamptz not null default now()
);

create table recovery_code (
    id        bigint generated always as identity primary key,
    user_id   bigint      not null references auth_user (id) on delete cascade,
    code_hash text        not null,                       -- SHA-256 hex of the normalized code
    used_at   timestamptz,
    unique (user_id, code_hash)
);

-- Data keys (Tink keysets) wrapped by the KEK, which lives outside the database.
create table data_key (
    name       text primary key,
    keyset_enc bytea       not null,
    created_at timestamptz not null default now()
);

-- Spring Session JDBC (schema-postgresql.sql from spring-session-jdbc 3.5).
create table spring_session (
    primary_id            char(36)     not null,
    session_id            char(36)     not null,
    creation_time         bigint       not null,
    last_access_time      bigint       not null,
    max_inactive_interval int          not null,
    expiry_time           bigint       not null,
    principal_name        varchar(100),
    constraint spring_session_pk primary key (primary_id)
);
create unique index spring_session_ix1 on spring_session (session_id);
create index spring_session_ix2 on spring_session (expiry_time);
create index spring_session_ix3 on spring_session (principal_name);

create table spring_session_attributes (
    session_primary_id char(36)     not null,
    attribute_name     varchar(200) not null,
    attribute_bytes    bytea        not null,
    constraint spring_session_attributes_pk primary key (session_primary_id, attribute_name),
    constraint spring_session_attributes_fk foreign key (session_primary_id)
        references spring_session (primary_id) on delete cascade
);
