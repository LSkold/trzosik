Synthetic Millennium CSV exports, hand-written to mimic the real format
(CLAUDE.md §5): unquoted values, own account numbers with a `PL` prefix,
counterparty account numbers without it, card purchases with the merchant
only in the description. Every name, account number and amount is fake. Never put a
real statement here.

- `two-accounts.csv`: two accounts in one file, a transfer between them,
  two identical coffees on one day, and a salary row whose description holds
  an unquoted comma, so it is shifted by one column.
- `overlap.csv`: a later export of the first account that overlaps the
  first file by three rows and adds one new row.
- `two-months.csv`: one account over October and November: a salary each
  month, more spent on groceries in November (a fact), and a transfer to an
  account that is not in the app (marked as internal by hand in the tests).
- `hints.csv`: payments with no dictionary match, for the suggestions on
  "Przypisz": two merchants sharing a first word ("Testowski") and a
  person paid with "CZYNSZ" in the title.
