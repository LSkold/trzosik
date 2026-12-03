# Trzosik

> **Trzosik – pilnuje Waszej kasy.**
> A private family budget review app. It reads our bank statements and shows facts that help us save: where the money goes, what we pay for regularly, and whether our savings could earn more.

This file is the single source of truth for the project. Claude Code reads it automatically, so keep it up to date whenever a decision changes.

---

## 1. Context

- **Users:** Łukasz and his wife only, both on iPhone. The app is private and never public.
- **Goal:** built for us first. It goes further (other families, modest passive income) only if it proves useful in our own home.
- **Approach:** one household budget, not a "fair split" between partners. We're looking for savings, not settling who pays what.
- **Tone:** computed facts only, e.g. "Zakupy online +12% vs październik". No commentary or advice in the UI.
- **No AI in the app** (decided 2026-12-02): no LLM or other AI service reads our data or runs inside the app. Import, categorization and the offers check are deterministic code with tests. AI is only a tool for writing that code.
- **Language:** UI in Polish. Code, commits, comments and docs in English.

## 2. Status

- [x] Idea, name, logo, palette, first mockups
- [ ] **Milestone 1: skeleton** ← in progress: app skeleton, compose, deploy pipeline and login with 2FA done; check "Add to Home Screen" on both iPhones
- [ ] **Milestone 2: Millennium CSV import** ← in progress: accounts, transactions, preview/confirm import with dedup (header confirmed on a real export 2026-12-01)
- [ ] **Milestone 3: Wydatki** ← in progress: categorization with the "Przypisz" screen (3a), the month summary API with basic internal transfers (3b) and the Wydatki screen (3c: what's left, the fact, category bars, a category's transactions, marking transfers, month switcher, person filter, category hint on "Przypisz", changing a category from the list) done; check it on both iPhones. The subscriptions teaser card waits for milestone 5
- [ ] Milestones 4–6 (see §12)

---

## 3. Tech stack

| Layer | Choice |
|---|---|
| Backend | Java 21, Spring Boot 3.x, Maven, modular monolith (package by feature) |
| Database | PostgreSQL 16, Flyway migrations |
| Frontend | Angular (latest stable), standalone components and signals, PWA via `ng add @angular/pwa` |
| PDF parsing | Apache PDFBox, run locally on the server |
| Crypto | Google Tink (AEAD envelope encryption, HMAC) |
| Auth | Own generic module `app.trzosik.auth` (Liberio had no login code yet, so trzosik is the first implementation and Liberio can copy it later): Spring Security, email + password (BCrypt), TOTP 2FA, recovery codes, server-side sessions in Postgres (Spring Session JDBC). Nothing in `auth` may depend on households or money. |
| Tests | JUnit 5, Testcontainers (Postgres), Angular unit tests, Playwright for a few e2e checks |
| Runtime | Docker Compose on one small shared server (Hetzner Cloud, EU), one compose project per app |
| CI/CD | GitHub Actions; images in GHCR; deploy over Tailscale SSH on merge to `main` |

**On iPhone:** open the app in Safari, then "Add to Home Screen". It runs full screen with its own icon. Web push works for home-screen apps on iOS 16.4+, once the user allows it.
**Later, only if needed:** wrap the same Angular app with Capacitor and ship through TestFlight. That needs the $99/year Apple Developer account and a Mac.

### Proposed repo layout

```
trzosik/
├── CLAUDE.md
├── backend/            Spring Boot app
│   └── src/main/java/app/trzosik/
│       ├── household/      households, members, accounts
│       ├── importing/      fingerprints, recipes, CSV/PDF parsers
│       ├── transaction/    transactions, dedup, internal transfers
│       ├── category/       merchants, categories, rules
│       ├── recurring/      subscriptions, instalments, mortgage, yearly bills
│       ├── savings/        balances, real rate, offers check
│       ├── notification/   web push, calendar (.ics)
│       └── shared/         crypto, money, time, errors
├── frontend/           Angular PWA
├── deploy/             compose.yml, Tailscale serve config, nginx config, backup scripts, cloud-init
├── brand/              logo SVGs (mark, mark-bold, app icon, lockup)
└── .github/workflows/  ci.yml, deploy.yml
```

---

## 4. Product: MVP phases

The order goes from the big picture to growing what's left over:

1. **Spending (Wydatki):** where the money goes, the biggest and smallest categories, and where we spend more than we think.
2. **Subscriptions (Subskrypcje):** everything we pay for regularly, with a calendar event before each renewal. Instalments and the mortgage are covered here too.
3. **Savings (Oszczędności):** whether spare money could earn more.

Bottom nav, three tabs: **Wydatki · Subskrypcje · Oszczędności**, each a big icon (wallet, calendar with a repeat arrow, sprout) with a small label under it; the active tab's icon is `--attention` pink.

### 4.1 Spending screen

- **Hero number:** what's left this month, e.g. `+1 000 zł` (green `--positive` when positive). It's not spending alone.
- Under it, smaller: income (*Wpływy*) and spending (*Wydatki*) for the month, plus a thin bar showing the % of income used ("Wydane 83% wpływów").
- One computed-fact line at most, e.g. "Zakupy online +12% względem października". Use `--warning` for an increase, with an arrow-up icon before the text.
- **Na co poszło:** top categories as simple horizontal bars. The biggest is navy; the rest are muted blue.
- A subscriptions teaser card: monthly total, one fact, and a CTA to the Subscriptions tab.
- A month switcher pill in the header ("Listopad").
- Filter: whole household, or by person.
- Tapping a category bar lists its transactions; tapping a payment there changes its category (for the whole merchant, §5).
- Transfers between our own accounts **never** count as income or spending.

### 4.2 Subscriptions screen

- **Detection:** same counterparty, similar amount, regular cycle (monthly or yearly). The user confirms each one once, and it's remembered.
- **Top:** total monthly subscriptions, plus the yearly total.
- **Main list:** monthly subscriptions sorted by cost. Each row has name, amount, next renewal date and an "add to calendar" button (.ics download).
- **"Roczne" (yearly) section** below: real price and renewal date, e.g. "Ubezpieczenie, 1 200 zł, odnawia się w marcu". The monthly equivalent shows only in the details.
- **Duplicate and creeping charges** are flagged, e.g. "Apple pobiera 4 opłaty co miesiąc, razem 244 zł, w lutym było 67 zł".
- **Instalments (raty 0%)** have their own section, because they can't be cancelled and they end:
  - progress ("7 z 10 spłacone" with a bar), last payment date and amount remaining;
  - a computed fact: "W marcu Twoje miesięczne koszty spadną o 150 zł";
  - an instalment that disappeared is flagged ("Rata 224,92 zł chyba się skończyła").
- **Mortgage (kredyt hipoteczny)** has a separate section and isn't treated as a subscription. It shows the next due date, with a reminder before it.

### 4.3 Savings screen

- **Top:** what our savings actually earned. The real rate is worked out from interest payments in the statements and month-end balances.
- A comparison with today's rates, shown as facts, not advice.
- Promo alerts: "Twoja promocja kończy się 24-go".
- Safety cushion: how many months of spending our savings cover.
- **Weekly offers check:** our own banks first (Millennium, PKO BP, Pekao): official savings and deposit offers. Only if none of them is better, other options (e.g. government bonds).
  - Each rate is stored with its date, source URL and conditions (new money only, end date, limits).
  - Each bank's public offer page is read by a hand-written parser (no AI). A page that no longer parses is reported, never guessed. Code checks every result:
    - the rate is in a plausible range (e.g. 0–10%);
    - a big change vs last week is flagged as `SUSPECT`;
    - the source link is always shown;
    - the user verifies before acting.
  - Notification style: "Jest okazja, żeby zarobić więcej", with a link to check it.

### 4.4 Other detectors (from the first prototype; later)

Bank fees (e.g. SMS notifications), deferred payments (PayU / PayPo), irregular yearly payments (insurance, electricity settlements), and a calendar of big payments over the next 12 months with a suggested monthly amount to set aside. A score out of 100 with a "potential" score is a maybe for later; it isn't part of the MVP.

---

## 5. Import

**Accounts:**
- Millennium: CSV.
- PKO BP: monthly PDF.
- Pekao SA: the wife's account; format still to check.

**User flow:** choose a file → see a preview of a few rows → confirm.

**Pipeline:**

1. Compute the file **fingerprint**: for CSV, the normalized header row; for PDF, the bank name plus a layout signature from PDFBox text.
2. **Known fingerprint:** apply its hand-written **recipe** (in code, `importing/Recipes.java`) with plain Java.
   - CSV recipe: a column mapping (date, amount, counterparty, description, account), date format, decimal separator, encoding, rows to skip.
   - PDF recipe: a regex over the text that PDFBox extracts locally.
3. **Unknown fingerprint:** refuse the file ("Nie rozpoznaję tego pliku"). A new bank format gets a hand-written recipe in a PR, tested on a synthetic fixture that mimics the real layout, and checked against the change in balance.
4. After parsing, **delete the uploaded file**. Keep only the transactions plus the file's SHA-256 (to block a second import of the same file).
5. **Dedup:** a stable key per row, `HMAC(account_id, booking_date, amount_minor, raw_key, ordinal_in_day)`. Re-importing an overlapping period must not duplicate rows.

**Known Millennium CSV issues** (the parser must handle them, with tests):
- Salary rows were once noted as shifted by one column; on 2026-12-01 Łukasz saw no shift in a real export (debits in Obciążenia, credits in Uznania). The parser still repairs a one-column shift (e.g. an unquoted comma in a title) and checks the running balance, as a safeguard.
- Values are unquoted. Own account numbers start with `PL`; counterparty account numbers don't. Both normalize to the same HMAC.
- One export file can hold **two accounts**. Split by the account column.

### Categorization (deterministic, milestone 3)

Every transaction gets a merchant and a category by plain code, the same way every time:

1. **Normalize** the counterparty name (or the description when it is empty or a payment processor such as PayU): upper case, no diacritics, no card numbers, dates, store numbers or other tokens with digits, no legal forms (SP. Z O.O., S.A.), no city names after the first word, at most four words (`category/MerchantName.java`). "Żabka Z1234 Warszawa" becomes `ZABKA`. Same normalized name = same merchant in the household. A row with nothing left after normalizing gets no merchant (no shared "Bez nazwy"); it stays "Bez kategorii" and its texts are not kept, since nothing could use them.
2. **Priority**, first match wins:
   1. the household's own choice: once someone picks a spending category for a merchant, it applies to all its payments, past and future (Zdrowie also marks it sensitive);
   2. the built-in dictionary of merchant patterns (e.g. `ZABKA`, `BIEDRONKA`, `LIDL` → Spożywcze; `ORLEN`, `BP` → Transport i paliwo), in code with tests (`category/Dictionary.java`). The longest matching pattern wins, then the one starting earlier in the name; a pattern under 6 letters must start the name. A chain match renames the merchant (all Żabka shops are one merchant); health places are marked sensitive;
   3. direction: money in → Wpływy, unless it is a refund (below);
   4. otherwise "Bez kategorii", shown on the screen for one-tap assignment (payments only; Wpływy can't be picked there).
   On "Przypisz" one category is highlighted in navy as a **suggestion** (`category/Suggestions.java`), never applied by itself. First match wins: a dictionary pattern in the name, then in the latest description (same rules as above, so a short pattern must start the text); a keyword in the name or description (e.g. CZYNSZ → Dom i rachunki, RATA → Kredyt i raty, PRZEDSZKOLE → Dzieci); last, the household's choice for another merchant whose name starts with the same word (4+ letters, not a common word like "Sklep"; the most common choice wins). Decided 2026-12-03.
   A category can be **changed later** by tapping a payment in a category's transaction list; like "Przypisz", the choice is the merchant's and applies to all its payments, past and future.
3. A **refund** is money in from a merchant with a category from 1 or 2 that is no bigger than the biggest payment to that merchant. It lowers that category's spending and is not income. Bigger money in (e.g. a salary from a company that is also in the dictionary) is Wpływy. Decided 2026-12-02 after review.

**Test fixtures:** synthetic only, hand-written to mimic the real format. **Never commit real statements**; see §8.

---

## 6. Household: one budget, three accounts

- One `household`; Łukasz and his wife are its members.
- Accounts belong to the household, and each is tagged with its owner (view together or filter by person).
- All summaries are computed per household.
- **Internal transfers are excluded from spending and income.** Detect them in this order:
  1. **Strongest:** the counterparty account number matches one of the household's accounts. Compare HMACs only; account numbers are never stored in plain text.
  2. **Fallback:** same amount, opposite sign, within 2–3 days, both accounts in the household.
  3. **Unclear cases:** the app asks "Czy to przelew między Wami?", and one tap confirms.
  4. A confirmed case becomes a saved **rule** (e.g. title "na życie" between these two accounts = internal), applied automatically from then on.
- **Milestone 3 has the basic version:** rule 1 (re-run after every import, so an account added later also marks older transfers to it) plus marking or unmarking a transaction by hand. Rules 2–4 come in milestone 4.
- **Month summary facts:** a category's spending is a fact when it grew by at least 10% and at least 50 zł vs the previous month; the biggest such increase is shown. "Bez kategorii" is never a fact. Only PLN rows count. A transfer between our own accounts is not a payment when deciding what counts as a refund. Refunds are decided again whenever transfers change (after an import or a mark by hand). A category whose refunds beat its payments shows a negative net, so the bars add up to the spending total.

---

## 7. Data model (draft)

All money is stored as `amount_minor BIGINT` (grosze) plus a `currency CHAR(3)`. Never use floating point for money.

| Table | Key columns |
|---|---|
| `household` | id, name, created_at |
| `auth_user` | id, email, password_hash, totp_secret_enc, totp_enabled, totp_last_step, failed_attempts, locked_until (generic login, package `auth`) |
| `app_user` | id (= `auth_user.id`), household_id, display_name (trzosik profile, package `household`) |
| `household_invite` | id, household_id, token_hash, created_by, expires_at, used_at, used_by |
| `account` | id, household_id, owner_user_id, bank, label, type (CHECKING / SAVINGS / CREDIT), currency, `number_hmac` |
| `import_batch` | id, household_id, created_by, recipe (name), file_sha256 (unique per household), period_from, period_to, row_count, added_count, created_at. No account_id: one Millennium file can hold two accounts. |
| `transaction` | id, household_id, account_id, import_batch_id, booking_date, amount_minor, currency, merchant_id, category_id, category_source (USER / DICTIONARY / DIRECTION / NONE), `counterparty_key` (HMAC of the counterparty account number, else of its name), `raw_key` (HMAC of the raw counterparty + description), `counterparty_enc` / `description_enc` (BYTEA, encrypted, only until the category is known), is_internal, internal_source (ACCOUNT = counterparty is one of our accounts / USER = marked by hand, never changed automatically), transfer_pair_id, dedup_key (unique) |
| `merchant` | id, household_id, `name_key` (HMAC of the normalized name, unique per household), `name_enc` (display name, encrypted: it can be a person), category_id (the household's own choice, null until chosen), `is_sensitive` |
| `category` | id (fixed, seeded), code, name_pl, kind (SPENDING / INCOME / NONE), sort. No subcategories. |
| `rule` | id, household_id, kind, match JSONB, action JSONB, created_from (USER_CONFIRMED / SYSTEM). Milestone 4 (internal transfers); a merchant's category choice lives on `merchant`. |
| `recurring_item` | id, household_id, merchant_id, kind (SUBSCRIPTION / YEARLY / INSTALMENT / MORTGAGE), amount_minor, cycle, next_date, confirmed, paid_count, total_count |
| `account_balance` | account_id, month, balance_minor (month-end) |
| `monthly_total` | household_id, month, category_id, amount_minor (derived; rebuildable) |
| `savings_offer` | id, bank, product, rate_bps, conditions JSONB, source_url, checked_at, status (OK / SUSPECT) |
| `finding` | id, household_id, kind, payload JSONB, created_at, dismissed_at |
| `push_subscription` | id, user_id, endpoint, keys_enc |

**Principles:**
- Raw counterparty names and descriptions are kept encrypted **only while the transaction is "Bez kategorii"**; once a category is known (the household's choice, the dictionary or money in = Wpływy) they are deleted and the app shows the merchant name. Until then the "Przypisz" screen shows the latest description to help choose. Decided 2026-12-01, made concrete in milestone 3. A transfer found by account number keeps no texts either (nothing needs them); one marked by hand keeps them, so undoing a wrong tap gives "Przypisz" its description back.
- Merchants with `is_sensitive = true` (e.g. pharmacy, doctor) are shown only as their category, never by name, in notifications.
- `monthly_total` and `finding` are derived and can always be rebuilt from transactions.

---

## 8. Security (from day one)

These are hard rules. Claude Code must follow them in every PR.

**Network**
- No public ports. The server, both iPhones and the iPad are on **Tailscale**. HTTPS uses Tailscale's certificate on the private `*.ts.net` name (`tailscale serve`), which a PWA install needs.
- Only **Tailscale SSH**. OpenSSH is not exposed; the Hetzner Cloud Firewall has **no inbound rules** (Tailscale works over outbound connections only).
- Tailscale ACLs decide who reaches which app: family devices reach `trzosik` and the game, `tag:ci` reaches only SSH on `tag:server`. The iPad uses Łukasz's login for now; limiting it to the game later needs a separate login for the son.

**Data**
- Hosting in the EU only (Hetzner Falkenstein, Nuremberg or Helsinki).
- **Field-level encryption** with Tink AEAD, envelope style: one data key (DEK) per household, wrapped by a key-encryption key (KEK) kept outside the database (GitHub secret `TRZOSIK_KEK`, written once to the server's root-only `.env`; see `deploy/SETUP.md`). A copy of the KEK lives in Łukasz's password manager; without it the backups cannot be decrypted. It covers counterparty names, descriptions and push keys.
- Account numbers and counterparty identifiers are **HMACs** (Tink, separate key), never plain text.
- **Delete uploaded files** right after parsing.
- **No transaction data in logs.** No amounts, names, descriptions or account numbers, at any log level. Log IDs and counts only. Add a test or ArchUnit rule if practical.
- Backups: a nightly `pg_dump`, encrypted (age or restic) **before** it leaves the VM, stored **with a different provider than the server** (e.g. Backblaze B2 EU). Test a restore regularly.

**Auth**
- Login with email + password plus 2FA (TOTP, required for every account). Secure, HttpOnly, SameSite=Strict cookies; CSRF on (XSRF-TOKEN cookie).
- Sessions: 30 days from the last use, stored in Postgres, so a deploy does not log anyone out. Session ids change at every login step.
- Lockout: 5 failed password or code attempts lock the account for 15 minutes.
- No public sign-up: the first account is created on first run (only while no account exists); others join with a one-time invite link (48 h).
- TOTP secrets are encrypted with Tink (data key `auth-totp`, wrapped by the KEK); recovery codes and invite tokens are stored as SHA-256 only.
- Every query is scoped by `household_id`, checked in the service layer, not just the controller.

**No AI**
- The app calls no AI or LLM service, with any data, masked or not. Transactions never leave our server except in the encrypted backup.

**Repo**
- **Never commit real statements, exports or personal data.** `.gitignore` must cover `*.csv`, `*.pdf` and `*.xlsx` outside `**/test/resources/fixtures/`, plus `private/` and `.env*`.
- Secrets only in GitHub Actions secrets or on the VM, never in code.
- Dependabot or Renovate on; CI fails on known critical CVEs.

**Before opening to other families:** a GDPR review and a proper security audit.

---

## 9. Hosting and deploy

- **Server:** one small paid **Hetzner Cloud** VM in an EU location, shared by trzosik and Łukasz's other private apps (e.g. a game for his son on the iPad). Start with the smallest x86 shared-vCPU plan with 2 vCPU / 4 GB RAM / 40 GB (CX23 at the time of writing, roughly €4–6/month incl. IPv4; check the current price). Ubuntu 24.04 LTS. Upgrade in place (rescale) if RAM gets tight.
  - x86, not Arm: CI builds on standard GitHub runners without emulation.
  - Set up once with `deploy/cloud-init.yaml` (Docker, Tailscale with Tailscale SSH, unattended upgrades, no OpenSSH on the internet). Rebuilding the server = new VM + same cloud-init + restore backup.
  - Hetzner Cloud Firewall: no inbound rules at all.
- **Access model:** private to our tailnet, not "home Wi-Fi only". The phones keep working outside home; nothing is reachable from the internet. Devices need the Tailscale app.
- **Multi-app layout on the server:**

  ```
  /srv/apps/
  ├── trzosik/   compose.yml, .env (secrets, root-only)
  └── <game>/    compose.yml, .env
  ```

  - Each app is its own compose project with its own Docker network and its own Postgres (if it needs one). Apps never share a database.
  - Each app has a **Tailscale sidecar container** (`tailscale/tailscale`, `TS_SERVE_CONFIG`) that joins the tailnet as its own node, e.g. `trzosik.<tailnet>.ts.net`, and serves HTTPS to the app's `web` container. So every app gets its own origin (clean PWA scope and storage), its own certificate and its own ACL tag, and no shared reverse proxy is needed.
  - The host itself is a separate node `tag:server`, used only for SSH/deploy.
- **trzosik compose services:** `ts` (Tailscale sidecar), `web` (nginx serving the Angular build and proxying `/api`), `backend`, `postgres`.
- **Deploy:** on every merge to `main`, GitHub Actions builds the images, pushes them to GHCR, joins the tailnet with `tailscale/github-action` (OAuth client, ephemeral, `tag:ci`), and over Tailscale SSH runs `docker login ghcr.io` with the job's short-lived `GITHUB_TOKEN`, then `docker compose pull && docker compose up -d` in `/srv/apps/trzosik`. No long-lived registry token on the server.
- **First deploy:** the server must have Docker, the `deploy` user and `/srv/apps/trzosik`; `deploy/bootstrap.sh` sets them up (idempotent, also adds 2 GB swap). The sidecar joins the tailnet once with the GitHub secret `TS_TRZOSIK_AUTHKEY` (auth key, tag `tag:trzosik`); its state then lives in a volume. The deploy generates `POSTGRES_PASSWORD` into `/srv/apps/trzosik/.env` on the first run.
- **Memory budget (small server):** every container has a `mem_limit`; the backend JVM is capped at `-Xmx256m` (serial GC), Postgres uses small buffers. Keep new services within these limits.
- **Tailscale ACL (sketch):** `group:family` (Łukasz, wife) → `tag:trzosik:443`; `tag:ci` → `tag:server` SSH only; Łukasz → `tag:server` SSH.

## 10. Dev workflow (phone-first)

Goal: after the one-time setup, everything happens on the phone.

1. Plan and ask for work in the Claude app (project chat / Claude Code on the web), on this GitHub repo.
2. Claude Code opens a small PR. CI (`ci.yml`) runs backend and frontend tests on every PR.
3. Review in the GitHub mobile app (diff, CI status, comments) and merge there.
4. Merge to `main` deploys automatically (`deploy.yml`). A failed deploy leaves the previous containers running.
5. Test the PWA on the iPhone over Tailscale. Each PR description says what to tap to check it.
6. Dependency updates come as Renovate/Dependabot PRs, merged from the phone like any other.

No local dev environment is needed. If something must be run on the server, use Tailscale SSH from the phone (Termius with the Tailscale VPN on; the Tailscale app has no terminal) only as a last resort; normal changes go through a PR.

The one-time setup (accounts, server, Tailscale, secrets) is listed in `deploy/SETUP.md`. Most of it works in a phone browser; a PC is just more comfortable for the Tailscale ACL editor.

**Rules for Claude Code in this repo:**
- Small PRs: one milestone step per PR, with tests and a short description of how to check it on the phone.
- Ask before adding a new dependency or changing a decision in this file. If a decision changes, update this file in the same PR.
- UI strings in Polish. Money formatted `1 234,56 zł` (`pl-PL`), with tabular numerals.
- Fixtures and seeds are synthetic and must look obviously fake.
- Migrations: Flyway, forward-only, never edit an applied migration.

---

## 11. Design

Minimalist: a white base with navy ink, light blue surfaces, and pink accents. Rounded, friendly, calm.

### Tokens

```css
:root {
  --ink:          #072D59; /* navy: text, logo, main bars, charts */
  --ink-hover:    #041B36;
  --text-2:       #3E5470; /* secondary text */
  --muted:        #5B6B80; /* labels, captions, inactive tabs */
  --bg:           #FFFFFF;
  --surface:      #EEF8FD; /* cards */
  --tint:         #DBF2FC; /* borders, tracks, pills */
  --bar-muted:    #8FB3D1; /* non-top category bars */
  --accent:       #FD6E88; /* primary CTA background (text on it is navy) */
  --attention:    #E84D6E; /* icons, active tab icon, new items */
  --attention-2:  #D63A5E; /* big upcoming payments */
  --accent-soft:  #FFE3E9; /* pink badge background */
  --positive:     #1F8A5B; /* "what's left" when positive */
  --warning:      #B4690E; /* increases vs last month */
}
```

**Meaning of the colors:**
- **Pink means "act" or "look here"**, never "loss" or "bad".
- Increases use `--warning` (the Wydatki fact: `--warning` text with an arrow-up icon).
- Green is only for the positive "what's left" number.

### Type

- **Nunito**, weights 400, 600, 700 and 800. Use `font-variant-numeric: tabular-nums` for all amounts.
- Hero number: 46px / 800. Section headings: 16px / 800. Body: 14–15px. Captions: 12–13px.

### Shape and touch

- **Corners:** cards 20–24px, small tiles 14px, buttons and pills 999px.
- **Touch targets:** at least 44px high; tab items 48px.
- **Accessibility:** a visible `:focus-visible` outline (2px navy), and decorative icons `aria-hidden`.

### Logo

A drawstring money pouch with a ruffled top, a light tie and a coin bearing a "T", with soft shading (a lit gradient, a shadow along the right and bottom, a faint highlight; redrawn 2026-12-02 from Łukasz's refreshed logo, in our palette: navy pouch, `--bar-muted` tie and coin ring, `--tint` T). The source files are in `brand/`:
- `trzosik-mark.svg`: navy pouch for light backgrounds.
- `trzosik-mark-bold.svg`: the same with thicker coin strokes, for small sizes (header, favicon).
- `trzosik-app-icon.svg`: light blue pouch with a navy "T" coin on a full-bleed navy square, used for the PWA icons and `apple-touch-icon` (PNGs rendered from it).
- `trzosik-lockup.svg`: the mark plus "trzosik" in Nunito 800, already converted to outlines, with the dot of the "i" in `--accent` pink.
- `trzosik-wordmark.svg`: just "trzosik" (Nunito 800, outlined, pink "i" dot), used inline in the header.

Mark (viewBox `0 0 240 250`, bold variant) for inline use; give the gradient and clip ids a unique prefix per page:

```svg
<svg viewBox="0 0 240 250" aria-hidden="true">
  <defs>
    <linearGradient id="tz-body-r" x1="0" y1="0" x2="1" y2="0.3"><stop offset="0" stop-color="#123F73"/><stop offset="1" stop-color="#051F3F"/></linearGradient>
    <linearGradient id="tz-body-b" x1="0.2" y1="0" x2="0.5" y2="1"><stop offset="0" stop-color="#11427A"/><stop offset="1" stop-color="#072D59"/></linearGradient>
    <linearGradient id="tz-body-t" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#B5D2EA"/><stop offset="1" stop-color="#7EA5C8"/></linearGradient>
    <radialGradient id="tz-body-h"><stop offset="0" stop-color="#FFFFFF" stop-opacity="0.16"/><stop offset="1" stop-color="#FFFFFF" stop-opacity="0"/></radialGradient>
    <clipPath id="tz-body-cb"><path d="M94 80C58 94 22 128 22 172C22 214 62 238 120 238C178 238 218 214 218 172C218 128 182 94 146 80Z"/></clipPath>
    <clipPath id="tz-body-cr"><path d="M88 74C84 60 70 46 58 34C51 26 57 17 68 19C86 22 98 40 116 46C132 46 140 26 154 16C168 9 186 13 184 25C182 37 168 52 152 74Z"/></clipPath>
  </defs>
  <path fill="#2A5A8C" d="M86 66C82 50 74 34 76 24C98 32 140 30 162 16C168 30 160 50 154 66Z"/>
  <path fill="url(#tz-body-r)" d="M88 74C84 60 70 46 58 34C51 26 57 17 68 19C86 22 98 40 116 46C132 46 140 26 154 16C168 9 186 13 184 25C182 37 168 52 152 74Z"/>
  <g clip-path="url(#tz-body-cr)"><path fill="#051F3F" opacity="0.55" d="M134 80C138 56 146 34 168 10L200 10L200 80Z"/></g>
  <path fill="#03162D" d="M94 80C58 94 22 128 22 172C22 214 62 238 120 238C178 238 218 214 218 172C218 128 182 94 146 80Z"/>
  <g clip-path="url(#tz-body-cb)">
    <ellipse cx="108" cy="150" rx="104" ry="80" fill="url(#tz-body-b)"/>
    <ellipse cx="68" cy="130" rx="26" ry="44" transform="rotate(35 68 130)" fill="url(#tz-body-h)"/>
  </g>
  <rect x="80" y="68" width="80" height="16" rx="8" fill="url(#tz-body-t)"/>
  <circle cx="120" cy="164" r="43" fill="#03162D" opacity="0.45"/><circle cx="120" cy="164" r="47" fill="none" stroke="#8FB3D1" stroke-width="11"/>
  <path fill="none" stroke="#DBF2FC" stroke-linecap="round" stroke-width="13" d="M100 144H140M120 144V186"/>
</svg>
```

In the header: the mark at 30px plus the wordmark sized as Nunito 800 at 21px with letter-spacing −0.5px (64 × 15.6px). The pink dot on the "i" is part of the brand (Łukasz liked it, 2026-12-02).

### Name

- **Trzosik** is the working name. A *trzos* is an old Polish money pouch worn on the belt.
- It always appears with the tagline "Trzosik – pilnuje Waszej kasy".
- The final market name is decided before opening to other families. The fallback is **Sakiewka**.

---

## 12. Build order

Each milestone should be usable on the phone before the next one starts.

1. **Skeleton:**
   - Spring Boot + Angular PWA, Docker Compose and Flyway.
   - Login with 2FA (own `auth` module).
   - Running on the Hetzner server behind Tailscale (sidecar), with CI and auto-deploy on merge.
   - "Add to Home Screen" works on iPhone.
2. **Millennium CSV import** with a hand-written mapping. Includes:
   - preview and confirm;
   - dedup;
   - file deletion;
   - tests for the shifted salary rows and the two-account file.
3. **Spending screen:** the first usable version (§4.1).
4. **Household:**
   - PKO BP PDF and Pekao import;
   - owner tags;
   - internal transfer detection and rules (§6).
5. **Subscriptions and instalments:**
   - detection plus confirmation;
   - yearly section;
   - mortgage;
   - .ics calendar events;
   - web push reminders.
6. **Savings:**
   - month-end balances and the real rate;
   - the cushion;
   - promo alerts;
   - the weekly offers check (hand-written parsers per bank) with sanity checks.

---

## 13. Open questions

- Final market name: Trzosik or Sakiewka? (Decide before opening to others.)
- Domain?
- Off-site backup target: Backblaze B2 (EU) or another provider outside Hetzner?
- Pekao export format: CSV or PDF?
- Bank data later: stay with CSV/PDF, or use an aggregator (Synci, Kontomatik, Salt Edge…)?
