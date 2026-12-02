-- Milestone 3b: transfers between the household's own accounts (CLAUDE.md §6)
-- never count as income or spending. is_internal (from V4) now records why:
--   ACCOUNT: the counterparty account number is one of the household's accounts;
--   USER:    someone marked or unmarked it by hand (never changed automatically).
-- Null means nothing decided yet.
alter table transaction
    add column internal_source text check (internal_source in ('ACCOUNT', 'USER'));

-- Rows imported before this migration: counterparty_key is the HMAC of the
-- counterparty's account number, the same HMAC as account.number_hmac.
update transaction t
   set is_internal = true, internal_source = 'ACCOUNT',
       counterparty_enc = null, description_enc = null   -- nothing needs a transfer's texts
  from account a
 where a.household_id = t.household_id and a.number_hmac = t.counterparty_key;
