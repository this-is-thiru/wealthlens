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
hosted. Dev, staging and prod run `m1.22` (PR #113, merge 562a1efb), at Flyway v32.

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

§1.20 – §1.25 (W-088g6 V27 `stamp_duty_value`, W-088g7 V28 `improvements_json`, W-088g8 V29 the three `valuation_*` columns, W-088g6b V30 `agreement_json`, W-226 V31 `previous_owner_json`, W-453b V32 `taxed_on_receipt`, all on `portfolio.trade_outcomes`; D-1212 – D-1216, D-1219) ran on dev, staging and prod with `m1.21` (PR #112, merge `e38cf557`) on 2026-12-05 via `deploy-m1.21.sh` — each dumped first, v26 → v32, the eight columns 0 → 8 with the types the entries named, pool 3, sign-in 200 — and were removed (run log; their text is in git at `e38cf557`).

An item that needs something at the next start adds its entry here in its own commit; the entry goes once its run is logged
for dev, staging and prod.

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

### 1.26 W-466 (D-1256) — imported trades stored without their execution time: a read-only count · owner · **every database · once, before and after the release carrying W-466**

**Why.** Before W-466 a broker-import trade, and a held row answered "a different trade", was recorded through a copy of its
request that dropped the execution time, so `order_execution_time` is empty on every such trade (W-351a A-1). Nothing stored
holds the lost times — the import key is a SHA-256 fingerprint, the tradebook file is not kept, a released held row is
deleted — so they stay empty (D-1256 C2a). This count records how many there are; a trade imported after the release has
its time.

**Count** (`PSQL`, §0.2), before the release and again after it:

```zsh
PSQL <<< "SELECT status, count(*) FROM transactions WHERE idempotency_key LIKE 'broker-trade:%' AND order_execution_time IS NULL GROUP BY status;"
```

**Expected:** the same rows and counts before and after — the release changes no stored row. No rows at all is a database
with no broker import yet. The count is an upper bound: a client could send its own key starting `broker-trade:`.
**A second run is safe:** it only reads. **Way back:** none needed; a release without W-466 loses the time again for new
imports only.

### 1.27 W-501 (D-1268) — family members read in the order they were added: a read-only count · owner · **every database · once, after the release carrying W-501**

**Why.** Before W-501 a profile's family was read with no order, and a draft names a member by position in that list (health
payments, disabled-dependant support, specified-disease treatment). From the release both the list shown and the list the
engine reads are in the order members were added (`created_at`, then `id`). Only a profile with two or more members could have
had a position mean another person; this count says whether any exists.

**Count** (`PSQL`, §0.2), once after the release:

```zsh
PSQL <<< "SELECT count(*) AS profiles_with_two_or_more, count(*) FILTER (WHERE unstamped > 0) AS with_unstamped FROM (SELECT profile_id, count(*) FILTER (WHERE created_at IS NULL) AS unstamped FROM tax_family_members GROUP BY profile_id HAVING count(*) > 1) family;"
```

**Expected:** `0 | 0` — nothing to check. A non-zero first figure: for each such profile, open its drafts' health payments,
disabled-dependant support and specified-disease treatment and read the members they name against
`GET /api/v1/me/tax/profiles/{id}/family-members`, once. A non-zero second figure: members with no `created_at`, which now sort
after the rest. **A second run is safe:** it only reads. **Way back:** none needed; the release changes no stored row.

### 1.28 W-482 (D-1270) — bank account numbers stored unmasked: a read-only count · owner · **every database · once, after the release carrying W-482**

**Why.** Before W-482 a bank account's `maskedNumber` was stored as sent, so a full account number sent there was kept and
answered on every read. From the release a number is taken only masked: four or more `X`, `x` or `*`, then at most its last
four digits. A row stored earlier is not rewritten; this count says whether any holds a number the release would refuse.

**Count** (`PSQL`, §0.2), once after the release:

```zsh
PSQL <<< "SELECT count(*) AS accounts, count(*) FILTER (WHERE masked_number IS NOT NULL AND NOT masked_number ~ '^[Xx*]{4,}[0-9]{0,4}$') AS not_masked FROM tax_bank_accounts;"
```

**Expected:** `not_masked` is `0` — nothing to do. A non-zero figure: list them with
`PSQL <<< "SELECT id, profile_id FROM tax_bank_accounts WHERE masked_number IS NOT NULL AND NOT masked_number ~ '^[Xx*]{4,}[0-9]{0,4}$';"`
(ids only, never the number) and send each again masked with `PUT /api/v1/me/tax/profiles/{profileId}/bank-accounts/{id}`, as its
owner, then run the count again: `0`. **A second run is safe:** it only reads. **Way back:** none needed; the release changes no
stored row.

### 1.30 W-502a (D-1273), W-502b (D-1274) — account holders by id: a read-only count and precheck, then the owner merges and names holders · owner · **every database · steps 1–2 before, steps 3–4 right after, the release carrying W-502a and W-502b (it replaces W-485's §1.29, never deployed)**

**Why.** Until W-502a a trade, lot, held trade, import start, demat account and charge carried its holder as typed text, so "Self"
and "self" were two holders and a typo started a holding of its own. From the release each row names a holder of
`portfolio.account_holders` by id: V35 makes each login's own holder ("Self") and one holder per other name ignoring case and
spacing (spelt as it was most often written), points every row at it and rewrites the row's name to that spelling; V36 does the
same for `charge_accounts` and `user_charges`; V37 drops W-485's `tax_profiles.account_holder` (V34) and points the profile
holding the portfolio at the login's own holder. W-502b's V38 (portfolio) and V39 (brokercharges) then drop the seven tables'
`account_holder` text: a holder's name is kept only in `account_holders`, so a rename changes one row. A request names a holder only by `accountHolderId`; only a spreadsheet's
ACCOUNT HOLDER cell is matched by name, and a name no holder has refuses the sheet.

**Backup first:** V35 – V37 rewrite stored names and V38 – V39 drop them. The release's deploy script takes its dump (`<env>-pre-<tag>.dump`, as
`deploy-m1.22.sh` did) before the start; check it exists and is not empty before step 3.

**1. Count** (`PSQL`, §0.2), before the release — the spellings each login wrote, folded as V35 folds them (the email hashed,
no name printed):

```zsh
PSQL <<'EOF'
WITH written AS (
  SELECT email, account_holder FROM portfolio.assets
  UNION ALL SELECT email, account_holder FROM portfolio.transactions
  UNION ALL SELECT email, account_holder FROM portfolio.trade_outcomes
  UNION ALL SELECT email, account_holder FROM portfolio.held_trades
  UNION ALL SELECT email, account_holder FROM portfolio.broker_import_starts
  UNION ALL SELECT email, account_holder FROM brokercharges.charge_accounts
  UNION ALL SELECT email, account_holder FROM brokercharges.user_charges)
SELECT md5(email) AS account,
       count(DISTINCT account_holder) AS spellings,
       count(DISTINCT CASE WHEN coalesce(lower(btrim(regexp_replace(account_holder, '\s+', ' ', 'g'))), '') IN ('', 'self') THEN '' ELSE lower(btrim(regexp_replace(account_holder, '\s+', ' ', 'g'))) END) AS holders_after,
       count(*) AS rows
FROM written GROUP BY 1 ORDER BY 1;
EOF
```

**Expected:** one line per login; `holders_after` is the number of holders V35 will make for it, `spellings` how many ways they were
written. Note both per login for step 3.

**2. Precheck** (read-only), before the release — two import starts of one login and broker that become one holder would refuse
V35's unique index and stop the start:

```zsh
PSQL <<'EOF'
SELECT md5(email) AS account, broker_name, count(*) AS starts
FROM portfolio.broker_import_starts
GROUP BY email, broker_name, CASE WHEN coalesce(lower(btrim(regexp_replace(account_holder, '\s+', ' ', 'g'))), '') IN ('', 'self') THEN '' ELSE lower(btrim(regexp_replace(account_holder, '\s+', ' ', 'g'))) END
HAVING count(*) > 1;
EOF
```

**Expected:** `(0 rows)`. Any row: stop, do not start the release, and bring the output back.

**3. Check after** (read-only), right after the release:

```zsh
PSQL <<'EOF'
SELECT md5(email) AS account, count(*) FILTER (WHERE own) AS own, count(*) FILTER (WHERE NOT own) AS others
FROM portfolio.account_holders GROUP BY 1 ORDER BY 1;
SELECT table_schema || '.' || table_name AS "table", is_nullable FROM information_schema.columns
WHERE column_name = 'account_holder_id' ORDER BY 1;
SELECT table_schema || '.' || table_name AS still_holding_the_name FROM information_schema.columns
WHERE column_name = 'account_holder' ORDER BY 1;
EOF
```

**Expected:** per login `own` 1 and `others` = step 1's `holders_after` − 1 (a login with only a tax profile: own 1, others 0);
nine tables, `is_nullable` `NO` for the seven portfolio and brokercharges tables and `YES` for `taxplanning.tax_profiles` and
`portfolio.profit_and_loss` (V40, §1.31); `still_holding_the_name` `(0 rows)`. Whether every profile that held the portfolio now names the
own holder is §1.32 step 2: `holds_portfolio` is dropped by V41 in the same release, so it cannot be read here.

**4. Merge and name** (API, no SQL), as each account's owner: `GET /api/v1/me/portfolio/account-holders`. Two holders that are one
person (a typo V35 could not fold): `POST /api/v1/me/portfolio/account-holders/{id}/merge` with `{"intoId": "<the one kept>"}`.
Then every profile that is not the portfolio holder's: `PUT /api/v1/me/tax/profiles/{id}` with its whole body and
`"accountHolderId": "<its holder's id>"`. Check: the holder list shows each person once, and
`GET /api/v1/me/tax/profiles/{id}/capital-gains/<year>` lists only that holder's `SELF` sales.

**A second run is safe:** steps 1 – 3 only read; V35 – V39 run once (Flyway); a merge sent again answers 400 and changes nothing; a
profile `PUT` with the same body changes nothing. **Way back:** the previous build cannot write a trade into the new
NOT NULL columns, so going back is the dump taken before the start (a `pg_dump -Fc`, as the deploy script writes it), restored over
the database with the app stopped, then the previous build started. `CONN` is the deploy script's connection string for the
database; anything recorded after the start is lost:

```zsh
docker run --rm -v "$PWD":/w -e PGPASSWORD="$DATABASE_PASSWORD" postgres:18 pg_restore --clean --if-exists --no-owner -d "$CONN" /w/<env>-pre-<tag>.dump
```

A merge alone has no way back by route: register the holder again and move its trades by hand.

### 1.31 W-505a (D-1276) — profit and loss per holder: count, move the OUTSOURCED trades off the own holder, rebuild · owner · **every database · all steps right after the release carrying W-502a – W-505b, after §1.30**

**Why.** Until W-505a a login had one profit-and-loss row per year, with a sale filed by its account type: SELF in
`realised_profits_json`, anything else in `out_sourced_realised_profits_json`. From the release a row is one holder's year
(V40 adds `profit_and_loss.account_holder_id`; `pnl_user_year_idx` is unique per login, holder and year) and every trade folds
into its holder's row. A row written before has no holder and is replaced by the rebuild (step 3), which refiles the year per
holder from the stored sales (`trade_outcomes`) and charges (`user_charges`). V35 gave a trade naming no holder the login's own,
so another person's OUTSOURCED trades can sit on the own holder; step 2 moves them before the rebuild. Until step 3 runs, a year
from before the release reads empty.

**Backup first:** the release's dump (§1.30) covers this entry; step 2 and step 3 write stored rows.

**1. Count** (`PSQL`, §0.2, read-only), right after the release — the OUTSOURCED trades per login, holder kind and broker, and the
rows from before W-505a (the email hashed, no name printed):

```zsh
PSQL <<'EOF'
SELECT md5(t.email) AS account, h.own AS on_own_holder, t.broker_name, count(*) AS outsourced_trades
FROM portfolio.transactions t JOIN portfolio.account_holders h ON h.id = t.account_holder_id
WHERE t.account_type = 'OUTSOURCED' GROUP BY 1, 2, 3 ORDER BY 1, 2, 3;
SELECT md5(email) AS account, count(*) AS years_before_w505a FROM portfolio.profit_and_loss
WHERE account_holder_id IS NULL GROUP BY 1 ORDER BY 1;
EOF
```

**Expected:** a line with `on_own_holder` `t` is a login whose OUTSOURCED trades sit on its own holder: step 2 for it. Note
`years_before_w505a` per login for step 3.

**2. Move** (API, no SQL), as the account's owner, only for a login step 1 showed with `on_own_holder` `t`, and only when every
one of those trades is one person's (two people's trades mixed on the own holder: stop and bring step 1's output back). The
person's holder id from `GET /api/v1/me/portfolio/account-holders` (register them first with `POST
/api/v1/me/portfolio/account-holders` and `{"name": "<their name>"}` if absent), then:

```zsh
curl -sS -X POST -H "Authorization: Bearer $USER_TOKEN" "$BASE/api/v1/me/portfolio/account-holders/<holder id>/outsourced-from-own"
```

**Expected:** `{"lots": …, "transactions": …, "tradeOutcomes": …}`, `transactions` equal to step 1's `outsourced_trades` summed
over that login's `t` lines; sent again, all three `0`. Their recorded charges move with them.

**3. Rebuild** (API, `SUPER_USER`), for every login step 1 listed under `years_before_w505a` and every login moved in step 2 — a
dry run first, then the run:

```zsh
curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/portfolio/users/<email>/profit-and-loss/by-holder?dryRun=true"
curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/portfolio/users/<email>/profit-and-loss/by-holder?dryRun=false"
```

**Expected:** the dry run `"written": false`, `"differences": []`, `legacyRows` equal to step 1's count; the run `"written": true`.
Any difference (a year whose stored figure the stored sales and charges do not reproduce to the paisa): the run answers 400,
changes nothing; stop and bring the dry run's output back.

**4. Check after** (read-only):

```zsh
PSQL <<'EOF'
SELECT count(*) AS rows_without_a_holder FROM portfolio.profit_and_loss WHERE account_holder_id IS NULL;
SELECT count(*) AS outsourced_on_own FROM portfolio.transactions t JOIN portfolio.account_holders h ON h.id = t.account_holder_id
WHERE t.account_type = 'OUTSOURCED' AND h.own;
EOF
```

**Expected:** `rows_without_a_holder` 0; `outsourced_on_own` 0 (or only a login whose step 2 was stopped).

**A second run is safe:** steps 1 and 4 only read; step 2 sent again moves nothing; step 3 run again finds the rows already agree and
answers `"written": false`. **Way back:** the dump restored as §1.30 gives. Once this entry is logged for every database, W-507
(WL-52) removes the two routes, `account_type` and `out_sourced_realised_profits_json`, and this entry with them.

### 1.32 W-505b, W-506 (D-1277) — the account type goes: read-only counts before and after · owner · **every database · step 1 before, step 2 right after, the release carrying W-502a – W-505b**

**Why.** From the release a trade is its holder's and nothing else: the account type leaves every request, upload, import and
answer, and a profile is taxed on every trade of the holder it names (`holds_portfolio` dropped by V41; V37, in the same
release, names the own holder on every profile that held the portfolio). An upload or import row is known again by a key without
the type, an import's by its holder's id; a row recorded before is still known by the key it was stored under then (W-505b C2a),
except an import made before W-502a under a holder spelling V35 changed. Step 1 shows whether any such import exists.
`account_type` itself stays for §1.31's move until W-507.

**Backup first:** none of its own — both steps only read; the release's dump (§1.30) covers V41.

**1. Before** (`PSQL`, §0.2, read-only), on the database before the release — the imported rows per login (W-505b C2a's gap is
among them) and the profiles holding the portfolio (the email hashed, no name printed):

```zsh
PSQL <<'EOF'
SELECT md5(email) AS account, count(*) AS imported_rows FROM portfolio.transactions
WHERE idempotency_key LIKE 'broker-trade:%' GROUP BY 1 ORDER BY 1;
SELECT md5(email) AS account, count(*) AS profiles_holding FROM taxplanning.tax_profiles
WHERE holds_portfolio AND erasure_requested_at IS NULL GROUP BY 1 ORDER BY 1;
EOF
```

**Expected:** note both lists. No `imported_rows` line: the gap is empty. A line: that login's files imported before the release
are recognised again unless their holder's name was respelled by V35 (§1.30 step 1 lists the spellings V35 folds); send such a file again only
after checking its rows are not recorded twice.

**2. After** (read-only), right after the start:

```zsh
PSQL <<'EOF'
SELECT count(*) AS holds_portfolio_left FROM information_schema.columns
WHERE table_schema = 'taxplanning' AND table_name = 'tax_profiles' AND column_name = 'holds_portfolio';
SELECT md5(p.email) AS account, count(*) AS profiles_naming_own FROM taxplanning.tax_profiles p
JOIN portfolio.account_holders h ON h.id = p.account_holder_id WHERE h.own AND p.erasure_requested_at IS NULL GROUP BY 1 ORDER BY 1;
EOF
```

**Expected:** `holds_portfolio_left` 0; `profiles_naming_own` lists the same accounts and counts as step 1's `profiles_holding`.
A difference: stop and bring both outputs back.

**A second run is safe:** both steps only read. **Way back:** the dump restored as §1.30 gives. This entry goes once it is logged
for every database.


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
| 2026-12-05 | dev | start `m1.21` (e38cf557, PR #112; V27 – V32): §1.20 – §1.25, §2, `deploy-m1.21.sh` | owner | dump `dev-pre-m1.21.dump` 143351 B; before v26, failed 0, new columns 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; Flyway applied 6 → v32 (05:14:54 UTC, 0.173s); §2.2 `Charges engine ready: 40 rate card(s)`; after: v32, V27 – V32 6, `32 trade outcome taxed on receipt true`, the eight columns `agreement_json text YES, improvements_json text YES, previous_owner_json text YES, stamp_duty_value double precision YES, taxed_on_receipt double precision YES, valuation_date date YES, valuation_fair_market_value double precision YES, valuation_stamp_duty_value double precision YES`, same tables, pool 3, sign-in 200 — OK (the script printed CHECK only for `true` vs its expected `t`, the bug m1.20's script had; fixed in `deploy-m1.21.sh` after the runs); §1.20 – §1.25 removed |
| 2026-12-05 | staging | start `m1.21` (e38cf557, PR #112; V27 – V32): §1.20 – §1.25, §2, `deploy-m1.21.sh` | owner | dump `staging-pre-m1.21.dump` 238668 B; before v26, failed 0, new columns 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; Flyway applied 6 → v32 (05:19:36 UTC, 0.177s); §2.2 `Charges engine ready: 39 rate card(s)`; after: v32, V27 – V32 6, `32 trade outcome taxed on receipt true`, the eight columns `agreement_json text YES, improvements_json text YES, previous_owner_json text YES, stamp_duty_value double precision YES, taxed_on_receipt double precision YES, valuation_date date YES, valuation_fair_market_value double precision YES, valuation_stamp_duty_value double precision YES`, same tables, pool 3, sign-in 200 — OK (the script printed CHECK only for `true` vs its expected `t`, the bug m1.20's script had; fixed in `deploy-m1.21.sh` after the runs); §1.20 – §1.25 removed |
| 2026-12-05 | prod | start `m1.21` (e38cf557, PR #112; V27 – V32): §1.20 – §1.25, §2, `deploy-m1.21.sh` | owner | dump `prod-pre-m1.21.dump` 235416 B; before v26, failed 0, new columns 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; Flyway applied 6 → v32 (05:21:58 UTC, 0.968s); §2.2 `Charges engine ready: 39 rate card(s)`; after: v32, V27 – V32 6, `32 trade outcome taxed on receipt true`, the eight columns `agreement_json text YES, improvements_json text YES, previous_owner_json text YES, stamp_duty_value double precision YES, taxed_on_receipt double precision YES, valuation_date date YES, valuation_fair_market_value double precision YES, valuation_stamp_duty_value double precision YES`, same tables, pool 3, sign-in 200 — OK (the script printed CHECK only for `true` vs its expected `t`, the bug m1.20's script had; fixed in `deploy-m1.21.sh` after the runs); §1.20 – §1.25 removed |
| 2026-12-05 | dev | start `m1.22` (562a1efb, PR #113; no migration): §2, `deploy-m1.22.sh` | owner | dump `dev-pre-m1.22.dump` 144237 B; before v32, failed 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; Flyway current 32, no migration (09:34:09 UTC); §2.2 `Charges engine ready: 40 rate card(s)`; after: v32, past v32 0, failed 0, same tables, pool 3, sign-in 200 — OK |
| 2026-12-05 | staging | start `m1.22` (562a1efb, PR #113; no migration): §2, `deploy-m1.22.sh` | owner | dump `staging-pre-m1.22.dump` 239680 B; before v32, failed 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; Flyway current 32, no migration (09:37:12 UTC); §2.2 `Charges engine ready: 39 rate card(s)`; after: v32, past v32 0, failed 0, same tables, pool 3, sign-in 200 — OK |
| 2026-12-05 | prod | start `m1.22` (562a1efb, PR #113; no migration): §2, `deploy-m1.22.sh` | owner | dump `prod-pre-m1.22.dump` 236370 B; before v32, failed 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; Flyway current 32, no migration (09:39:15 UTC); §2.2 `Charges engine ready: 39 rate card(s)`; after: v32, past v32 0, failed 0, same tables, pool 3, sign-in 200 — OK |
| 2026-12-06 | dev | start `m1.23` (1675fdba, PR #114; V33 – V41): §1.26, §1.27, §1.28, §1.30 steps 1 – 3, §1.31 step 1, §1.32, §2, `deploy-m1.23.sh` | owner | dump `dev-pre-m1.23.dump` 156564 B; before v32, failed 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; §1.30 precheck 0; §1.30 step 1 one login, spellings 0, holders after 1, 9 rows; §1.32 step 1 imported rows none, profiles holding none; §1.26 none; Flyway applied 9 → v41 (04:18:44 UTC, 0.662s); §2.2 `Charges engine ready: 40 rate card(s)`; after: v41, V33 – V41 9, `41 drop holds portfolio true`, portfolio 10, `account_holder_id` on the nine tables as expected, name columns 0, own holder 1 per login (others 0), holds_portfolio 0, profiles naming own none = none before; §1.26 none → none; §1.27 0 \| 0; §1.28 0; §1.31 step 1 outsourced none, legacy rows 1, dry run clean; pool 3, sign-in 200 — OK |
| 2026-12-06 | dev | §1.31 steps 2 – 4, `holders-m1.23.sh` (§1.30 step 4 not needed: one holder, no profile) | owner | move: none (no OUTSOURCED trade on an own holder); rebuild of the one login: dry run legacy 1, rebuilt 1, differences none, run written; rows without a holder 0, outsourced on own 0, skipped 0, refused 0 — OK |
| 2026-12-06 | staging | start `m1.23` (1675fdba, PR #114; V33 – V41): §1.26, §1.27, §1.28, §1.30 steps 1 – 3, §1.31 step 1, §1.32, §2, `deploy-m1.23.sh` | owner | dump `staging-pre-m1.23.dump` 239864 B; before v32, failed 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; §1.30 precheck 0; §1.30 step 1 six logins, spellings 0, holders after 1 each (4, 601, 5, 10, 26, 574 rows); §1.32 step 1 imported rows none, profiles holding none; §1.26 none; Flyway applied 9 → v41 (04:33:12 UTC, 0.768s); §2.2 `Charges engine ready: 39 rate card(s)`; after: v41, V33 – V41 9, `41 drop holds portfolio true`, portfolio 10, `account_holder_id` on the nine tables as expected, name columns 0, own holder 1 per login (others 0), holds_portfolio 0, profiles naming own none = none before; §1.26 none → none; §1.27 0 \| 0; §1.28 0; §1.31 step 1 outsourced none, legacy rows 8 over four logins (3, 1, 1, 3), dry runs clean (one login rebuilds 0 rows: a year with no sale); pool 3, sign-in 200 — OK |
| 2026-12-06 | staging | §1.31 steps 2 – 4, `holders-m1.23.sh` (§1.30 step 4 not needed: one holder per login, no profile) | owner | move: none (no OUTSOURCED trade on an own holder); rebuild of four logins, each dry run clean then written: legacy 1 → 1, 3 → 3, 3 → 3, 1 → 0; rows without a holder 0, outsourced on own 0, skipped 0, refused 0 — OK |
| 2026-12-06 | prod | start `m1.23` (1675fdba, PR #114; V33 – V41): §1.26, §1.27, §1.28, §1.30 steps 1 – 3, §1.31 step 1, §1.32, §2, `deploy-m1.23.sh` | owner | dump `prod-pre-m1.23.dump` 236544 B; before v32, failed 0, auth 3, brokercharges 8, corporate 3, portfolio 9, shared 7, taxplanning 26, wealthlens 1; §1.30 precheck 0; §1.30 step 1 four logins, spellings 0, holders after 1 each (57, 836, 574, 2 rows); §1.32 step 1 imported rows none, profiles holding none; §1.26 none; Flyway applied 9 → v41 (04:42:24 UTC, 3.272s); §2.2 `Charges engine ready: 39 rate card(s)`; after: v41, V33 – V41 9, `41 drop holds portfolio true`, portfolio 10, `account_holder_id` on the nine tables as expected, name columns 0, own holder 1 per login (others 0), holds_portfolio 0, profiles naming own none = none before; §1.26 none → none; §1.27 0 \| 0; §1.28 0; §1.31 step 1 outsourced none, legacy rows 7 over three logins (1, 3, 3); pool 3, sign-in 200 — CHECK: one login's dry run not clean (below); everything else OK |
| 2026-12-06 | prod | §1.31 steps 2 – 4, `holders-m1.23.sh` (§1.30 step 4 not needed: one holder per login, no profile) | owner | move: none; two logins dry run clean then written (3 → 3, 1 → 1); the owner's login not run: dry run `2023-2024 profit: stored ₹6758.43, rebuilt ₹6758.44` (one paisa, one figure); rows without a holder 3 (the owner's), outsourced on own 0, refused 1 — CHECK, open |
| 2026-12-06 | dev | start `m1.24` (07d55e35, PR #115; no migration): §2, `deploy-m1.24.sh` | owner | first attempt stopped at the first read after its dump (DNS lookup failed), nothing started; second: dump `dev-pre-m1.24.dump` 159989 B; before v41, failed 0, auth 3, brokercharges 8, corporate 3, portfolio 10, shared 7, taxplanning 26, wealthlens 1; Flyway current 41, no migration (05:11:17 UTC); §2.2 `Charges engine ready: 40 rate card(s)`; after: v41, past v41 0, failed 0, same tables, pool 3, sign-in 200 — OK |
| 2026-12-06 | staging | start `m1.24` (07d55e35, PR #115; no migration): §2, `deploy-m1.24.sh` | owner | two attempts stopped at the first read after their dump (a TLS drop, then a DNS lookup), nothing started; third: dump `staging-pre-m1.24.dump` 245214 B; before v41, failed 0, same tables as dev; Flyway current 41, no migration (05:21:31 UTC); §2.2 `Charges engine ready: 39 rate card(s)`; after: v41, past v41 0, failed 0, same tables, pool 3, sign-in 200 — OK |
| 2026-12-06 | prod | start `m1.24` (07d55e35, PR #115; no migration): §2, `deploy-m1.24.sh` | owner | dump `prod-pre-m1.24.dump` 243165 B; before v41, failed 0, same tables; Flyway current 41, no migration (05:24:30 UTC); §2.2 `Charges engine ready: 39 rate card(s)`; after: v41, past v41 0, failed 0, same tables, pool 3, sign-in 200 — OK |
| 2026-12-06 | prod | §1.31 step 3 for the owner's login, `holders-m1.24.sh` | owner | dry run not clean, not run: seven figures 1 – 2 paise apart in 2023-24, 2024-25, 2025-26 (e.g. `2024-2025 profit: stored ₹48534.48, rebuilt ₹48534.50`), the live fold's rounding after every sale against W-508's exact sums; 2023-24 profit now agrees; rows without a holder 3 — CHECK, open (W-510) |

