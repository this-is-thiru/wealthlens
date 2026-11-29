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
hosted. Dev, staging and prod run `m1.11` (PR #88, merge aa6b9880), at Flyway v17.

| § | What | When |
|---|---|---|
| 0 | Before a start: the environment, how to run SQL | every start |
| 1 | **Pending** | once per database, then the entry goes |
| 2 | What every start's log must show | every start |

---

## 0. Before a start
### 0.1 Environment · owner · **every start**

| # | Check | Why |
|---|---|---|
| 0.1.1 | `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` (W-427), `JWT_SECURITY_KEY`, `PRIVACY_CONTACT` are set | The app does not start without the JWT key, deliberately: a defaulted signing key is a forged-token vulnerability. Nor without the privacy contact (W-235, W-237a): who answers questions about the processing of personal data, returned in every erasure receipt (DPDP Rules, 2025 r.9). A build from W-428c needs no tax keys (D-1040); `m1.9` and earlier also need `TAX_DATA_KEY`, `TAX_DIGEST_KEY` |
| 0.1.2 | A `SUPER_USER` account exists | Seeding, publishing rate cards, the AMC cycle and every admin correction are `SUPER_USER`-only. Registration makes only `USER` accounts (W-255), so grant the role in that database: register through `POST /api/v1/public/auth/register`, then `PSQL -v email='<owner email>' <<< "UPDATE wealthlens.user_details SET roles = 'SUPER_USER' WHERE email = :'email' AND roles = 'USER';"` (§0.2), then sign in again (a token carries the role read at sign-in). A second run updates nothing. Way back: the same update with the two roles swapped |

### 0.2 Running SQL · owner · **every SQL step here**

Every SQL step runs `psql` from the `postgres:18` image, in a folder of your own, which a step's backup files are written to
(`/w` inside). One host per database (W-337h, D-936, D-980); each has one role used by you, Flyway and the app, over TLS.
Passwords are in your password manager only, never in the repo. The app works in schema `wealthlens` and never makes it (W-413,
D-989).

| Database | Host | Database, role | TLS |
|---|---|---|---|
| prod | Neon project `wealthlens`, branch `production`: `ep-holy-meadow-a1f4tyxx.ap-southeast-1.aws.neon.tech` | `neondb`, `neondb_owner` | `sslmode=require&channel_binding=require` |
| staging | Aiven project `aaaaaw`: `wealthlens-staging-aaaaaw.e.aivencloud.com:18042` | `defaultdb`, `avnadmin` | `sslmode=require` |
| dev | Aiven service `wealthlens-dev`: `wealthlens-dev-wealthlens-dev.d.aivencloud.com:13196` | `defaultdb`, `avnadmin` | `sslmode=require` |

```zsh
set -a; source ~/wealthlens-runs/<env>.env; set +a
PSQL() { docker run --rm -i -v "$PWD":/w -e PGPASSWORD="$DATABASE_PASSWORD" postgres:18 psql "host=<host> port=<port> dbname=<database> user=<role> sslmode=require" -v ON_ERROR_STOP=1 "$@"; }
```

`<env>` is `dev`, `staging` or `prod`; the host, port, database and role are the table's (prod: no `port=`, and
`channel_binding=require` added). `-v email='<email>'` reaches a query as `:'email'`; `-v id=…` likewise. A step's SQL goes in as
`<<< "…"` or `<<'EOF' … EOF` (`-c` does not substitute variables). Afterwards `unset DATABASE_PASSWORD JWT_SECURITY_KEY APP_PASSWORD`.

---

## 1. Pending — once per database, then the entry goes

§1.1 (W-428c: precheck, V14, the tax keys out), §1.4 (V16) and §1.5 (V17) ran on dev, staging and prod with `m1.10` and were
removed after use (run log below; their text is in git at `5200abaf`). §1.3's V15 ran with them; its aliases stay the owner's.
§1.2 (W-358d3, the Argon2id count a week after `m1.6.1`) was read on dev, staging and prod on 2026-11-29 and removed (run log;
its text is in git at `7b2ef658`).

An item that needs something at the next start adds its entry here in its own commit; the entry goes once its run is logged
for dev, staging and prod.

### 1.3 W-440b (D-1055, D-1056) — the instrument registry: V15 at the start, then the owner's aliases · owner · **every database · the start once; the aliases before the first broker import (W-440c), again for each new instrument**

**Why.** The release carrying W-440b applies `portfolio/V15__instrument_aliases.sql` at its first start: a new, empty table
`instrument_aliases`, nothing else changed. A broker import (W-440c) finds each row's instrument only through it, and refuses a
row whose ISIN, scrip code or symbol it lacks. Nothing is seeded (C15a): the list is your holdings, so it is posted from your own
files, never kept in the repo.

**At the start (automatic).** §2.3: the log shows `Successfully applied 1 migration … now at version v15`. Read-only check after
(`PSQL`, §0.2): `SELECT count(*) FROM wealthlens.instrument_aliases;` → `0`.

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
PSQL <<< "\copy (SELECT * FROM wealthlens.instrument_aliases) TO '/w/instrument-aliases-backup.csv' CSV HEADER"
PSQL -v since='<yyyy-mm-dd hh:mm:ss UTC of the run>' <<< "DELETE FROM wealthlens.instrument_aliases WHERE created_at >= :'since';"
```

### 1.4 W-385a (D-1070) — was a stored trade taken over through `tempTransactionId`? · owner · **read-only, once per database, any time after the release carrying W-385a**

**Why.** Until W-385a a trade body could name `tempTransactionId`, which became the saved row's id, so a buy naming another
user's transaction replaced it (run 2026-11-29 on a throwaway database). A row taken over that way is left in the first user's lot
under the second user's email. This counts such rows; it changes nothing.

**Read-only** (`PSQL`, §0.2, one query):

```zsh
PSQL <<< "SELECT (SELECT count(*) FROM wealthlens.transactions WHERE source_temp_transaction_id IS NOT NULL) AS redriven, (SELECT count(*) FROM wealthlens.assets a CROSS JOIN LATERAL json_array_elements_text(coalesce(a.buy_transaction_ids_json, '[]')::json) AS b(id) JOIN wealthlens.transactions t ON t.id = b.id WHERE t.email <> a.email) AS buys_of_another_user, (SELECT count(*) FROM wealthlens.assets a CROSS JOIN LATERAL json_array_elements_text(coalesce(a.sell_transaction_ids_json, '[]')::json) AS s(id) JOIN wealthlens.transactions t ON t.id = s.id WHERE t.email <> a.email) AS sells_of_another_user;"
```

**Expected:** `buys_of_another_user` 0, `sells_of_another_user` 0. `redriven` counts every redriven trade and is informational (a
caller who named their *own* trade's id leaves the same trace as a redrive and cannot be told apart). On the throwaway database the
check read 1 with the hole open and 0 with the fix. **Above 0:** stop and report the count; a repair is its own item, never done
blind. **A second run is safe** (it only reads). **Way back:** nothing to undo. The entry goes once its run is logged for dev,
staging and prod.

### 1.5 W-437a (D-1073, D-1076) — funds' holdings shares: V18 at the start, then the owner's shares · owner · **every database · the start once; the shares before a draft holding a fund sale, again each tax year**

**Why.** The release carrying W-437a1 applies `portfolio/V18__instrument_fund_shares.sql` at its first start: a new, empty table
`instrument_fund_shares`, and the unused column `trade_outcomes.instrument_sub_class` dropped (nothing ever wrote it). From then a
capital-gains summary holding a fund sale is refused, naming the fund and tax year, until that fund's shares for that year are
registered (until W-437a2 lands, such a draft was refused anyway).

**Before the start (read-only, `PSQL`, §0.2):** `SELECT count(*) FROM wealthlens.trade_outcomes WHERE instrument_sub_class IS NOT NULL;` →
`0`. Above 0: stop and report it; do not start the release.

**At the start (automatic).** §2.3: `Successfully applied 1 migration … now at version v18`. After (read-only):
`SELECT count(*) FROM wealthlens.instrument_fund_shares;` → `0`.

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
PSQL <<< "\copy (SELECT * FROM wealthlens.instrument_fund_shares) TO '/w/instrument-fund-shares-backup.csv' CSV HEADER"
PSQL -v since='<yyyy-mm-dd hh:mm:ss UTC of the run>' <<< "DELETE FROM wealthlens.instrument_fund_shares WHERE created_at >= :'since';"
```

---

### 1.6 W-381a (D-1078) — could a corporate action have been applied twice? · owner · **read-only, once per database, any time after the release carrying W-381a**

**Why.** Until W-381a a split, bonus or demerger whose ex-date was before its record date was applied again on every perform: the
guard row held the ex-date and the check read it against the record date (a 2:1 split performed twice left 400 shares, not 200). This
counts the stored actions that could have been reached; it changes nothing. W-381a reads the ex-date, so none may lack one.

**Read-only** (`PSQL`, §0.2, one query):

```zsh
PSQL <<< "SELECT (SELECT count(*) FROM wealthlens.corporate_action WHERE type IN ('BONUS', 'DEMERGER', 'STOCK_SPLIT') AND ex_date < record_date) AS ex_before_record, (SELECT count(*) FROM wealthlens.corporate_action WHERE type IN ('BONUS', 'DEMERGER', 'STOCK_SPLIT') AND ex_date IS NULL) AS no_ex_date;"
```

**Expected:** `no_ex_date` 0. `ex_before_record` 0 means no user's lots could have been reached. On the throwaway database the
check read 0 and 0 empty, then 1 and 1 with a split dated ex 2024-01-14 / record 2024-01-15, a bonus with both dates equal, a demerger
with no ex-date and a name change (not counted). **Above 0:** stop and report the counts; finding the users who performed such an action
twice and repairing their lots is its own item, never done blind. **A second run is safe** (it only reads). **Way back:** nothing to
undo. The entry goes once its run is logged for dev, staging and prod.

### 1.7 W-386a (D-1079) — did a lot sold in pieces hand the tax side its buy charges more than once? · owner · **read-only, once per database, any time after the release carrying W-386a**

**Why.** Until W-386a each V2 sale of part of a lot took a share of the buy's **whole** charge breakdown by code, so the codes stored in
`trade_outcomes.buy_charge_breakup_json` summed above what the buy paid (STT ₹3.00 sold singly recorded ₹5.50). The tax side reads
those codes. This counts the lots that could have been reached; it changes nothing.

**Read-only** (`PSQL`, §0.2, one query):

```zsh
PSQL <<< "SELECT count(*) FILTER (WHERE x.rows > 1 AND x.by_code > 0) AS lots_sold_in_pieces, count(*) FILTER (WHERE x.by_code > x.rupees + 0.01) AS lots_by_code_over_paid FROM (SELECT t.email, t.source_buy_lot_id, count(*) AS rows, sum(t.buy_broker_charges) AS rupees, sum((SELECT coalesce(sum(e.value::numeric), 0) FROM json_each_text(coalesce(t.buy_charge_breakup_json, '{}')::json) AS e)) AS by_code FROM wealthlens.trade_outcomes t WHERE t.source_buy_lot_id IS NOT NULL GROUP BY t.email, t.source_buy_lot_id) AS x;"
```

**Expected:** `lots_sold_in_pieces` 0 means no stored row was reached. `lots_by_code_over_paid` counts lots whose codes sum above their
rupee buy charges, which is the overstatement itself. A lot priced in shadow before W-442 can show there too. On the throwaway database:
0 and 0 empty; after a 3-share lot sold singly and a 2-share lot sold whole, 1 and 1 on the old code, 1 and 0 with W-386a. **Above 0:**
stop and report both counts. Correcting those rows is its own item (backup, a rewrite safe to run again), never done blind. **A second
run is safe** (it only reads). **Way back:** nothing to undo. The entry goes once its run is logged for dev, staging and prod.

### 1.8 W-381b (D-1080) — is a stored bonus or demerger one the new ratio checks would refuse? · owner · **read-only, once per database, any time after the release carrying W-381b**

**Why.** W-381b refuses at entry a bonus ratio that is not two whole numbers above nil and a demerger price ratio that is not two per cents
above nil adding up to 100. A row stored before is still read at perform without those checks: a malformed bonus ratio fails there in
Java's words, and a demerger price ratio not summing to 100 prices the lots wrongly. This counts such rows; it changes nothing.

**Read-only** (`PSQL`, §0.2, one query):

```zsh
PSQL <<< "SELECT count(*) FILTER (WHERE type = 'BONUS' AND (ratio IS NULL OR ratio !~ '^[1-9][0-9]{0,8}:[1-9][0-9]{0,8}$')) AS bonus_ratio_refused, count(*) FILTER (WHERE type = 'DEMERGER' AND CASE WHEN demerger_price_ratio ~ '^[0-9]{1,3}(\.[0-9]{1,2})?:[0-9]{1,3}(\.[0-9]{1,2})?$' THEN split_part(demerger_price_ratio, ':', 1)::numeric = 0 OR split_part(demerger_price_ratio, ':', 2)::numeric = 0 OR split_part(demerger_price_ratio, ':', 1)::numeric + split_part(demerger_price_ratio, ':', 2)::numeric <> 100 ELSE true END) AS demerger_price_ratio_refused FROM wealthlens.corporate_action;"
```

**Expected:** both 0. **Not yet run anywhere** (owner, 2026-11-29: no local runs), so the first run on dev is also the query's first test:
a SQL error there is reported, not worked around. **Above 0:** stop and report the counts and the rows (`id`, `stock_code`, `type`,
`record_date`, `ratio`, `demerger_price_ratio`); each is corrected through the admin update as its own item, never blind. **A second run is
safe** (it only reads). **Way back:** nothing to undo. The entry goes once its run is logged for dev, staging and prod.

### 1.9 W-385b (D-1081) — did a sale take lots of another segment? · owner · **read-only, once per database, any time after the release carrying W-385b**

**Why.** Until W-385b a sale took lots of any segment, so an intraday sale could consume delivery holdings (delivery 10 + intraday 5, an
intraday sale of 5 left delivery 5 and intraday 5). `trade_outcomes` records each row's buy and sell segment, so a crossing shows there.
This counts them; it changes nothing.

**Read-only** (`PSQL`, §0.2, one query):

```zsh
PSQL <<< "SELECT count(*) FILTER (WHERE buy_segment IS NOT NULL AND sell_segment IS NOT NULL AND buy_segment <> sell_segment) AS rows_across_segments, count(DISTINCT email) FILTER (WHERE buy_segment IS NOT NULL AND sell_segment IS NOT NULL AND buy_segment <> sell_segment) AS users_reached FROM wealthlens.trade_outcomes;"
```

**Expected:** both 0. A row whose `buy_segment` or `sell_segment` is null is not counted, so a crossing recorded without segments
cannot show here. **Not yet run anywhere** (owner, 2026-11-29: no local runs): a SQL error on dev is reported, not worked around.
**Above 0:** stop and report both counts. Repairing those users' lots and rows (through the existing rebuilds) is its own item, never
done blind. **A second run is safe** (it only reads). **Way back:** nothing to undo. The entry goes once its run is logged for dev,
staging and prod.

## 2. On every start — automatic; confirm in the log

| # | Item / decision | What happens at startup | Check | If it fails |
|---|---|---|---|---|
| 2.1 | **W-079a** (D-210), **W-088s** (D-268) | `TaxEngineConfig` compiles every year in `rulepacks/shipped-years.json` (**2025-26, 2026-27**) and verifies each against its lock (`rulepacks/<year>.lock.json`) | The app starts. There is no database step: the rule packs ship in the JAR | **The boot stops** with a lock mismatch. Nothing reaches a database. Deploy the previous build; never edit a lock in place |
| 2.2 | Charge engine (ADR-27) | `ChargeReadinessAuditor` counts the rate cards | Grep the log for `NO RATE CARDS`. Expected on a database never seeded (prod today) until the seed (`POST /api/v1/admin/charges/seed`; the full steps are §1B of `docs-history-m2`) runs; `Charges engine ready: N rate card(s)` otherwise | Seed before anyone trades (§1B of `docs-history-m2`) |
| 2.3 | Flyway (W-337b, D-963) | Applies any new script in `db/migration/<module>/` to schema `wealthlens`, then Hibernate checks the schema | The log names the version, `Current version of schema "wealthlens": <n>` or `Successfully applied … now at version v<n>` | **The start stops.** Read the error; a new script's precheck in §1 says what to look for |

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
