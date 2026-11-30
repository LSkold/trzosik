-- First table of the data model (CLAUDE.md §7). More tables come with
-- the milestones that use them. Forward-only: never edit an applied migration.
create table household (
    id         bigint generated always as identity primary key,
    name       text        not null,
    created_at timestamptz not null default now()
);
