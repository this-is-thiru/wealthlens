# WealthLens — deploy runbook

**What a database still needs, and how to check it.** One runbook for every module (W-176, D-379; CLAUDE.md §6). Rewritten by
W-430 (D-1041, D-1042) and cut by W-435 (D-1051) to what the next release needs: the environment, the pending steps and the
start checks. The steps for switched-off features and the recurring operations are in tag `docs-history-m5`
(`git show docs-history-m5:docs/taxplanning-build/post-deployment-runbook.md`, its §3 and §4). **Everything earlier** — the MongoDB era, the move to PostgreSQL, every retired one-time step and the
192 runs logged until 2026-11-28 — is in git tag `docs-history-m2`
(`git show docs-history-m2:docs/taxplanning-build/post-deployment-runbook.md`); older still, `docs-history-m1`. Closed plans and
D-rows cite that text's section numbers.

Each entry is keyed to the work item and decision that introduced it, and says when it runs and who runs it; the exact command,
with a read-only check before and after; whether a second run is safe; and the way back.

**The rule (R15, D-278, D-279, D-379, CLAUDE.md §6).** A change that needs a seed, a data correction, a startup outcome to check, a
flag or a precheck adds its entry here **in its own commit**, and its plan names it under "Post-deployment actions". A session
never runs any of it against a real database: it writes the command, the owner runs it, and the result goes into the run log.
**Every operation is idempotent (D-282)** — a second run, including after one that failed part-way, completes the work or changes
nothing — and **a one-time operation is removed after use** (a `BACKLOG.md` row, YouTrack parent **WL-28**, D-286).

**Every file a step saves is personal data, and is deleted (W-237f C3a):** a dump or a CSV taken as a step's way back is the
owner's own copy, which Act s.8(7)(a) reaches as it reaches the database. Delete it once its step's result is in the run log
and checked, or once the longest backup retention (§4.8 in tag `docs-history-m5`) has passed, whichever is first; the run-log line says so.

`$BASE` is the app's base URL, `$ADMIN_TOKEN` a `SUPER_USER` JWT and `$TOKEN` any user's JWT. Everything runs locally; nothing is
hosted. Dev, staging and prod run `m1.20` (PR #111, merge 1d07f937), at Flyway v26.

| § | What | When |
|---|---|---|
| 0 | Before a start: the environment, how to run SQL | every start |
| 1 | **Pending** | once per database, then the entry goes |
| 2 | What every start's log must show | every start |
| 3 | A shipped rate card changed: apply it to a seeded database | when a release changes a card |

---

## 0. Before a start
### 0.1 Environment · owner · **every start**

| # | Check | Why |
|---|---|---|
| 0.1.1 | `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` (W-427), `JWT_SECURITY_KEY`, `PRIVACY_CONTACT` are set | The app does not start without the JWT key, deliberately: a defaulted signing key is a forged-token vulnerability. Nor without the privacy contact (W-235, W-237a): who answers questions about the processing of personal data, returned in every erasure receipt (DPDP Rules, 2025 r.9). A build from W-428c needs no tax keys (D-1040); `m1.9` and earlier also need `TAX_DATA_KEY`, `TAX_DIGEST_KEY` |
| 0.1.2 | A `SUPER_USER` account exists | Seeding, publishing rate cards, the AMC cycle and every admin correction are `SUPER_USER`-only. Registration makes only `USER` accounts (W-255), so grant the role in that database: register through `POST /api/v1/public/auth/register`, then `PSQL -v email='<owner email>' <<< "UPDATE user_details SET roles = 'SUPER_USER' WHERE email = :'email' AND roles = 'USER';"` (§0.2), then sign in again (a token carries the role read at sign-in). A second run updates nothing. Way back: the same update with the two roles swapped |

### 0.2 Running SQL · owner · **every SQL step here**

Every SQL step runs `psql` from the `postgres:18` image, in a folder of your own, which a step's backup files are written to
(`/w` inside). One host per database (W-337h, D-936, D-980); each has one role used by you, Flyway and the app, over TLS.
Passwords are in your password manager only, never in the repo. The app works in schema `wealthlens` and never makes it (W-413,
D-989); from V25 (W-399, D-1190) each module's tables are in a schema named after the module, and `wealthlens` holds Flyway's
history only. `PSQL` puts `wealthlens` and the six module schemas on the search path, so a table name here finds its table
before V25 and after it (a schema not yet made is skipped); a step that must name one schema names it.

| Database | Host | Database, role | TLS |
|---|---|---|---|
| prod | Neon project `wealthlens`, branch `production`: `ep-holy-meadow-a1f4tyxx.ap-southeast-1.aws.neon.tech` | `neondb`, `neondb_owner` | `sslmode=require&channel_binding=require` |
| staging | Aiven project `aaaaaw`: `wealthlens-staging-aaaaaw.e.aivencloud.com:18042` | `defaultdb`, `avnadmin` | `sslmode=require` |
| dev | Aiven service `wealthlens-dev`: `wealthlens-dev-wealthlens-dev.d.aivencloud.com:13196` | `defaultdb`, `avnadmin` | `sslmode=require` |

```zsh
set -a; source ~/wealthlens-runs/<env>.env; set +a
PSQL() { docker run --rm -i -v "$PWD":/w -e PGPASSWORD="$DATABASE_PASSWORD" -e PGOPTIONS='-c search_path=wealthlens,auth,portfolio,brokercharges,corporate,shared,taxplanning' postgres:18 psql "host=<host> port=<port> dbname=<database> user=<role> sslmode=require" -v ON_ERROR_STOP=1 "$@"; }
```

`<env>` is `dev`, `staging` or `prod`; the host, port, database and role are the table's (prod: no `port=`, and
`channel_binding=require` added). `-v email='<email>'` reaches a query as `:'email'`; `-v id=…` likewise. A step's SQL goes in as
`<<< "…"` or `<<'EOF' … EOF` (`-c` does not substitute variables). `PSQL <<< "SHOW search_path;"` reads back the seven
schemas; if a host answers otherwise, name each table's schema by hand. Afterwards `unset DATABASE_PASSWORD JWT_SECURITY_KEY APP_PASSWORD`.

---

## 1. Pending — once per database, then the entry goes

§1.1 (W-428c: precheck, V14, the tax keys out), §1.4 (V16) and §1.5 (V17) ran on dev, staging and prod with `m1.10` and were
removed after use (run log below; their text is in git at `5200abaf`). §1.3's V15 ran with them; its aliases stay the owner's.
§1.2 (W-358d3, the Argon2id count a week after `m1.6.1`) was read on dev, staging and prod on 2026-11-29 and removed (run log;
its text is in git at `7b2ef658`).
§1.4 (W-385a), §1.6 (W-381a), §1.7 (W-386a) and §1.9 (W-385b), the read-only checks after `m1.12`, read 0 on dev, staging and prod
on 2026-11-29 and were removed (run log; their text is in git at `e5906a81`).
§1.8 (W-381b) read 0 refused on dev, staging and prod on 2026-11-29 (its second run; the first was spoiled by zsh) and was removed
(run log; its text is in git at `abe1c458`).
§1.10 (W-437b, V19) and §1.12 (W-385c, V21) ran on dev, staging and prod with `m1.13` on 2026-11-30 and were removed, as were §1.11's
start steps (V20); its facts stay the owner's (run log; the entries' text is in git at `0d6ef356`).
§1.13 (W-395c + W-398d, V22) ran on staging and prod with `m1.14` on 2026-12-01; dev, whose V22 came before the release, was
checked at v22 with 9 indexes by `m1.15`'s checks on 2026-12-02; the entry was removed (run log; its text is in git at `c1063419`).
§1.14 (W-373, V23) and §1.15 (W-214, V24) ran on dev, staging and prod with `m1.17` on 2026-12-03 — 0 insurance rows and 0 lots
with an execution time before, both gone after; the entries were removed (run log; their text is in git at `c252da38`).

§1.17 (W-399, V25) ran on dev, staging and prod with `m1.18` on 2026-12-03 — each dumped first, at v24 with 57 tables in
`wealthlens`, after at v25 with 3 / 8 / 3 / 9 / 7 / 26 in the module schemas and the history alone in `wealthlens` — and was
removed (run log; its text, with the way back, is in git at `6c770cc0`). §0.2's search path read back on all three hosts.

§1.18 (W-416c's precondition, D-1192) ran on staging on 2026-12-03: the test account's one V1 temporary backed up to
`~/wealthlens-runs/staging-temporary-693e80b96941753c15696441.csv` and deleted, `v1_temporaries` 1 → 0 (run log); removed. Its way back, kept here
since the entry was never committed: `PSQL <<< "\copy transactions FROM '/w/staging-temporary-693e80b96941753c15696441.csv' CSV HEADER"` on staging,
in `~/wealthlens-runs`.

§1.16 (W-416a, D-1187), the V1 count, read 0 / 0 for V1 on dev, staging and prod just before `m1.19` (W-416c) on 2026-12-03,
inside `deploy-m1.19.sh`, which would not start the app otherwise; removed (run log; its text is in git at `88982ae5`).

§1.19 (W-088i4, D-1209; V26 `property_kind` on `portfolio.trade_outcomes`) ran on dev, staging and prod with `m1.20` (PR #111, merge `1d07f937`) on 2026-12-04 via `deploy-m1.20.sh` — each dumped first, v25 → v26, `property_kind` 0 → 1 (`character varying`, `YES`), pool 3, sign-in 200 — and was removed (run log; its text is in git at `1d07f937`).

An item that needs something at the next start adds its entry here in its own commit; the entry goes once its run is logged
for dev, staging and prod.

### 1.20 W-088g6 (D-1212) — `stamp_duty_value` on `portfolio.trade_outcomes` (V27) · owner · **every database · once at the next start**

**Why.** `portfolio/V27__trade_outcome_stamp_duty_value.sql` adds the nullable column `stamp_duty_value DOUBLE PRECISION` to `portfolio.trade_outcomes`, so a property sale can keep the stamp duty value the tax side compares with its price (2025 s.78(1); 1961 s.50C(1)). Existing rows stay `NULL`: a property sale stored before V27 is computed on its price with an `ACTION_REQUIRED` notice, until its owner removes it and enters it again with the value. No data is written.

**Before the start (read-only, `PSQL`, §0.2):**
```sql
SELECT column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_schema = 'portfolio' AND table_name = 'trade_outcomes' AND column_name = 'stamp_duty_value';
```
Expect 0 rows.

**At the start (automatic, idempotent `ADD COLUMN IF NOT EXISTS`).** §2.3: the log shows `Successfully applied 1 migration … now at version v27`.

**After the start (read-only):** re-run the `information_schema.columns` query above — expect 1 row (`stamp_duty_value`, `double precision`, `YES`). Safe to re-run; way back: `ALTER TABLE portfolio.trade_outcomes DROP COLUMN IF EXISTS stamp_duty_value;`. Remove this entry once logged for dev, staging and prod.

### 1.21 W-088g7 (D-1213) — `improvements_json` on `portfolio.trade_outcomes` (V28) · owner · **every database · once at the next start**

**Why.** `portfolio/V28__trade_outcome_improvements.sql` adds the nullable column `improvements_json TEXT` to `portfolio.trade_outcomes`, so a property sale keeps the improvements (date and cost) the tax side deducts as a cost of improvement (2025 s.72(1)(b), s.90(1)(b); 1961 s.48(ii), s.55(1)(b)(2)). Existing rows stay `NULL` and read as no improvements (D-1213 C3a). No data is written.

**Before the start (read-only, `PSQL`, §0.2):**
```sql
SELECT column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_schema = 'portfolio' AND table_name = 'trade_outcomes' AND column_name = 'improvements_json';
```
Expect 0 rows.

**At the start (automatic, idempotent `ADD COLUMN IF NOT EXISTS`).** §2.3: the log shows `Successfully applied 1 migration … now at version v28` (or 2 migrations, to v28, where V27 is applied at the same start).

**After the start (read-only):** re-run the query above — expect 1 row (`improvements_json`, `text`, `YES`). Then, for each owner of a property sale stored before V28 that had improvements, remove the sale and enter it again with them (`DELETE /api/v1/me/portfolio/properties/sales/{id}`, then `POST /api/v1/me/portfolio/properties/sales`; W-225) — the owner's own call, not a database write. Safe to re-run; way back: `ALTER TABLE portfolio.trade_outcomes DROP COLUMN IF EXISTS improvements_json;`. Remove this entry once logged for dev, staging and prod.

### 1.22 W-088g8 (D-1214) — the valuation columns on `portfolio.trade_outcomes` (V29) · owner · **every database · once at the next start**

**Why.** `portfolio/V29__trade_outcome_valuation.sql` adds three nullable columns to `portfolio.trade_outcomes` —
`valuation_date DATE`, `valuation_fair_market_value` and `valuation_stamp_duty_value DOUBLE PRECISION` — so a property
sale keeps the fair market value its owner enters, which the tax side may take as the cost of a property held before
1-4-2001 (2025 s.90(9)(a), (10); 1961 s.55(2)(b)(i)). Existing rows stay `NULL` and read as no valuation: such a sale is
computed on its price, with a notice that the value may be taken (D-1214 C5a). No data is written.

**Before the start (read-only, `PSQL`, §0.2):**
```sql
SELECT column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_schema = 'portfolio' AND table_name = 'trade_outcomes' AND column_name LIKE 'valuation%'
ORDER BY column_name;
```
Expect 0 rows.

**At the start (automatic, idempotent `ADD COLUMN IF NOT EXISTS`).** §2.3: the log shows `Successfully applied 1 migration … now at version v29` (or more, to v29, where V27 and V28 are applied at the same start).

**After the start (read-only):** re-run the query above — expect 3 rows: `valuation_date` `date`, `valuation_fair_market_value` and `valuation_stamp_duty_value` `double precision`, each `YES`. An owner with a property sale held before 1-4-2001 who wants its value taken removes the sale and enters it again with the valuation (`DELETE /api/v1/me/portfolio/properties/sales/{id}`, then `POST /api/v1/me/portfolio/properties/sales`; W-225) — the owner's own call, not a database write. Safe to re-run; way back: `ALTER TABLE portfolio.trade_outcomes DROP COLUMN IF EXISTS valuation_date, DROP COLUMN IF EXISTS valuation_fair_market_value, DROP COLUMN IF EXISTS valuation_stamp_duty_value;`. Remove this entry once logged for dev, staging and prod.

### 1.23 W-088g6b (D-1215) — `agreement_json` on `portfolio.trade_outcomes` (V30) · owner · **every database · once at the next start**

**Why.** `portfolio/V30__trade_outcome_agreement.sql` adds one nullable column to `portfolio.trade_outcomes` —
`agreement_json TEXT` — so a property sale keeps the agreement its owner enters: its date, the stamp-duty value on that
date and each payment towards the price with its date and mode. The tax side may take that value in place of the one on
the registration (2025 s.78(1)(a); 1961 s.50C(1) first and second provisos). Existing rows stay `NULL` and read as no
agreement: such a sale is computed as today, on the registration's value. No data is written.

**Before the start (read-only, `PSQL`, §0.2):**
```sql
SELECT column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_schema = 'portfolio' AND table_name = 'trade_outcomes' AND column_name = 'agreement_json';
```
Expect 0 rows.

**At the start (automatic, idempotent `ADD COLUMN IF NOT EXISTS`).** §2.3: the log shows `Successfully applied 1 migration … now at version v30` (or more, to v30, where V27 – V29 are applied at the same start).

**After the start (read-only):** re-run the query above — expect 1 row: `agreement_json` `text` `YES`. An owner whose sale had an earlier agreement and wants its value taken removes the sale and enters it again with the agreement (`DELETE /api/v1/me/portfolio/properties/sales/{id}`, then `POST /api/v1/me/portfolio/properties/sales`; W-225) — the owner's own call, not a database write. Safe to re-run; way back: `ALTER TABLE portfolio.trade_outcomes DROP COLUMN IF EXISTS agreement_json;`. Remove this entry once logged for dev, staging and prod.

### 1.24 W-226 (D-1216) — `previous_owner_json` on `portfolio.trade_outcomes` (V31) · owner · **every database · once at the next start**

**Why.** `portfolio/V31__trade_outcome_previous_owner.sql` adds one nullable column to `portfolio.trade_outcomes` —
`previous_owner_json TEXT` — so a property sale received by gift, will or inheritance keeps its previous owner as
entered: the date they acquired it, their cost, their acquisition expenses and their improvements. The tax side takes
them in place of the seller's own (2025 s.73(1) Table Sl. 1; 1961 s.49(1)). Existing rows stay `NULL` and read as no
previous owner, their mode as stored (`PURCHASE`): such a sale is computed as today. No data is written.

**Before the start (read-only, `PSQL`, §0.2):**
```sql
SELECT column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_schema = 'portfolio' AND table_name = 'trade_outcomes' AND column_name = 'previous_owner_json';
```
Expect 0 rows.

**At the start (automatic, idempotent `ADD COLUMN IF NOT EXISTS`).** §2.3: the log shows `Successfully applied 1 migration … now at version v31` (or more, to v31, where V27 – V30 are applied at the same start).

**After the start (read-only):** re-run the query above — expect 1 row: `previous_owner_json` `text` `YES`. An owner who entered an inherited or gifted property as a purchase and wants the previous owner's facts taken removes the sale and enters it again with `acquisitionMode` and `previousOwner` (`DELETE /api/v1/me/portfolio/properties/sales/{id}`, then `POST /api/v1/me/portfolio/properties/sales`) — the owner's own call, not a database write. Safe to re-run; way back: `ALTER TABLE portfolio.trade_outcomes DROP COLUMN IF EXISTS previous_owner_json;`. Remove this entry once logged for dev, staging and prod.

### 1.25 W-453b (D-1219) — `taxed_on_receipt` on `portfolio.trade_outcomes` (V32) · owner · **every database · once at the next start**

**Why.** `portfolio/V32__trade_outcome_taxed_on_receipt.sql` adds one nullable column to `portfolio.trade_outcomes` —
`taxed_on_receipt DOUBLE PRECISION` — so a property sale keeps the amount taxed as its seller's income when they received
it, as entered: a gift from someone not a relative, or a purchase below its stamp-duty value. The tax side takes it, with
what was paid, as the cost of acquisition (2025 s.73(1) Table Sl. 17; 1961 s.49(4)). Existing rows stay `NULL` and read
as none taxed: such a sale is computed as today. No data is written.

**Before the start (read-only, `PSQL`, §0.2):**
```sql
SELECT column_name, data_type, is_nullable
FROM information_schema.columns
WHERE table_schema = 'portfolio' AND table_name = 'trade_outcomes' AND column_name = 'taxed_on_receipt';
```
Expect 0 rows.

**At the start (automatic, idempotent `ADD COLUMN IF NOT EXISTS`).** §2.3: the log shows `Successfully applied 1 migration … now at version v32` (or more, to v32, where V27 – V31 are applied at the same start).

**After the start (read-only):** re-run the query above — expect 1 row: `taxed_on_receipt` `double precision` `YES`. An owner whose stored sale had an amount taxed on receipt removes the sale and enters it again with `taxedOnReceiptRupees` (`DELETE /api/v1/me/portfolio/properties/sales/{id}`, then `POST /api/v1/me/portfolio/properties/sales`) — the owner's own call, not a database write. Safe to re-run; way back: `ALTER TABLE portfolio.trade_outcomes DROP COLUMN IF EXISTS taxed_on_receipt;`. Remove this entry once logged for dev, staging and prod.

### 1.3 W-440b (D-1055, D-1056) — the instrument registry: V15 at the start, then the owner's aliases · owner · **every database · the start once; the aliases before the first broker import (W-440c), again for each new instrument**

**Why.** The release carrying W-440b applies `portfolio/V15__instrument_aliases.sql` at its first start: a new, empty table
`instrument_aliases`, nothing else changed. A broker import (W-440c) finds each row's instrument only through it, and refuses a
row whose ISIN, scrip code or symbol it lacks. Nothing is seeded (C15a): the list is your holdings, so it is posted from your own
files, never kept in the repo.

**At the start (automatic).** §2.3: the log shows `Successfully applied 1 migration … now at version v15`. Read-only check after
(`PSQL`, §0.2): `SELECT count(*) FROM instrument_aliases;` → `0`.

**Register (any time after the start; `$BASE`, `$ADMIN_TOKEN` as above).** One file `aliases.json` in a folder of your own, each
value copied from your broker file exactly as it is written (Fyers' `="…"` removed), the code the one your trades are stored under.
An ISIN names no broker; `SCRIP_CODE` and `BROKER_SYMBOL` name one of `ZERODHA`, `FYERS`, `UPSTOX`:

```zsh
curl -sS -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/portfolio/instrument-aliases?size=200"
curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' --data @aliases.json "$BASE/api/v1/admin/portfolio/instrument-aliases"
curl -sS -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/portfolio/instrument-aliases?size=200"
```

`aliases.json` is `{"aliases": [{"kind": "ISIN", "brokerName": null, "value": "<isin>", "stockCode": "<code>"}, …]}`. The first and last
calls only read: `page.totalElements` after = before + the POST's `created` count. **A second run is safe:** an alias already
naming the same code is listed under `skipped` and nothing is written. A refusal (400) writes nothing at all and names the value:
a value already naming another code, two codes for one value in the file, an ISIN not of its shape, a broker missing or extra, a
space around a value. Delete `aliases.json` once the run is logged (it lists your holdings).

**Way back.** Going to a release without W-440b leaves the table unused (Flyway does not undo V15; the older app ignores it).
To remove aliases posted by mistake, back up first, then delete by the time of the run (`PSQL`, §0.2):

```zsh
PSQL <<< "\copy (SELECT * FROM instrument_aliases) TO '/w/instrument-aliases-backup.csv' CSV HEADER"
PSQL -v since='<yyyy-mm-dd hh:mm:ss UTC of the run>' <<< "DELETE FROM instrument_aliases WHERE created_at >= :'since';"
```

### 1.5 W-437a (D-1073, D-1076) — funds' holdings shares: V18 at the start, then the owner's shares · owner · **every database · the start once; the shares before a draft holding a fund sale, again each tax year**

**Why.** The release carrying W-437a1 applies `portfolio/V18__instrument_fund_shares.sql` at its first start: a new, empty table
`instrument_fund_shares`, and the unused column `trade_outcomes.instrument_sub_class` dropped (nothing ever wrote it). From then a
capital-gains summary holding a fund sale is refused, naming the fund and tax year, until that fund's shares for that year are
registered (until W-437a2 lands, such a draft was refused anyway).

**Before the start (read-only, `PSQL`, §0.2):** `SELECT count(*) FROM trade_outcomes WHERE instrument_sub_class IS NOT NULL;` →
`0`. Above 0: stop and report it; do not start the release.

**At the start (automatic).** §2.3: `Successfully applied 1 migration … now at version v18`. After (read-only):
`SELECT count(*) FROM instrument_fund_shares;` → `0`.

**Register (any time after the start; `$BASE`, `$ADMIN_TOKEN` as above).** One file `fund-shares.json` in a folder of your own,
each fund's figures copied from its factsheet for the tax year, in basis points (65% is 6500), the stock code your trades are
stored under, a share the fund does not hold as 0:

```zsh
curl -sS -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/portfolio/instrument-fund-shares?size=200"
curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' --data @fund-shares.json "$BASE/api/v1/admin/portfolio/instrument-fund-shares"
curl -sS -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/portfolio/instrument-fund-shares?size=200"
```

`fund-shares.json` is `{"funds": [{"stockCode": "<code>", "taxYear": "2025-2026", "listedEquityBasisPoints": 0,
"debtAndMoneyMarketBasisPoints": 0, "exchangeTradedFundUnitsBasisPoints": 0, "exchangeTradedFundEquityBasisPoints": 0,
"debtFundUnitsBasisPoints": 0}, …]}`. The first and last calls only read: `page.totalElements` after = before + the POST's
`created` count. **A second run is safe:** a fund and year already holding the same shares is listed under `skipped`. A refusal
(400) writes nothing and names the fund: other shares already on file for that year, a year not written as `2025-2026`, a share
outside 0 – 10000, a field left out, a fund listed twice.

**Way back.** A release without W-437a leaves the table unused (Flyway does not undo V18) and has no column to read. To remove shares
posted by mistake, back up first, then delete by the time of the run (`PSQL`, §0.2):

```zsh
PSQL <<< "\copy (SELECT * FROM instrument_fund_shares) TO '/w/instrument-fund-shares-backup.csv' CSV HEADER"
PSQL -v since='<yyyy-mm-dd hh:mm:ss UTC of the run>' <<< "DELETE FROM instrument_fund_shares WHERE created_at >= :'since';"
```

### 1.11 W-437c (D-1088, D-1089) — bonds' facts: the owner's facts · owner · **every database · before a draft holding a bond sale, and for each new bond**

**Why.** V20 (`instrument_bond_facts`) ran with `m1.13` on dev, staging and prod (run log, 2026-11-30); none held a bond sale then.
A capital-gains summary holding a bond or debenture sale is refused, naming the bond, until its facts are registered — whether it
is listed in a recognised stock exchange in India, and whether it is a market-linked debenture. Read-only list of the bonds already
sold (`PSQL`, §0.2): `SELECT DISTINCT stock_code FROM trade_outcomes WHERE asset_type = 'BOND' ORDER BY stock_code;`

**Register (any time after the start; `$BASE`, `$ADMIN_TOKEN` as above).** One file `bond-facts.json` in a folder of your own,
each bond under the stock code its trades are stored under, `listed` true when it is listed on NSE or BSE, `marketLinked` true
for a market-linked debenture:

```zsh
curl -sS -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/portfolio/instrument-bond-facts?size=200"
curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' --data @bond-facts.json "$BASE/api/v1/admin/portfolio/instrument-bond-facts"
curl -sS -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/portfolio/instrument-bond-facts?size=200"
```

`bond-facts.json` is `{"bonds": [{"stockCode": "<code>", "listed": true, "marketLinked": false}, …]}`. The first and last calls
only read: `page.totalElements` after = before + the POST's `created` count. **A second run is safe:** a bond already holding the
same facts is listed under `skipped`. A refusal (400) writes nothing and names the bond: other facts already on file, a bond
listed twice, a field left out.

**Way back.** A release without W-437c leaves the table unused (Flyway does not undo V20). To remove facts posted by mistake,
back up first, then delete by the time of the run (`PSQL`, §0.2):

```zsh
PSQL <<< "\copy (SELECT * FROM instrument_bond_facts) TO '/w/instrument-bond-facts-backup.csv' CSV HEADER"
PSQL -v since='<yyyy-mm-dd hh:mm:ss UTC of the run>' <<< "DELETE FROM instrument_bond_facts WHERE created_at >= :'since';"
```

## 2. On every start — automatic; confirm in the log

| # | Item / decision | What happens at startup | Check | If it fails |
|---|---|---|---|---|
| 2.1 | **W-079a** (D-210), **W-088s** (D-268) | `TaxEngineConfig` compiles every year in `rulepacks/shipped-years.json` (**2025-26, 2026-27**) and verifies each against its lock (`rulepacks/<year>.lock.json`) | The app starts. There is no database step: the rule packs ship in the JAR | **The boot stops** with a lock mismatch. Nothing reaches a database. Deploy the previous build; never edit a lock in place |
| 2.2 | Charge engine (ADR-27) | `ChargeReadinessAuditor` counts the rate cards | Grep the log for `NO RATE CARDS`. Expected on a database never seeded (prod today) until the seed (`POST /api/v1/admin/charges/seed`; the full steps are §1B of `docs-history-m2`) runs; `Charges engine ready: N rate card(s)` otherwise | Seed before anyone trades (§1B of `docs-history-m2`) |
| 2.3 | Flyway (W-337b, D-963) | Applies any new script in `db/migration/<module>/` to schema `wealthlens`, then Hibernate checks the schema | The log names the version, `Current version of schema "wealthlens": <n>` or `Successfully applied … now at version v<n>` | **The start stops.** Read the error; a new script's precheck in §1 says what to look for |

---

## 3. On demand — a shipped rate card changed (W-221, D-1180)

**When.** A release carries a changed file under `backend/src/main/resources/data/charges/` (a corrected card, or a new generation,
which also edits the old card's `endDate`), on a database that was seeded before it. The commit that changes a card adds a §1 entry
naming its cards and pointing here. **Who:** the owner, with `$ADMIN_TOKEN` (§0.1.2). The seed never overwrites a stored
card; this applies one, by code.

1. **Read the drift** (read-only): `curl -s -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/charges/charge-schedules/drift"`.
   Expected: exactly the cards the §1 entry names. Anything else: stop and bring the output back.
2. **Back up each named card** (one file per card; `CODE` the card's code):

   ```zsh
   PSQL <<< "\copy (SELECT * FROM charge_schedules WHERE schedule_code = 'CODE') TO 'charge-schedule-CODE.csv' CSV HEADER"
   ```

   Expected: `COPY 1`. A rate card holds no personal data; still delete the file once the run log has the result.
3. **Apply.** For a new generation, apply the **old** card first (its file now carries the end date), then seed the new one
   (`POST /api/v1/admin/charges/seed`), so the two never overlap. For a correction, apply the card:

   ```zsh
   curl -s -X PUT -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/charges/charge-schedules/CODE/shipped"
   ```

   Expected: `differingFields` lists what the §1 entry says changed. A 400 naming two cards means the change would overlap a stored
   card: stop, nothing was written.
4. **Read the drift again**: expected `[]` for the applied cards.

**A second run is safe:** an applied card answers `"differingFields":[]` and writes nothing. **Trades already priced keep their
charges** (ADR-32). **Way back:** restore the stored row from its backup:

```zsh
PSQL <<'SQL'
CREATE TEMP TABLE restore_card (LIKE charge_schedules);
\copy restore_card FROM 'charge-schedule-CODE.csv' CSV HEADER
DELETE FROM charge_schedules WHERE schedule_code = 'CODE';
INSERT INTO charge_schedules SELECT * FROM restore_card;
SQL
```

then restart the app, or call any publish, so the resolver's cache forgets the applied card.

---

## Run log — one line per run, per database

Every run before 2026-11-28 15:00 IST is in tag `docs-history-m2` (192 rows) and `docs-history-m1` (406 rows).

| Date | Database | Step | Who | Result |
|---|---|---|---|---|
| 2026-11-28 | as reported | W-440a gap count: `transactions` rows keyed `upload:%` (D-1062) | owner | 0 on dev, staging and prod (owner: "yes 0 only") — no old upload key; the lookup removed |
| 2026-11-28 | dev, staging, prod | W-428c V14 found already applied before `m1.10` (read in `flyway_schema_history` at the §1.1 precheck) | owner | V14 `success` t on prod 08:07:02, staging 12:58:09, dev 13:36:32 UTC, by a build from `w-337` before the release; §1.1 step 2 was not run before it; cause not recorded |
| 2026-11-28 | dev | §1.1 steps 1–2 (W-428c): `dev-pre-w428c.dump`, precheck | owner | dump 118,390 B (at v14); date precheck not applicable (columns already `date`, `tax_profiles_pan_idx` and `tax_employers_tan_idx` present); `sealed_logins` 0 |
| 2026-11-28 | dev | start `m1.10` (4e6f03c1): V15 – V17 (§1.3 – §1.5), §2 | owner | V15 17:10:29, V16 17:10:30, V17 17:10:31 UTC, `success` t (read in `flyway_schema_history`); `Started` 17:10:37 UTC in 12.2 s; §2.2 line not captured |
| 2026-11-28 | dev | §1.1 step 4, §1.4, §1.5 checks after; owner's sign-in | owner | `date`, `date` (no `pan_digest`); `broker_import_starts` 0; `held_trades` 0; sign-in 200 |
| 2026-11-28 | dev | §1.1 step 5: tax keys out of `dev.env` | owner | `TAX_DATA_KEY` / `TAX_DIGEST_KEY` lines 0 (`grep -c TAX_` gave 1: `APP_TAX_JOBS_ENABLED`); `dev.env.pre-w428c` kept |
| 2026-11-28 | staging | §1.1 steps 1–2 (W-428c): `staging-pre-w428c.dump`, precheck | owner | dump 227,410 B (at v14); date precheck not applicable (columns already `date`); `sealed_logins` 0 |
| 2026-11-28 | staging | start `m1.10` (4e6f03c1): V15 – V17 (§1.3 – §1.5), §2 | owner | Flyway current 14, applied 3, now v17 at 17:15:29 UTC; `Started` 17:15:34 UTC in 11.9 s; §2.2 `Charges engine ready: 39 rate card(s)`, shadow-recording and authoritative true |
| 2026-11-28 | staging | §1.1 step 4, §1.4, §1.5 checks after; owner's sign-in | owner | V15 – V17 `success` t; `date`, `date` (no `pan_digest`); `broker_import_starts` 0; `held_trades` 0; sign-in 200 |
| 2026-11-28 | staging | §1.1 step 5: tax keys out of `staging.env` | owner | `TAX_DATA_KEY` / `TAX_DIGEST_KEY` lines 0; `staging.env.pre-w428c` kept |
| 2026-11-28 | prod | §1.1 steps 1–2 (W-428c): `prod-pre-w428c.dump`, precheck | owner | dump 223,398 B (at v14; the first paste stopped at a `quote>` prompt and did not run `pg_dump`, the second exited 0); date precheck not applicable (columns already `date`); `sealed_logins` 0 |
| 2026-11-28 | prod | start `m1.10` (4e6f03c1): V15 – V17 (§1.3 – §1.5), §2 | owner | Flyway current 14, applied 3, now v17 at 17:18:57 UTC; `Started` 17:19:03 UTC in 15.0 s; §2.2 `Charges engine ready: 39 rate card(s)`, shadow-recording and authoritative true |
| 2026-11-28 | prod | §1.1 step 4, §1.4, §1.5 checks after; owner's sign-in | owner | V15 – V17 `success` t; `date`, `date` (no `pan_digest`); `broker_import_starts` 0; `held_trades` 0; sign-in 200 |
| 2026-11-28 | prod | §1.1 step 5: tax keys out of `prod.env` | owner | `TAX_DATA_KEY` / `TAX_DIGEST_KEY` lines 0; `prod.env.pre-w428c` kept |
| 2026-11-29 | dev | start `m1.11` (PR #88, merge aa6b9880; no migration, no §1 step), §2 | owner | before: `flyway_schema_history` max version 17, all `success` t; Flyway current 17, "No migration necessary"; `Started` 01:59:48 UTC in 9.4 s; §2.2 `Charges engine ready: 40 rate card(s)`, shadow-recording and authoritative true |
| 2026-11-29 | staging | start `m1.11` (aa6b9880), §2 | owner | before: max version 17, all `success` t; Flyway current 17, "No migration necessary"; `Started` 02:00:55 UTC in 9.3 s; §2.2 `Charges engine ready: 39 rate card(s)`, shadow-recording and authoritative true |
| 2026-11-29 | prod | start `m1.11` (aa6b9880), §2 | owner | before: max version 17, all `success` t; Flyway current 17, "No migration necessary"; `Started` 02:01:43 UTC in 10.5 s; §2.2 `Charges engine ready: 39 rate card(s)`, shadow-recording and authoritative true |
| 2026-11-29 | dev | §1.2 (W-358d3, D-885): Argon2id count a week after `m1.6.1` | owner | `users` 1, `upgraded` 1, `bcrypt` 0 (sum matches); §1.2 removed |
| 2026-11-29 | staging | §1.2 (W-358d3, D-885): Argon2id count | owner | `users` 14, `upgraded` 1, `bcrypt` 13 (sum matches); `upgraded` was 1 on 2026-11-22 too, so no other account signed in or registered since; 13 keep BCrypt, which still signs in |
| 2026-11-29 | prod | §1.2 (W-358d3, D-885): Argon2id count | owner | `users` 12, `upgraded` 1, `bcrypt` 11 (sum matches); `upgraded` was 1 on 2026-11-22 too, so no other account signed in or registered since; 11 keep BCrypt |
| 2026-11-29 | dev | before `m1.12`: read-only flyway and §1.5 precheck | owner | `flyway_schema_history` max version 17, failed 0; `trade_outcomes.instrument_sub_class` non-null 0 |
| 2026-11-29 | staging | before `m1.12`: read-only flyway and §1.5 precheck | owner | max version 17, failed 0; `instrument_sub_class` non-null 0 |
| 2026-11-29 | prod | before `m1.12`: read-only flyway and §1.5 precheck | owner | max version 17, failed 0; `instrument_sub_class` non-null 0 |
| 2026-11-29 | dev | start `m1.12` (PR #89, merge 91066eb7): V18 (§1.5), §2; check after; owner's sign-in | owner | max version 18, V18 `success` t; `instrument_fund_shares` 0; column `trade_outcomes.instrument_sub_class` gone; sign-in 200 (start-log lines not kept) |
| 2026-11-29 | staging | start `m1.12` (91066eb7): V18 (§1.5), §2; check after; owner's sign-in | owner | max version 18, V18 `success` t; `instrument_fund_shares` 0; column gone; sign-in 200 (start-log lines not kept) |
| 2026-11-29 | prod | start `m1.12` (91066eb7): V18 (§1.5), §2; check after; owner's sign-in | owner | max version 18, V18 `success` t; `instrument_fund_shares` 0; column gone; sign-in 200 (start-log lines not kept) |
| 2026-11-29 | dev | after `m1.12`: §1.4, §1.6, §1.7, §1.9 (read-only) | owner | §1.4 `redriven` 0, `buys_of_another_user` 0, `sells_of_another_user` 0; §1.6 `ex_before_record` 0, `no_ex_date` 0; §1.7 `lots_sold_in_pieces` 0, `lots_by_code_over_paid` 0; §1.9 `rows_across_segments` 0, `users_reached` 0; entries removed |
| 2026-11-29 | staging | after `m1.12`: §1.4, §1.6, §1.7, §1.9 (read-only) | owner | §1.4 `redriven` 0, `buys_of_another_user` 0, `sells_of_another_user` 0; §1.6 `ex_before_record` 0, `no_ex_date` 0; §1.7 `lots_sold_in_pieces` 0, `lots_by_code_over_paid` 0; §1.9 `rows_across_segments` 0, `users_reached` 0; entries removed |
| 2026-11-29 | prod | after `m1.12`: §1.4, §1.6, §1.7, §1.9 (read-only) | owner | §1.4 `redriven` 0, `buys_of_another_user` 0, `sells_of_another_user` 0; §1.6 `ex_before_record` 0, `no_ex_date` 0; §1.7 `lots_sold_in_pieces` 0, `lots_by_code_over_paid` 0; §1.9 `rows_across_segments` 0, `users_reached` 0; entries removed |
| 2026-11-29 | dev | after `m1.12`: §1.8 (read-only), first run | owner | **not valid**: zsh history expansion turned `!~` into `~`, so `bonus_ratio_refused` counted valid ratios (0); `demerger_price_ratio_refused` 0 (no `!`, valid). Query rewritten with `NOT (… ~ …)`; rerun pending |
| 2026-11-29 | staging | after `m1.12`: §1.8 (read-only), first run | owner | **not valid**: zsh history expansion turned `!~` into `~`, so `bonus_ratio_refused` counted valid ratios (4); `demerger_price_ratio_refused` 0 (no `!`, valid). Query rewritten with `NOT (… ~ …)`; rerun pending |
| 2026-11-29 | prod | after `m1.12`: §1.8 (read-only), first run | owner | **not valid**: zsh history expansion turned `!~` into `~`, so `bonus_ratio_refused` counted valid ratios (4); `demerger_price_ratio_refused` 0 (no `!`, valid). Query rewritten with `NOT (… ~ …)`; rerun pending |
| 2026-11-29 | dev | after `m1.12`: §1.8 (read-only), rerun with `NOT (… ~ …)` | owner | `bonus_ratio_refused` 0 of `bonuses` 0; `demerger_price_ratio_refused` 0; entry removed |
| 2026-11-29 | staging | after `m1.12`: §1.8 (read-only), rerun with `NOT (… ~ …)` | owner | `bonus_ratio_refused` 0 of `bonuses` 4; `demerger_price_ratio_refused` 0; entry removed |
| 2026-11-29 | prod | after `m1.12`: §1.8 (read-only), rerun with `NOT (… ~ …)` | owner | `bonus_ratio_refused` 0 of `bonuses` 4; `demerger_price_ratio_refused` 0; entry removed |
| 2026-11-30 | dev | `m1.13`: §1.10 – §1.12 (V19 – V21), `deploy-m1.13.sh` | owner | v18 → v21 (3 migrations); before: `maturity_date` column 0, `instrument_bond_facts` 0, gold-bond redemptions since 2026-04-01 0, bonds sold none; after: column 1, filled 0, bond facts 0, index on `(email, idempotency_key)`; sign-in 200; rate cards 40; RESULT OK; §1.10, §1.12 and §1.11's start steps removed |
| 2026-11-30 | staging | `m1.13`: §1.10 – §1.12 (V19 – V21), `deploy-m1.13.sh` | owner | v18 → v21 (3 migrations); before: `maturity_date` column 0, `instrument_bond_facts` 0, gold-bond redemptions since 2026-04-01 0, bonds sold none; after: column 1, filled 0, bond facts 0, index on `(email, idempotency_key)`; sign-in 200; rate cards 39; RESULT OK; §1.10, §1.12 and §1.11's start steps removed |
| 2026-11-30 | prod | `m1.13`: §1.10 – §1.12 (V19 – V21), `deploy-m1.13.sh` | owner | v18 → v21 (3 migrations); before: `maturity_date` column 0, `instrument_bond_facts` 0, gold-bond redemptions since 2026-04-01 0, bonds sold none; after: column 1, filled 0, bond facts 0, index on `(email, idempotency_key)`; sign-in 200; rate cards 39; RESULT OK; §1.10, §1.12 and §1.11's start steps removed |
| 2026-12-01 | dev | start `m1.14` (24f005f4): §1.13 precheck | owner | STOP before any start: schema already v22, failed 0, tax indexes 9 (expected v21 and 3) — V22 applied to dev before the release by an earlier build; nothing started |
| 2026-12-01 | staging | start `m1.14` (24f005f4): §1.13 (V22), §2 | owner | before v21, failed 0, tax indexes 3; Flyway current 21, applied 1, now v22 at 16:08:44 UTC; §2.2 `Charges engine ready: 39 rate card(s)`; after v22, tax indexes 9 (V22's six by name 6), sign-in 200 — OK |
| 2026-12-01 | prod | start `m1.14` (24f005f4): §1.13 (V22), §2 | owner | before v21, failed 0, tax indexes 3; Flyway current 21, applied 1, now v22 at 16:10:01 UTC; §2.2 `Charges engine ready: 39 rate card(s)`; after v22, tax indexes 9 (V22's six by name 6), sign-in 200 — OK |
| 2026-12-01 | dev | start `m1.14` (24f005f4), `v22-already-applied`: §2 | owner | before v22, failed 0, tax indexes 9; V22 was applied 2026-11-30 13:09:24 by avnadmin (`taxplanning/V22__tax_erasure_and_access_log_indexes.sql`, checksum 99515106) — before the release; Flyway current 22, no migration; §2.2 `Charges engine ready: 40 rate card(s)`; `Started` in 12.3 s; the after-checks' `psql` refused: "remaining connection slots are reserved for roles with the SUPERUSER attribute"; the app stopped cleanly — after-checks and sign-in not done |
| 2026-12-02 | dev | start `m1.15` (c1063419, W-449), `deploy-m1.15.sh`: §1.13 check, §2 | owner | before v22, failed 0, tax indexes 9, other JDBC clients none; Flyway current 22, no migration; §2.2 `Charges engine ready: 40 rate card(s)`; after v22, the app's connections from this machine 3, sign-in 200 — OK; §1.13 removed |
| 2026-12-02 | staging | start `m1.15` (c1063419, W-449), `deploy-m1.15.sh`, §2 | owner | before v22, failed 0, tax indexes 9, other JDBC clients none; Flyway current 22, no migration; §2.2 `Charges engine ready: 39 rate card(s)`; after v22, the app's connections from this machine 3, sign-in 200 — OK |
| 2026-12-02 | prod | start `m1.15` (c1063419, W-449), `deploy-m1.15.sh`, §2 | owner | before v22, failed 0, tax indexes 9, other JDBC clients none; Flyway current 22, no migration; §2.2 `Charges engine ready: 39 rate card(s)`; after v22, sign-in 200; the app's connections from this machine 0 (expected 3) — RESULT CHECK, explained by the next row |
| 2026-12-02 | prod | `m1.15` pool check, `diag-m1.15-prod-pool.sh` (read-only, app started and stopped) | owner | the check session at 10.9.6.231; with the app up, `PostgreSQL JDBC Driver` connections 3 (idle; 1 from 10.9.39.242, 2 from 10.9.52.216), before the start none — Neon's proxy gives each connection its own address, so the deploy script's `client_addr = inet_client_addr()` match counted 0; the pool of three holds on prod — OK |
| 2026-12-02 | dev | W-382 (5) count (D-1100 Q3a), `check-w382-provisional.sh` (read-only) | owner | `user_charges` by resolution: no rows; `PROVISIONAL` 0, users 0 — `PROVISIONAL` removed by W-382f (D-1153) |
| 2026-12-02 | staging | W-382 (5) count (D-1100 Q3a), `check-w382-provisional.sh` (read-only) | owner | `user_charges` by resolution: no rows; `PROVISIONAL` 0, users 0 — `PROVISIONAL` removed by W-382f (D-1153) |
| 2026-12-02 | prod | W-382 (5) count (D-1100 Q3a), `check-w382-provisional.sh` (read-only) | owner | `user_charges` by resolution: no rows; `PROVISIONAL` 0, users 0 — `PROVISIONAL` removed by W-382f (D-1153) |
| 2026-12-02 | dev | W-450 count, `check-w450-trades.sh` (read-only) | owner | on PostgreSQL since 2026-11-27 05:10 UTC; 0 transactions; none created since; `user_charges`, lines, amounts 0 — expected, W-450 closed by record (D-1155) |
| 2026-12-02 | staging | W-450 count, `check-w450-trades.sh` (read-only) | owner | on PostgreSQL since 2026-11-28 01:19 UTC; 660 transactions, last created 2026-10-18 18:54; none created since; `user_charges`, lines, amounts 0 — expected, W-450 closed by record (D-1155) |
| 2026-12-02 | prod | W-450 count, `check-w450-trades.sh` (read-only) | owner | on PostgreSQL since 2026-11-28 02:41 UTC; 788 transactions, last created 2026-05-03 10:12; none created since; `user_charges`, lines, amounts 0 — expected, W-450 closed by record (D-1155) |
| 2026-12-02 | dev | start `m1.16` (7f78cf08, W-372 … W-382f), `deploy-m1.16.sh`: §2 | owner | before v22, failed 0, tax indexes 9, other JDBC clients none; Flyway current 22, no migration (16:53:03 UTC); §2.2 `Charges engine ready: 40 rate card(s)`; after v22, JDBC connections opened by the start 3 (0 before, 3 after — counted as the rise, so Neon's proxy addresses no longer hide them), sign-in 200 — OK |
| 2026-12-02 | staging | start `m1.16` (7f78cf08, W-372 … W-382f), `deploy-m1.16.sh`: §2 | owner | before v22, failed 0, tax indexes 9, other JDBC clients none; Flyway current 22, no migration (16:55:24 UTC); §2.2 `Charges engine ready: 39 rate card(s)`; after v22, JDBC connections opened by the start 3 (0 before, 3 after — counted as the rise, so Neon's proxy addresses no longer hide them), sign-in 200 — OK |
| 2026-12-02 | prod | start `m1.16` (7f78cf08, W-372 … W-382f), `deploy-m1.16.sh`: §2 | owner | before v22, failed 0, tax indexes 9, other JDBC clients none; Flyway current 22, no migration (16:56:40 UTC); §2.2 `Charges engine ready: 39 rate card(s)`; after v22, JDBC connections opened by the start 3 (0 before, 3 after — counted as the rise, so Neon's proxy addresses no longer hide them), sign-in 200 — OK |
| 2026-12-03 | dev | start `m1.17` (c252da38): §1.14 (V23), §1.15 (V24), §2 | owner | before v22, failed 0, tax indexes 9, insurance rows 0, lots with an execution time 0; Flyway current 22, applied 2, now v24; §2.2 `Charges engine ready: 40 rate card(s)`; after v24, 23 drop insurances t, 24 drop asset order execution time t, insurance tables 0, `assets.order_execution_time` 0, pool 3, sign-in 200 — OK |
| 2026-12-03 | staging | start `m1.17` (c252da38): §1.14 (V23), §1.15 (V24), §2 | owner | before v22, failed 0, tax indexes 9, insurance rows 0, lots with an execution time 0; Flyway current 22, applied 2, now v24; §2.2 `Charges engine ready: 39 rate card(s)`; after v24, 23 drop insurances t, 24 drop asset order execution time t, insurance tables 0, `assets.order_execution_time` 0, pool 3, sign-in 200 — OK |
| 2026-12-03 | prod | start `m1.17` (c252da38): §1.14 (V23), §1.15 (V24), §2 | owner | before v22, failed 0, tax indexes 9, insurance rows 0, lots with an execution time 0; Flyway current 22, applied 2, now v24; §2.2 `Charges engine ready: 39 rate card(s)`; after v24, 23 drop insurances t, 24 drop asset order execution time t, insurance tables 0, `assets.order_execution_time` 0, pool 3, sign-in 200 — OK |
| 2026-12-03 | dev | start `m1.18` (6c770cc0, PR #104): §1.17 (V25), §1.16, §2, `deploy-m1.18.sh` | owner | dump `dev-pre-w399.dump` 141514 B; before v24, failed 0, 57 tables in `wealthlens`, module schemas 0, may create t; search path through `PGOPTIONS` read back as the seven schemas; Flyway current 24, applied 1, now v25 (15:31:50 UTC); §2.2 `Charges engine ready: 40 rate card(s)`; after: 25 schema per module true, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; pool 3; sign-in 200 — OK. §1.16 v1_temporaries / v2_temporaries / v1_held_open / v2_held_open: 0 / 0 / 0 / 0 |
| 2026-12-03 | staging | start `m1.18` (6c770cc0, PR #104): §1.17 (V25), §1.16, §2, `deploy-m1.18.sh` | owner | dump `staging-pre-w399.dump` 236888 B; before v24, failed 0, 57 tables in `wealthlens`, module schemas 0, may create t; search path through `PGOPTIONS` read back as the seven schemas; Flyway current 24, applied 1, now v25 (15:35:48 UTC); §2.2 `Charges engine ready: 39 rate card(s)`; after: 25 schema per module true, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; pool 3; sign-in 200 — OK. §1.16 v1_temporaries / v2_temporaries / v1_held_open / v2_held_open: 1 / 0 / 0 / 0 |
| 2026-12-03 | prod | start `m1.18` (6c770cc0, PR #104): §1.17 (V25), §1.16, §2, `deploy-m1.18.sh` | owner | dump `prod-pre-w399.dump` 233538 B; before v24, failed 0, 57 tables in `wealthlens`, module schemas 0, may create t; search path through `PGOPTIONS` read back as the seven schemas; Flyway current 24, applied 1, now v25 (15:38:22 UTC); §2.2 `Charges engine ready: 39 rate card(s)`; after: 25 schema per module true, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; pool 3; sign-in 200 — OK. §1.16 v1_temporaries / v2_temporaries / v1_held_open / v2_held_open: 0 / 0 / 0 / 0 |
| 2026-12-03 | staging | §1.18 (W-416c precondition, D-1192): `delete-staging-temporary.sh` | owner | before: the temporary 1, referring rows 0, `v1_temporaries` 1; backup `staging-temporary-693e80b96941753c15696441.csv` 2 lines (COPY 1); deleted 1; after: none left with the id, `v1_temporaries` 0 — OK; §1.18 removed |
| 2026-12-03 | Atlas | W-337j4 (D-1016 C2a C3a, D-1195): the three Atlas clusters `dev`, `it-staging`, `Cluster0` terminated | owner | before: no env file in `~/wealthlens-runs` and nothing in the app's code or POMs names MongoDB; the owner reported the deletion done at about 16:18 UTC (the time of the report; no time sent); no final archive (C3a) — OK |
| 2026-12-03 | dev | start `m1.19` (88982ae5, PR #107; W-416c, no migration): §1.16, §2, `deploy-m1.19.sh` | owner | dump `dev-pre-m1.19.dump` 142753 B; before v25, failed 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; §1.16 v1_temporaries / v2_temporaries / v1_held_open / v2_held_open: 0 / 0 / 0 / 0; Flyway current 25 (16:49:33 UTC); §2.2 `Charges engine ready: 40 rate card(s)`; after: v25, same tables; pool 3; sign-in 200; `POST …/portfolio/transaction` (V1) 404; `…/transaction/v2` with an empty trade 400, transactions unchanged — OK; §1.16 removed |
| 2026-12-03 | staging | start `m1.19` (88982ae5, PR #107; W-416c, no migration): §1.16, §2, `deploy-m1.19.sh` | owner | dump `staging-pre-m1.19.dump` 238079 B; before v25, failed 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; §1.16 v1_temporaries / v2_temporaries / v1_held_open / v2_held_open: 0 / 0 / 0 / 0; Flyway current 25 (16:53:38 UTC); §2.2 `Charges engine ready: 39 rate card(s)`; after: v25, same tables; pool 3; sign-in 200; `POST …/portfolio/transaction` (V1) 404; `…/transaction/v2` with an empty trade 400, transactions unchanged — OK; §1.16 removed |
| 2026-12-03 | prod | start `m1.19` (88982ae5, PR #107; W-416c, no migration): §1.16, §2, `deploy-m1.19.sh` | owner | dump `prod-pre-m1.19.dump` 234800 B; before v25, failed 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; §1.16 v1_temporaries / v2_temporaries / v1_held_open / v2_held_open: 0 / 0 / 0 / 0; Flyway current 25 (16:56:08 UTC); §2.2 `Charges engine ready: 39 rate card(s)`; after: v25, same tables; pool 3; sign-in 200; `POST …/portfolio/transaction` (V1) 404; `…/transaction/v2` with an empty trade 400, transactions unchanged — OK; §1.16 removed |
| 2026-12-04 | dev | start `m1.20` (1d07f937, PR #111; W-088i4 V26): §1.19, §2, `deploy-m1.20.sh` | owner | dump `dev-pre-m1.20.dump` 143054 B; before v25, failed 0, `property_kind` 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; Flyway applied 1 → v26 (06:13:51 UTC, 0.058s); §2.2 `Charges engine ready: 40 rate card(s)`; after: v26, `26 trade outcome property kind true`, §1.19 `property_kind character varying YES`, same tables, pool 3, sign-in 200 — OK (script printed CHECK only because PG `boolean \|\| text` outputs `true` vs `t`); §1.19 removed |
| 2026-12-04 | staging | start `m1.20` (1d07f937, PR #111; W-088i4 V26): §1.19, §2, `deploy-m1.20.sh` | owner | dump `staging-pre-m1.20.dump` 238364 B; before v25, failed 0, `property_kind` 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; Flyway applied 1 → v26 (06:28:54 UTC, 0.046s); §2.2 `Charges engine ready: 39 rate card(s)`; after: v26, `26 trade outcome property kind true`, §1.19 `property_kind character varying YES`, same tables, pool 3, sign-in 200 — OK; §1.19 removed |
| 2026-12-04 | prod | start `m1.20` (1d07f937, PR #111; W-088i4 V26): §1.19, §2, `deploy-m1.20.sh` | owner | dump `prod-pre-m1.20.dump` 235095 B; before v25, failed 0, `property_kind` 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; Flyway applied 1 → v26 (06:35:05 UTC, 0.162s); §2.2 `Charges engine ready: 39 rate card(s)`; after: v26, `26 trade outcome property kind true`, §1.19 `property_kind character varying YES`, same tables, pool 3, sign-in 200 — OK; §1.19 removed |
