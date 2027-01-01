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
hosted. The current release is `m1.128` (master 1767ff9b9), at Flyway v88.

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
history only; V81 (W-694, D-1659) made them three. `PSQL` puts `wealthlens` and the three module schemas on the search path, so a table
name here finds its table; a step that must name one schema names it.

| Database | Host | Database, role | TLS |
|---|---|---|---|
| prod | Neon project `wealthlens`, branch `production`: `ep-holy-meadow-a1f4tyxx.ap-southeast-1.aws.neon.tech` | `neondb`, `neondb_owner` | `sslmode=require&channel_binding=require` |
| staging | Aiven project `aaaaaw`: `wealthlens-staging-aaaaaw.e.aivencloud.com:18042` | `defaultdb`, `avnadmin` | `sslmode=require` |
| dev | Aiven service `wealthlens-dev`: `wealthlens-dev-wealthlens-dev.d.aivencloud.com:13196` | `defaultdb`, `avnadmin` | `sslmode=require` |

```zsh
set -a; source ~/wealthlens-runs/<env>.env; set +a
PSQL() { docker run --rm -i -v "$PWD":/w -e PGPASSWORD="$DATABASE_PASSWORD" -e PGOPTIONS='-c search_path=wealthlens,identity,portfolio,tax' postgres:18 psql "host=<host> port=<port> dbname=<database> user=<role> sslmode=require" -v ON_ERROR_STOP=1 "$@"; }
```

`<env>` is `dev`, `staging` or `prod`; the host, port, database and role are the table's (prod: no `port=`, and
`channel_binding=require` added). `-v email='<email>'` reaches a query as `:'email'`; `-v id=…` likewise. A step's SQL goes in as
`<<< "…"` or `<<'EOF' … EOF` (`-c` does not substitute variables). `PSQL <<< "SHOW search_path;"` reads back the four
schemas; if a host answers otherwise, name each table's schema by hand. Afterwards `unset DATABASE_PASSWORD JWT_SECURITY_KEY APP_PASSWORD`.

---

## 1. Pending — once per database, then the entry goes

W-428c's entry (precheck, V14, the tax keys out) and the V16 and V17 entries, then numbered §1.1, §1.4 and §1.5, ran on dev,
staging and prod with `m1.10` and were removed after use (run log below; their text is in git at `5200abaf`). §1.3's V15 ran with
them, and §1.5's V18 with `m1.12`; their start steps were removed by W-495 (D-1292), and their registers stay the owner's.
§1.2 (W-358d3, the Argon2id count a week after `m1.6.1`) was read on dev, staging and prod on 2026-11-29 and removed (run log;
its text is in git at `7b2ef658`).
W-385a's, W-381a's, W-386a's and W-385b's entries (then §1.4, §1.6, §1.7 and §1.9), the read-only checks after `m1.12`, read 0 on dev, staging and prod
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

§1.26 – §1.32, the holder release's steps (W-466, W-485 – W-505b), ran on dev, staging and prod with `m1.23` – `m1.25` on
2026-12-06 and were removed (run log): §1.26 – §1.28, §1.30 and §1.32 by 2753a037 (their text is in git at `a40d9850`), and §1.31,
the move and the by-holder rebuild, by W-507 with the routes themselves (its text is in git at `2753a037`).

§1.33 – §1.37 (W-507's V42, W-490, W-516, W-470, W-481's V43; D-1281, D-1286, D-1290, D-1293, D-1296), the read-only checks before
and after the start, ran on dev, staging and prod with `m1.26` (PR #117, merge `66669eaa`) on 2026-12-07 via `deploy-m1.26.sh` —
each dumped first, v41 → v43, every check before 0 or none, the holder NOT NULL and the index as written after, pool 3, sign-in
200 — and were removed by W-512, W-515, W-517, W-518 and W-520 (run log; their text is in git at `a7efd33b`).

§1.38 – §1.40 (W-521 V44, W-522 V45, W-532; D-1298 – D-1300, D-1307), the ISIN validity check, missing-ISIN registration and
stored-row fill, and duplicate stock-code folds, ran on dev, staging and prod with `m1.27` (PR #118, merge `e6b33b51`) on
2026-12-08 via `deploy-m1.27.sh` — each dumped first, v43 → v46, folds and renames 0 remaining, ISINs registered, stored rows
filled to 0 remaining across `transactions`, `assets` and `trade_outcomes`, codes without an ISIN 0 everywhere, pool 3, sign-in
200 — and were removed by W-528, W-529 and W-535 (run log; their text is in git at `3c987674`).

§1.41 (W-537, D-1313), the prod-only cleanup of two Upstox fund buys stored twice on 2025-11-29, ran on prod on 2026-12-09 —
backed up to `prod-w537-transactions.csv` and `prod-w537-assets.csv` (`COPY 2` each, deleted after logging), `DELETE 2`, lots
restored to 1.87 (`[…7ff1]`) and 3.53 (`[…7fef]`), repeats 0, charges/outcomes/P&L 0 — and was removed by W-538 (run log; its
text is in git at `47a00e8e`).

An item that needs something at the next start adds its entry here in its own commit; the entry goes once its run is logged
for dev, staging and prod. **A number is never reused:** a new entry takes one above the highest used (next: §1.100 for session A; §1.87 to §1.89 are session B's), and a
removed entry is named by its item. `RunbookStatementsIntegrationTest` runs every `PSQL` statement in §0.2 – §3 on the schema
Flyway builds (W-495), so a step a migration breaks fails the build.

V56 (`portfolio.security_movements`, W-540h1) and V57 (`allotment_or_transfer_date`, W-540n1) ran on dev, staging and prod with
`m1.32` (PR #124, merge `8dfa2793`) on 2026-12-14 via `deploy-m1.32.sh` — §1.54 (`esop_missing_allotment_or_transfer_date`) read 0
on all three databases and was removed (run log; its text is in git at `8dfa2793`).

V58 – V65 ran on dev, staging and prod with `m1.33` (PR #126, merge `04e90c29`) on 2026-12-16 via `deploy-m1.33.sh`, and §1.55 – §1.58
(W-540n2a and W-577, W-573, W-574, W-583) were read and removed (run log; their text, with §1.58's correction steps, is in git at
`04e90c29`). §1.55 – §1.57 read 0 or none on all three. §1.58 read none on staging and prod, and one old-order `BAJAJ-AUTO` pair on dev,
left uncorrected on the owner's word: that user's data is to be deleted (D-1414).

V66 ran on dev, staging and prod with `m1.36` (PR #130, merge `f04407d8`) on 2026-12-18 via `deploy-m1.36.sh`, and §1.59 (W-586a)
read 0 of 4 opening columns before and 4 of 4, all nullable, after on all three, and was removed (run log; its text is in git at `f04407d8`).

V67 – V70 ran on dev, staging and prod with `m1.37` (PR #131, merge `d9e4d1b5`) on 2026-12-19 via `deploy-m1.37.sh`, and §1.60 – §1.63
(W-586c, W-596, W-586e e1, W-586d) were read on all three — four of four cost-evidence columns, the instrument kind column, both new
tables, and no missing valuation candidates — and removed with the m1.38 rollout (run log; their text is in git at `5902bfae`).

m1.38 (PR #134, merge `4f3cbee9`; no migration) ran on dev, staging and prod on 2026-12-20 via `deploy-m1.38.sh`, and §1.64 (W-586e e2)
and §1.65 (W-586e e3a) were read and removed (run log; their text is in git at `5902bfae`). §1.65 read none on all three; §1.64 read
none on staging and prod, and three gaps in one Fyers holder's test uploads on dev, recorded and left as they are.

V71 ran on dev, staging and prod with `m1.39` (PR #135, merge `115627c2`) on 2026-12-21 via `deploy-m1.39.sh`, and §1.66 (W-582,
D-1495) read 0 `previous_owner_acquisition` columns before and 3 of 3, all nullable, after on all three, and was removed (run log; its text is
in git at `20837426`).

V75 – V79 ran on dev, staging and prod with `m1.73` (PRs #166 to #169, merge `b0f2e9a7`) on 2026-12-24 via `deploy-m1.73.sh`, and §1.90
(W-650) was read and removed (run log; its text is in git at `b0f2e9a7`): each instrument confirmed from the exchanges' lists, every staged
BSE event given BSE's number, eight links on file, and prod's one ICICIBANK trade and lot corrected to a share. Its recurring step, confirming
what a new instrument is, is now in §1.3.

V80 ran on dev, staging and prod with `m1.79` (PRs #170, #172, #174 and #175, merge `e72c8298`) on 2026-12-25 via `deploy-m1.79.sh`, and §1.91
(W-651) was applied and removed (run log; its text, with the way back, is in git at `e72c8298`): five cards for exchange-traded funds created on
each (81 → 86), a second seed creating nothing, no recorded charge changed. Delete those five cards before starting an older build, which would
refuse share trades. A sale of a fund with no holdings figures is recorded as not priced: register them first (§1.5).

§1.93 (W-694, D-1659, V81) ran on dev, staging and prod with `m1.92` (PR #201, merge `c4a8cc4b9`) on 2026-12-25 via `deploy-m1.92.sh`: one schema for
each module, every row kept. It was removed (run log; its text is in git at `c4a8cc4b9`). `m1.91` and older do not start on this layout: run
`docs/taxplanning-build/tools/undo_v81.sql` first, as that text says.

§1.85 (W-700, D-1682) ran on dev, staging and prod with `m1.93` on 2026-12-25 via `deploy-m1.93.sh`: traders' emails on company events 0, 14 and 14 → 0.
It was removed (run log; its text is in git at `fccaecc81`). Way back: each database's dump taken before the release.

W-654 (D-1639) made the static data the same on dev, staging and prod on 2026-12-25 via `align-w654.sh` (run log): each dumped first, 186, 94 and 93
differences → 0 on each, users' rows and the rebuild differences unchanged. Keeping it so is §1.92.

§1.94 (W-739, D-1740) ran on dev, staging and prod with `m1.97` on 2026-12-26 via `deploy-m1.97.sh`, read-only: no company event had been applied before its
ex-date on any. It was removed (run log; its text is in git at `5b4948dac`).

§1.86 (W-944, W-945, V87) and §1.99 (W-968, V88) ran on dev, staging and prod with `m1.127` (PRs #267, #269 and #270, merge `a57d82d96`) on 2026-12-31 via
`deploy-m1.127.sh`: two empty tables and one empty column, every stored row as before. They were removed (run log; their text is in git at `a57d82d96`). Way back:
`m1.104` starts on v88, but does not delete a plan's rows with its draft, so back up and empty `tax.tax_plan_decisions` and `tax.tax_followed_plans` first.

**The next release, both sessions.** One release carries everything on `master` after `1767ff9b9`, on dev, then staging, then prod, each after a
backup. An item merged to `master` adds its row here in its own pull request; the table is emptied when the release is logged on all three.

| Item | Session, PR | Migration | What a database needs |
|---|---|---|---|
| W-968c — a child's age, and family income on the return | A, #274 | none | nothing |
| W-972 — registration can be closed by a setting | A | none | nothing; it stays open unless a host sets §4's variable |

### 1.3 W-440b (D-1055, D-1056) — the instrument registry: the owner's aliases · owner · **every database · before the first broker import (W-440c), again for each new instrument**

**Why.** V15 (`instrument_aliases`) ran with `m1.10` on dev, staging and prod (run log, 2026-11-28). A broker import (W-440c) finds each row's instrument only through it, and refuses a
row whose ISIN, scrip code or symbol it lacks. Nothing is seeded (C15a): the list is your holdings, so it is posted from your own
files, never kept in the repo.

**Confirm what each one is (any time; W-650c).** Download into a folder of your own NSE's lists of
shares, REITs, InvITs and exchange-traded funds, BSE's daily prices and AMFI's `NAVAll.txt`; the app knows each by its header. The first
call stores nothing; read `proposals` and `unsettled`, then send back the proposals you accept:

```zsh
curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN" -F files=@EQUITY_L.csv -F files=@REITS_L.csv -F files=@INVITS_L.csv -F files=@eq_etfseclist.csv -F files=@bse.csv -F files=@NAVAll.txt "$BASE/api/v1/admin/portfolio/instruments/proposals" > proposals.json
jq '{instruments: .proposals}' proposals.json > confirmations.json
curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' --data @confirmations.json "$BASE/api/v1/admin/portfolio/instruments/confirmations"
```

**A second run is safe:** the lists then propose nothing for what is confirmed. A refusal (400) confirms nothing and names the code; a wrong
kind is corrected by confirming again.

**Register by hand (`$BASE`, `$ADMIN_TOKEN` as above).** One the lists do not name is confirmed by hand (W-650f). One file `instruments.json` in a folder of your own, each value copied from your broker file exactly as it is
written (Fyers' `="…"` removed), the code the one your trades are stored under. An ISIN names no broker; `SCRIP_CODE` and
`BROKER_SYMBOL` name one of `ZERODHA`, `FYERS`, `UPSTOX`:

```zsh
curl -sS -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/portfolio/instruments?size=200"
curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' --data @instruments.json "$BASE/api/v1/admin/portfolio/instruments/confirmations"
curl -sS -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/portfolio/instruments?size=200"
```

`instruments.json` is `{"instruments": [{"stockCode": "<code>", "name": "<name>", "kind": "<kind>", "identifiers": [{"kind": "ISIN", "value":
"<isin>"}]}, …]}`, the kind one of `COMPANY_SHARE`, `EXCHANGE_TRADED_FUND`, `REIT`, `INVIT`, `MUTUAL_FUND`, `BOND`, `GOLD_BOND`. An ISIN may add
`"validFrom"` and `"validTo"` (`yyyy-mm-dd`, both inclusive, left out for open), and a code holds at most one ISIN on any day (W-521); an ISIN
on file sent with days takes them, and sent without keeps its own. The first and last calls only read. **A second run is safe:** what is on file
stays. A refusal (400) writes nothing at all and names the value: a value already naming another code, two codes for one value in the file, an
ISIN not of its shape, a broker missing or extra, a space around a value. Delete `instruments.json` once the run is logged (it lists your
holdings).

**IPO rows of a Zerodha tradebook (W-540l2).** An IPO row has a blank ISIN and names its instrument by its symbol: before importing it,
confirm the stock with the symbol as a `BROKER_SYMBOL` for `ZERODHA` and its ISIN (open-ended) in one `instruments.json`; then send
each IPO row's depository credit date, taken from the demat statement, as a repeatable `ipoCreditDate=SYMBOL:yyyy-MM-dd` part beside
`file` and `brokerName` on `POST /api/v1/me/portfolio/transactions/broker-imports` (see Import a Zerodha tradebook in `api-collection`).
A second import of the same file counts the credit as already recorded and writes nothing new.

**Way back.** Going to a release without W-440b leaves the table unused (Flyway does not undo V15; the older app ignores it).
To remove aliases posted by mistake, back up first, then delete by the time of the run (`PSQL`, §0.2):

```zsh
PSQL <<< "\copy (SELECT * FROM instrument_aliases) TO '/w/instrument-aliases-backup.csv' CSV HEADER"
PSQL -v since='<yyyy-mm-dd hh:mm:ss UTC of the run>' <<< "DELETE FROM instrument_aliases WHERE created_at >= :'since';"
```

### 1.92 W-654 (D-1639) — the static data is the same on every database · whoever runs the release or load · **after every release and every load of static data**

**Why.** Instruments, their identifiers, fund figures, valuations, company events, the exchanges' staged events and rate cards are what every account reads
alike, and each database is filled on its own. A load of any of them goes to **all three**, never one alone.

**Check (read-only; needs Docker, and the three `<env>.env` files of §0.1 in `~/wealthlens-runs`; from the repository's root):**

```zsh
python3 -I docs/taxplanning-build/tools/static_data.py check ~/wealthlens-runs dev staging prod
```

Expected: `static data: 0 differences between dev, staging, prod`. Anything else is listed by table and key, and the release is not done. A new table stops
the export until it is placed in the tool as static or an account's. Five test codes are left out by name.

**Fill what one lacks** (`staging` here; back it up first). The bodies are written, not sent:

```zsh
python3 -I docs/taxplanning-build/tools/static_data.py fill ~/wealthlens-runs/static/staging.json ~/wealthlens-runs/static/fill-staging ~/wealthlens-runs/static/dev.json ~/wealthlens-runs/static/prod.json
```

Then, with the app started on that database (`$BASE`, `$ADMIN_TOKEN` as above), send each file that is not empty, in this order, and check again:

```zsh
curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' --data @$HOME/wealthlens-runs/static/fill-staging/confirmations.json "$BASE/api/v1/admin/portfolio/instruments/confirmations"
curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' --data @$HOME/wealthlens-runs/static/fill-staging/fund-shares.json "$BASE/api/v1/admin/portfolio/instrument-fund-shares"
curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' --data @$HOME/wealthlens-runs/static/fill-staging/valuations.json "$BASE/api/v1/admin/portfolio/instrument-valuations"
```

**Company events (W-655 to W-657; from the release that carries them).** `fill` also writes one file for each event the database lacks. Once it is settled
which database is right about an event stated differently (`prod` here), `correct` writes that one's facts, each file named by this database's id for the event:

```zsh
python3 -I docs/taxplanning-build/tools/static_data.py correct ~/wealthlens-runs/static/staging.json ~/wealthlens-runs/static/fill-staging ~/wealthlens-runs/static/prod.json
find ~/wealthlens-runs/static/fill-staging/events -name '*.json' 2>/dev/null | sort | while read -r f; do curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' --data @"$f" "$BASE/api/v1/admin/corporate-actions"; echo; done
find ~/wealthlens-runs/static/fill-staging/corrections -name '*.json' 2>/dev/null | sort | while read -r f; do curl -sS -X PUT -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' --data @"$f" "$BASE/api/v1/admin/corporate-actions/$(basename "$f" .json)"; echo; done
```

An event already performed, or on a recorded trade, refuses all but its stock name, description and announcement date, and the answer names what differs: that
one is settled by hand. An event dated differently on two databases is named and not sent, since it would be there twice.

A fact stated differently on two databases is named and never filled: settle it from its source first. A rate card goes through §3. **A second run is safe:** what is on file is skipped. **Way back:** the backup.

### 1.95 W-782, W-784 (D-1750) — a kind for every stock, and what each fund holds · owner · **every database · once, before and after the start with V84**

**Why.** V84 refuses a stock, fund or bond with no kind. A database holding one keeps the old version running and starts the new one only once each has a
kind. After the start, each fund already on file has yet to say what it holds; until then the split by underlying shows it as not stated.

**Where it stands (2026-12-26).** Before the start: done with `m1.99` on dev, staging and prod (run log). After the start: done with `m1.100` on each; the owner confirmed all 37 funds.

**Before the start (read-only, `PSQL`, §0.2).** The codes with no kind:

```zsh
PSQL <<< "SELECT stock_code, name, asset_type, (SELECT count(*) FROM portfolio.transactions t WHERE t.stock_code = i.stock_code) AS trades FROM portfolio.instruments i WHERE asset_type IS NULL OR (kind IS NULL AND asset_type NOT IN ('FD', 'INSURANCE')) ORDER BY stock_code;"
```

No row: nothing to do. For each real stock, confirm it as in §1.3 with its `kind`, on the version now running. For a test code nothing uses, back up (§0.2's
folder, `pg_dump` as before every start) and remove it; a code any trade, sale or lot uses is refused by the database and nothing is removed:

```zsh
PSQL -1 -v code='<stock code>' <<'EOF'
DELETE FROM portfolio.instrument_aliases WHERE stock_code = :'code';
DELETE FROM portfolio.instruments WHERE stock_code = :'code' AND kind IS NULL;
EOF
```

A test code its trades use, which has no ISIN to confirm it by, is given a kind instead. The six found on 2026-12-26 (staging `A`, `ASHOKLEYDUMMY`, `DFFGGGGG`,
`INVESTMENT TRACKER`, `STOCK_CODE`; prod `ASHOKLEYDUMMY`) are company shares (owner, 2026-12-26), as they are charged today. `deploy-m1.99.sh` does it after the
backup and before the start, and stops on any other code with no kind:

```zsh
PSQL -1 -v code='<stock code>' <<'EOF'
UPDATE portfolio.instruments SET kind = 'COMPANY_SHARE', confirmed_at = now() AT TIME ZONE 'UTC'
WHERE stock_code = :'code' AND kind IS NULL AND asset_type = 'EQUITY';
EOF
```

Run the first query again: it must give no row. **A second run is safe.** **Way back:** confirm the code again with its ISIN, or restore the backup.

**After the start.** The funds that do not say what they hold:

```zsh
PSQL <<< "SELECT stock_code, name, kind, category FROM portfolio.instruments WHERE kind IN ('EXCHANGE_TRADED_FUND', 'MUTUAL_FUND') AND fund_underlying IS NULL ORDER BY stock_code;"
```

Send NSE's and AMFI's lists to `POST /api/v1/admin/portfolio/instruments/proposals`, fill in `underlying` where the answer leaves it null, and post the
proposals to `…/instruments/confirmations`. The query then gives no row. **A second run is safe:** a fund already stated is not proposed again.
**Way back:** confirm the fund again with the right `underlying`; the last one stated stands.

### 1.96 W-796 to W-799 (D-1753) — two unused tables and the trade status go · owner · **every database · once, before and after the start with V85**

**Where it stands (2026-12-26).** Done with `m1.100` on dev, staging and prod (run log).

**Why.** V85 drops `held_trades`, `lastly_performed_corporate_action` and `transactions.status`. Their rows were copied to `pending_trades` and
`applied_corporate_actions` by V48 and V49, and nothing reads them. V85 refuses a database holding a trade that was never recorded, and changes nothing there.

**Before the start.** Back the database up (`pg_dump`, as before every start): it is the only copy of the dropped rows. Then, read-only (`PSQL`, §0.2), the
trades never recorded, which must be 0, and the rows about to go:

```zsh
PSQL <<'EOF'
SELECT count(*) AS never_recorded FROM portfolio.transactions t WHERE to_jsonb(t) ->> 'status' <> 'PROCESSED';
SELECT table_name, (xpath('//rows/text()', query_to_xml('SELECT count(*) AS rows FROM portfolio.' || table_name, false, true, '')))[1]::text AS rows
FROM information_schema.tables
WHERE table_schema = 'portfolio' AND table_name IN ('held_trades', 'lastly_performed_corporate_action') ORDER BY table_name;
SELECT count(*) AS trades FROM portfolio.transactions;
EOF
```

Above 0 never recorded: stop, start nothing, and settle those trades first. Any rows in `held_trades`: note the number in the run log; each is in
`pending_trades` under the same id.

**After the start.** The same block: never recorded 0, neither table listed, the same number of trades. **A second run is safe:** the block only reads, and
Flyway applies V85 once.

**Way back.** An older version does not start without the tables. Stop the app, copy `docs/taxplanning-build/tools/undo_v85.sql` into the folder `PSQL`
runs in, then:

```zsh
PSQL -1 -f /w/undo_v85.sql
```

The tables come back empty; an older version reads a trade without a status as recorded. Restore the two tables' rows from the backup if they are wanted.

### 1.97 W-805 to W-807 — evidence for unlisted shares · owner · each database on the first start with V86

**Where it stands (2026-12-27).** Done with `m1.101` on dev, staging and prod (run log).

Take the usual pre-start backup. Run this read-only check with §0.2 before and after startup.

```zsh
PSQL <<'EOF'
SELECT table_name, column_name, data_type, is_nullable FROM information_schema.columns
WHERE table_schema = 'portfolio' AND (table_name, column_name) IN (
  ('transactions', 'share_evidence_json'), ('security_movements', 'share_evidence_json'),
  ('trade_outcomes', 'source_buy_entry_id'))
ORDER BY table_name;
EOF
```

Expect no matches on V85 and three nullable text columns on V86. Flyway applies V86 once. Repeating the check is safe.
No backfill or seed is needed. An earlier binary ignores these columns. Preserve them on rollback and suspend affected
calculations until the evidence is read again. Restore the backup if a database rollback is required.

### 1.98 W-890, W-891 (D-1850, D-1851) — saved log files that may hold a refused value · owner · **this Mac · once, after the build with W-891 first starts**

**Where it stands (2026-12-30).** `~/wealthlens-runs` read by session A: no file matches. Look again once no older build will be started.

Builds before W-891 logged a refused field with its value, a password included, and builds before W-890 logged a failed write with its row. Look for
such lines; this prints only the names of files, and changes nothing:

```zsh
grep -rlaE 'rejected value \[|Batch entry [0-9]+ |Failing row contains' ~/wealthlens-runs
```

Expect no name. Where one is printed, delete that file; if a password was in it, change that password too. The check again then prints nothing. A second
run is safe. There is no way back and none is needed: a log file is read by nothing.

### 1.5 W-437a (D-1073, D-1076) — funds' holdings shares: the owner's shares · owner · **every database · before a draft holding a fund sale, again each tax year**

**Why.** V18 (`instrument_fund_shares`; it also dropped the unused `trade_outcomes.instrument_sub_class`) ran with `m1.12` on dev,
staging and prod (run log, 2026-11-29). A capital-gains summary holding a fund sale is refused, naming the fund and tax year, until that fund's shares for that year are
registered (until W-437a2 lands, such a draft was refused anyway).

**Register (any time; `$BASE`, `$ADMIN_TOKEN` as above).** One file `fund-shares.json` in a folder of your own,
each fund's figures copied from its factsheet for the tax year, in basis points (65% is 6500), the stock code your trades are
stored under, a share the fund does not hold as 0. An average above 100% is entered as 10000. A fund that began during the year is averaged over the
months it existed, its first month on its closing figure alone (D-1638):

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

**State them (any time after the start; `$BASE`, `$ADMIN_TOKEN` as above).** The facts are the instrument's since V78 (W-650f): confirm the bond as
in §1.3, adding `"bondFacts": {"listed": true, "marketLinked": false}` — `listed` true when it is listed on NSE or BSE, `marketLinked` true for a
market-linked debenture. **A second run is safe.** **Way back:** confirm again with the right facts; the last ones stated stand.

### 1.79 W-540q12 (D-1628, D-1629) — the day a gold bond matures: the owner's bonds · owner · **every database · for each new gold bond**

**Why.** V74 (`portfolio.instrument_maturities`) ran with `m1.70` on dev, staging and prod, and the one bond held was registered (run log,
2026-12-24). From tax year 2026-27 a gold bond's redemption is left out of capital gains
only when it was held from issue till maturity; a bond the issue allotted carries no day of its own, so a draft holding its redemption is
refused until the day is registered here.

**Before (read-only, `PSQL`, §0.2).** The gold bonds held, by code:

```zsh
PSQL <<< "SELECT DISTINCT stock_code, maturity_date FROM portfolio.assets WHERE asset_type = 'GOLD_BOND' ORDER BY stock_code;"
```

**State it (after the start; `$BASE`, `$ADMIN_TOKEN` as above).** The day is the instrument's since V78 (W-650f): confirm the bond as in §1.3, kind
`GOLD_BOND`, adding `"maturesOn": "<yyyy-mm-dd>"` as its holding certificate or demat statement gives it — eight years from the RBI's issue date,
not from the demat credit. A stored row naming another day (the list above) is corrected first, or a sale of it is refused.
**A second run is safe.** **Way back:** confirm again with the right day; the last one stated stands.

### 1.81 W-641 (D-1616) — shares bought and sold on one day, recorded as deliveries · owner · **every database · once, for each day listed**

**Why.** Such a trade is intraday, business income and not a capital gain. Broker files have been split since W-616; days recorded before it
were not. The app cannot mark them itself: a share in the trade-for-trade segment is always delivered, and nothing recorded says which was.

**Before (read-only, `PSQL`, §0.2).** The days, one line each. `old_trades` above 0 means a trade recorded before the flow was kept: the call
below refuses that day, since the holding cannot be rebuilt.

```zsh
PSQL -v email='<email>' <<'EOF'
SELECT stock_code, broker_name, account_holder_id, exchange_name, transaction_date,
       sum(quantity) FILTER (WHERE transaction_type = 'BUY') AS bought,
       sum(quantity) FILTER (WHERE transaction_type = 'SELL') AS sold,
       count(*) FILTER (WHERE trade_flow IS DISTINCT FROM 'V2') AS old_trades
FROM portfolio.transactions
WHERE email = :'email' AND asset_type = 'EQUITY' AND voided_at IS NULL AND corporate_action IS NULL
  AND trade_nature IS DISTINCT FROM 'INTRADAY'
GROUP BY 1, 2, 3, 4, 5
HAVING count(*) FILTER (WHERE transaction_type = 'BUY') > 0 AND count(*) FILTER (WHERE transaction_type = 'SELL') > 0
ORDER BY transaction_date, stock_code;
EOF
```

**Run it.** Back the database up first. Leave out any day the share was in the trade-for-trade segment. One call a day, its values from the
line; `$TOKEN` is that login's own access token:

```zsh
curl -sS -X POST -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' --data '{"stockCode":"<code>","brokerName":"<broker>","accountHolderId":"<holder id>","exchangeName":"<exchange>","transactionDate":"<yyyy-mm-dd>","reason":"Bought and sold on one day (W-641)"}' "$BASE/api/v1/me/portfolio/transactions/same-day-set-offs"
```

**After.** The answer names the quantity and each trade changed, and the list above no longer has the day. A tax draft of that year is marked
to be computed again. **A second run is safe:** it answers 0 and changes nothing. A day refused changes nothing either.
**Way back:** the backup; a set-off is not undone by a call. A day with `old_trades` waits until that broker and holder's
records are cleared and its files imported again, which splits it (W-616); importing on top of what is recorded changes nothing.

### 1.82 W-644 (D-1618) — an old sale's charges by code · owner · **every database · once, for each sale listed**

**Why.** The first trade flow kept one total of charges. Which charges reduce a gain is decided code by code, so such a sale has no gain and its year no
tax until they are entered. The gains page lists the same sales.

**Before (read-only, `PSQL`, §0.2).** The sales, one line each, with the total to break down on each side:

```zsh
PSQL -v email='<email>' <<'EOF'
SELECT source_sell_transaction_id, stock_code, broker_name, sell_date, sum(sell_quantity) AS sold,
       sum(round(buy_broker_charges::numeric, 2)) FILTER (WHERE coalesce(buy_charge_breakup_json, '{}') IN ('{}', 'null')) AS purchase_charges,
       sum(round(sell_broker_charges::numeric, 2)) FILTER (WHERE coalesce(sell_charge_breakup_json, '{}') IN ('{}', 'null')) AS sale_charges
FROM portfolio.trade_outcomes
WHERE email = :'email' AND ((buy_broker_charges <> 0 AND coalesce(buy_charge_breakup_json, '{}') IN ('{}', 'null'))
   OR (sell_broker_charges <> 0 AND coalesce(sell_charge_breakup_json, '{}') IN ('{}', 'null')))
GROUP BY 1, 2, 3, 4
ORDER BY sell_date, stock_code;
EOF
```

**Run it.** Back the database up first. Read each sale's charges from its contract note: the codes are `BROKERAGE`, `STT`, `EXCHANGE_TXN`, `SEBI_FEE`,
`STAMP_DUTY`, `GST`, `IPFT`, `DP`. Where the total holds brokerage alone, enter brokerage alone. Leave out a side whose total is empty or 0. `$TOKEN` is
that login's own access token:

```zsh
curl -sS -X POST -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' --data '{"buyCharges":{"BROKERAGE":<rupees>},"sellCharges":{"BROKERAGE":<rupees>},"reason":"Charges by code (W-644)"}' "$BASE/api/v1/me/portfolio/transactions/<source_sell_transaction_id>/charges-by-code"
```

**After.** The list no longer has the sale, and no cost, profit or holding has changed. The rebuild dry run counts more differences, one for each side of a
lot entered: its replay does not know the entry, and a holding with such an old trade is never rebuilt, so nothing is lost. A tax draft of that year is marked to be computed again.
**A second run is safe:** it replaces the entry with the same one. A refused call changes nothing. **Way back:** enter the sale again with the right
amounts, or the backup.

§1.84 (W-666, W-667; D-1668, D-1669) ran on dev, staging and prod with `m1.88` (PR #189, merge `54c663006`, no migration) on 2026-12-25 via
`deploy-m1.88.sh`: four fund profiles created on each (31 → 35), 185 false charge gaps settled on dev and 119 on staging and prod, a second run settling none,
every charge's amount unchanged. One gap is left on each, the Edelweiss Nifty Smallcap 250 sale of 2024-09-19, whose terms of that day could not be read. It
was removed with its call (W-666a; its text is in git at `54c663006`; its way back is each database's `<env>-pre-m1.88.dump`).

§1.83 (W-642, D-1618) ran on dev, staging and prod with `m1.85` (PR #180, merge `56a6e377`, no migration) on 2026-12-25 via `deploy-m1.85.sh`:
three funds' 2024-25 holdings shares registered on each, a second registration creating none. It was removed (run log; its text is in git at
`56a6e377`; its way back is §1.5's).

V72 ran on dev, staging and prod with `m1.40` (PR #136, merge `cea53a62`) on 2026-12-21 via `deploy-m1.40.sh`, and §1.67 (W-600,
D-1507) read no `portfolio.instrument_business_trusts` before and the table, empty, after on all three, and was removed (run log; its text is in
git at `e3e38608`). V78 (W-650f) made it a kind of the instrument: confirm a
REIT or InvIT as in §1.3 when one is held.

V73 ran on dev, staging and prod with `m1.41` (PR #137, merge `072c1b52`) on 2026-12-22 via `deploy-m1.41.sh`, and §1.68 (W-590,
D-1514) and §1.69 (W-608, D-1520, D-1523) were run by its one seed call — no 2018-01-31 valuation before, 33 / 80 / 83 rows after, a second
call creating 0 on all three — and were removed (run log; their text, with the ways back, is in git at `2cf0655b`). **Again for each ISIN
registered later** (§1.3) of a share or fund unit bought before 2018-02-01: `curl -sS -X POST -H "Authorization: Bearer $ADMIN_TOKEN"
"$BASE/api/v1/admin/portfolio/instrument-valuations/seed"`; it skips what is on file and never changes a value entered by hand.
`INF204KB1304` is never seeded: AMFI gives it two NAVs, so its value is entered by hand.

§1.70 (W-208, D-1526, D-1527), §1.71 (W-209, D-1529, D-1530) and §1.72 (W-212, D-1533, D-1534) ran on dev, staging and prod with
`m1.42` (PR #138, merge `219ea0b1`, no migration) on 2026-12-22 via `deploy-m1.42.sh`: 13 BSE cards created and five stored cards
applied on each, no quarterly account overcharged, no recorded charge changed. They were removed (run log; their text, with the ways
back, is in git at `8b451271`). The five cards as they were are in `<env>-charge-schedule-<CODE>-pre-m1.42.csv`.

§1.73 (W-303b, D-1579) and §1.74 (W-303c, D-1581) ran on dev, staging and prod with `m1.51` (PR #147, merge `773abed4`, no migration)
on 2026-12-23 via `deploy-m1.51.sh`: the two stored scheme profiles corrected and 21 created on each (2 → 23), a second apply and seed
changing nothing, no drift left, no recorded charge changed. They were removed (run log; their text, with the ways back, is in git at
`773abed4`; go back before starting an older build, which knows neither `freeUnitsPercent` nor `HOLDING_MONTHS`). The two profiles as
they were are in `<env>-charge-instrument-<CODE>-pre-m1.51.csv`. A fund held under your own code is found by its ISIN, so register each (§1.3).

§1.75 (W-303d, D-1585) ran on dev, staging and prod with `m1.56` (PRs #149 to #152, merge `684eabc6`, no migration) on 2026-12-23 via
`deploy-m1.56.sh`: Bandhan Nifty Bank's profile created on each (23 → 24), a second seed creating nothing, no drift left, no recorded
charge changed. It was removed (run log; its text, with the way back, is in git at `684eabc6`).

`m1.60` ran on dev, staging and prod on 2026-12-23 via `deploy-m1.60.sh`, and §1.76 (W-208b) and §1.80 (W-303e) were applied and removed (run
log; their text, with the way back, is in git at `92a7a327`): two Fyers cards corrected, 13 created (52 → 65), seven fund profiles created
(24 → 31), a second seed creating nothing. Dev keeps 15 Fyers charges of April to June 2025 as they were priced (ADR-32).

`m1.62` ran on dev, staging and prod on 2026-12-23 via `deploy-m1.62.sh`, and §1.77 (W-540q6) was applied and removed (run log; its text, with the way
back, is in git at `328dabc0`): the same 45 company events on each, wrong dates corrected, staging's test entry deleted, 4,455 rows in the review list.
Prod's load outlived its 15-minute sign-in, so a second, shorter run added the last file.

`m1.66` ran on dev, staging and prod on 2026-12-24 via `deploy-m1.66.sh`, and §1.78 (W-540q9) was applied and removed (run log; its text, with the way
back, is in git at `5b68f966`): five Zerodha cards applied, 16 cards created (65 → 81), a second seed creating nothing, no recorded charge changed.

## 2. On every start — automatic; confirm in the log

| # | Item / decision | What happens at startup | Check | If it fails |
|---|---|---|---|---|
| 2.1 | **W-079a** (D-210), **W-088s** (D-268) | `TaxEngineConfig` compiles every year in `rulepacks/shipped-years.json` (**2025-26, 2026-27**) and verifies each against its lock (`rulepacks/<year>.lock.json`) | The app starts. There is no database step: the rule packs ship in the JAR | **The boot stops** with a lock mismatch. Nothing reaches a database. Deploy the previous build; never edit a lock in place |
| 2.2 | Charge engine (ADR-27) | `ChargeReadinessAuditor` counts the rate cards | Grep the log for `NO RATE CARDS`. Expected on a database never seeded (prod today) until the seed (`POST /api/v1/admin/charges/seed`; the full steps are §1B of `docs-history-m2`) runs; `Charges engine ready: N rate card(s) on file` otherwise | Seed before anyone trades (§1B of `docs-history-m2`) |
| 2.3 | Flyway (W-337b, D-963) | Applies any new script in `db/migration/<module>/`, each to the schema it names (its module's, since V25, W-399), with Flyway's history in `wealthlens`; then Hibernate checks the schema | The log names the version, `Current version of schema "wealthlens": <n>` or `Successfully applied … now at version v<n>` | **The start stops.** Read the error; a new script's precheck in §1 says what to look for |

---

## 3. On demand — a shipped rate card or scheme profile changed (W-221, D-1180; W-221a, D-1380)

**When.** A release carries a changed file under `src/main/resources/data/charges/` (a corrected card, or a new generation,
which also edits the old card's `endDate`) or under `src/main/resources/data/charges/instruments/` (a corrected scheme
profile), on a database that was seeded before it. The commit that changes a card adds a §1 entry naming its cards and pointing here.
**Who:** the owner, with `$ADMIN_TOKEN` (§0.1.2). The seed never overwrites a stored card or profile; this applies one, by code.

1. **Read the drift** (read-only): `curl -s -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/charges/charge-schedules/drift"`.
   Expected: exactly the cards the §1 entry names. Anything else: stop and bring the output back.
2. **Back up each named card** (one file per card; `CODE` the card's code):

   ```zsh
   PSQL <<< "\copy (SELECT * FROM charge_schedules WHERE schedule_code = 'CODE') TO '/w/charge-schedule-CODE.csv' CSV HEADER"
   ```

   Expected: `COPY 1`, and `charge-schedule-CODE.csv` is in your folder. A rate card holds no personal data; still delete the file once the run log has the result.
3. **Apply.** For a new generation, apply the **old** card first (its file now carries the end date), then seed the new one
   (`POST /api/v1/admin/charges/seed`), so the two never overlap. For a correction, apply the card:

   ```zsh
   curl -s -X PUT -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/charges/charge-schedules/CODE/shipped"
   ```

   Expected: `differingFields` lists what the §1 entry says changed. A 400 naming two cards means the change would overlap a stored
   card: stop, nothing was written.
4. **Read the drift again**: expected `[]` for the applied cards.

**Scheme (instrument) profiles (W-221a).** A release may also carry a changed file under
`src/main/resources/data/charges/instruments/`. The same read-back-up-apply-read sequence applies, keyed by the scrip and
the day its version took effect (`STOCKCODE` and `YYYY-MM-DD`):

1. **Read the drift** (read-only):
   `curl -s -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/charges/instrument-profiles/drift"`.
   Expected: exactly the profiles the §1 entry names. Anything else: stop and bring the output back.
2. **Back up each named profile**:

   ```zsh
   PSQL <<< "\copy (SELECT * FROM charge_instruments WHERE stock_code = 'STOCKCODE' AND start_date = 'YYYY-MM-DD') TO '/w/charge-instrument-STOCKCODE.csv' CSV HEADER"
   ```

3. **Apply**:

   ```zsh
   curl -s -X PUT -H "Authorization: Bearer $ADMIN_TOKEN" "$BASE/api/v1/admin/charges/instrument-profiles/STOCKCODE/shipped?startDate=YYYY-MM-DD"
   ```

   Expected: `differingFields` lists what the §1 entry says changed. A 400 means no shipped file or no stored profile matches the
   scrip and day: stop, nothing was written.
4. **Read the drift again**: expected `[]` for the applied profiles.

**A second run is safe:** an applied card or profile answers `"differingFields":[]` and writes nothing. **Trades already priced keep
their charges** (ADR-32). **Way back:** restore the stored card or profile from its backup:

```zsh
PSQL <<'SQL'
CREATE TEMP TABLE restore_card (LIKE charge_schedules);
\copy restore_card FROM '/w/charge-schedule-CODE.csv' CSV HEADER
DELETE FROM charge_schedules WHERE schedule_code = 'CODE';
INSERT INTO charge_schedules SELECT * FROM restore_card;
SQL
```

```zsh
PSQL <<'SQL'
CREATE TEMP TABLE restore_instrument (LIKE charge_instruments);
\copy restore_instrument FROM '/w/charge-instrument-STOCKCODE.csv' CSV HEADER
DELETE FROM charge_instruments WHERE stock_code = 'STOCKCODE' AND start_date = 'YYYY-MM-DD';
INSERT INTO charge_instruments SELECT * FROM restore_instrument;
SQL
```

then restart the app, wait 5 minutes, or call any publish, so the resolver's cache forgets the applied card or profile.

---

## 4. On demand — open or close registration on a host (W-972, D-1936)

**When.** On a host people can reach, such as the testers' app on Render: open it while the people invited sign up, then close it. **Who:** the owner. No database step; the laptop, dev, staging and prod stay open as
they are.

1. Set the environment variable `APP_AUTH_REGISTRATION_OPEN` to `true` (open) or `false` (closed) and start the app again. The image `fast` is closed when the variable is not set; every other image is open.
2. **Check.** Closed, this answers 400 with `REGISTRATION_CLOSED` and stores nothing:

   ```zsh
   curl -sS -X POST -H "Content-Type: application/json" -d '{"email":"check@example.com","password":"a-long-enough-password","privacyNoticeVersion":"none"}' "$BASE/api/v1/public/auth/register"
   ```

   Open, the same call answers 400 with `PRIVACY_NOTICE_CHANGED` and stores nothing either.

Running it again is safe. The way back is the other value.

---

## 5. On demand — the testers' app on Render, on dev's database (W-971, D-1938)

**What it is.** The image `tperamasani/wealthlens:fast` on Render's free plan, for two or three testers, using dev's database. It is the app's API and the privacy page only: no website is hosted with it. **Who:** the owner. Render's screens were
read in its documentation on 2027-01-01, not tried.

**Know before.** Dev holds real trades, and this puts a sign-in to them on the internet. A start with a newer image applies its migrations to dev. Only one free web service can stay awake all month (744 of 750 free hours).

### 5.1 Before the first start · once

1. See who can sign in to dev (`PSQL` as in §0.2, with dev's row):

   ```zsh
   PSQL <<< "SELECT email, roles, last_signed_in_at FROM identity.user_details ORDER BY email;"
   ```

   Give every account you keep a password used nowhere else, `SUPER_USER` first, with the app on your laptop: `PUT /api/v1/me/auth/password`.
2. Make the settings file for Render from dev's. It gets a signing key of its own, and registration starts closed:

   ```zsh
   (umask 077
   source ~/wealthlens-runs/dev.env
   print -rl -- "DATABASE_URL=$DATABASE_URL" "DATABASE_USERNAME=$DATABASE_USERNAME" "DATABASE_PASSWORD=$DATABASE_PASSWORD" \
     "PRIVACY_CONTACT=$PRIVACY_CONTACT" "JWT_SECURITY_KEY=$(openssl rand -base64 32)" "PORT=8080" \
     "APP_AUTH_REGISTRATION_OPEN=false" > ~/wealthlens-runs/render.env
   )
   cut -d= -f1 ~/wealthlens-runs/render.env
   ```

   Expect the seven names and no value. The file holds dev's password: keep it in that folder only. A second run makes a new key, which matters only if it is imported again: everyone then signs in again.

### 5.2 Make the service · once

1. Render's dashboard: **New > Web Service > Existing Image**, image `docker.io/tperamasani/wealthlens:fast`, a region near you (Singapore is offered), compute plan **Free**.
2. Environment variables: **Add variable > Import from .env**, the file `render.env`. `PORT` is needed: Render expects 10000 and the app listens on 8080.
3. Deploy. The start takes about 70 seconds. In the log, Flyway's current version is dev's own and no migration runs, unless this image is newer than dev.
4. Check, with the address Render gives:

   ```zsh
   BASE=https://YOUR-APP.onrender.com
   curl -sS "$BASE/api/v1/public/settings/time-zone"
   ```

   Expect `Asia/Kolkata` in the answer. Then §4's check: `REGISTRATION_CLOSED`.

If the log says the database cannot be reached, see whether dev's Aiven service allows only listed addresses.

### 5.3 Keep it awake · once

At uptimerobot.com (free: a check every 5 minutes, read 2027-01-01) add an **HTTP(s)** monitor for `https://YOUR-APP.onrender.com/api/v1/public/settings/time-zone`, every 5 minutes. Render lets a free service sleep after 15 minutes without a call.
The monitor also tells you when the app is down.

### 5.4 Let the testers in · once for each group

1. Open registration: on Render set `APP_AUTH_REGISTRATION_OPEN` to `true`, **Save and deploy**.
2. Each tester runs this with their own email and a password of 15 to 64 characters, after reading `https://YOUR-APP.onrender.com/privacy`:

   ```zsh
   BASE=https://YOUR-APP.onrender.com
   read "EMAIL?Email: "
   read -s "PASSWORD?Password: "; echo
   VERSION=$(curl -sS "$BASE/api/v1/public/privacy/rights" | jq -r .version)
   jq -n --arg e "$EMAIL" --arg p "$PASSWORD" --arg v "$VERSION" '{email: $e, password: $p, privacyNoticeVersion: $v}' | curl -sS -o /dev/stdout -w '%{http_code}\n' -X POST -H "Content-Type: application/json" -d @- "$BASE/api/v1/public/auth/register"
   unset PASSWORD
   ```

   Expect `201`.
3. Close it: set the variable back to `false`, **Save and deploy**, and run §4's check.

### 5.5 Update it · each time the testers should get newer work

1. If `master` brings a migration or an entry in §1 that dev has not had, do that release on dev first, its backup included. The image would otherwise apply the migration by itself.
2. Merge, never rebase:

   ```zsh
   cd ~/IdeaProjects/wealthlens
   git fetch origin && git switch deploy/render && git pull --ff-only && git merge origin/master && git push && git switch master
   ```

   The workflow "Build the fast image" must end green; a red one publishes nothing and the testers keep what they have.
3. On Render: **Manual Deploy**, the latest image. Render does not take a new image by itself.

If the laptop has moved dev to a newer schema, update this app too: an older image may not start on it.

**Way back.** To stop: suspend the service on Render and delete the monitor; dev keeps its data and the testers' accounts. For an earlier image: set the service's image to its `fast-sha-…` tag, which starts only while dev's schema still suits it.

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
| 2026-12-06 | dev | start `m1.25` (a40d9850, PR #116; no migration): §2, `deploy-m1.25.sh` | owner | dump `dev-pre-m1.25.dump` 160169 B; before v41, failed 0, auth 3, brokercharges 8, corporate 3, portfolio 10, shared 7, taxplanning 26, wealthlens 1; Flyway current 41, no migration (05:55:34 UTC); §2.2 `Charges engine ready: 40 rate card(s)`; after: v41, past v41 0, failed 0, same tables, pool 3 (3 other JDBC connections open before the start, not the app's), sign-in 200 — OK |
| 2026-12-06 | staging | start `m1.25` (a40d9850, PR #116; no migration): §2, `deploy-m1.25.sh` | owner | dump `staging-pre-m1.25.dump` 245399 B; before v41, failed 0, same tables; Flyway current 41, no migration (05:58:49 UTC); §2.2 `Charges engine ready: 39 rate card(s)`; after: v41, past v41 0, failed 0, same tables, pool 3, sign-in 200 — OK |
| 2026-12-06 | prod | start `m1.25` (a40d9850, PR #116; no migration): §2, `deploy-m1.25.sh` | owner | dump `prod-pre-m1.25.dump` 243641 B; before v41, failed 0, same tables; Flyway current 41, no migration (06:01:24 UTC); §2.2 `Charges engine ready: 39 rate card(s)`; after: v41, past v41 0, failed 0, same tables, pool 3, sign-in 200 — OK |
| 2026-12-06 | prod | §1.31 step 3 for the owner's login, `holders-m1.25.sh` (W-510) | owner | dry run legacy 3, rebuilt 3, differences none; run written (the three years kept as stored, naming the own holder); rows without a holder 0, outsourced on own 0, skipped 0, refused 0 — OK; §1.31 now logged for every database |
| 2026-12-07 | dev | start `m1.26` (66669eaa, PR #117; V42, V43): §1.33 – §1.37 steps 1 and 2, §2, `deploy-m1.26.sh` | owner | dump `dev-pre-m1.26.dump` 194265 B; before v41, failed 0, auth 3, brokercharges 8, corporate 3, portfolio 10, shared 7, taxplanning 26, wealthlens 1; §1.33 rows without a holder 0; §1.37 holders named twice none; §1.34 none; §1.35 none; §1.36 rows 0, neither 0; Flyway current 41, applied 2 → v43 (15:29:43 UTC, 0.618s); §2.2 `Charges engine ready: 40 rate card(s)`; after: v43, past v41 2, failed 0, §1.33 `account_holder_id` nullable NO, dropped columns 0; §1.37 index as expected; §1.34 – §1.36 same as before; same tables; pool 3 (3 other JDBC connections open before the start, not the app's), sign-in 200 — OK |
| 2026-12-07 | staging | start `m1.26` (66669eaa, PR #117; V42, V43): §1.33 – §1.37 steps 1 and 2, §2, `deploy-m1.26.sh` | owner | dump `staging-pre-m1.26.dump` 245583 B; before v41, failed 0, same tables as dev; §1.33 rows without a holder 0; §1.37 holders named twice none; §1.34 none; §1.35 none; §1.36 rows 0, neither 0; Flyway current 41, applied 2 → v43 (15:41:19 UTC, 0.774s); §2.2 `Charges engine ready: 39 rate card(s)`; after: v43, past v41 2, failed 0, §1.33 `account_holder_id` nullable NO, dropped columns 0; §1.37 index as expected; §1.34 – §1.36 same as before; same tables; pool 3, sign-in 200 — OK |
| 2026-12-07 | prod | start `m1.26` (66669eaa, PR #117; V42, V43): §1.33 – §1.37 steps 1 and 2, §2, `deploy-m1.26.sh` | owner | dump `prod-pre-m1.26.dump` 244174 B; before v41, failed 0, same tables as dev; §1.33 rows without a holder 0; §1.37 holders named twice none; §1.34 none; §1.35 none; §1.36 rows 0, neither 0; Flyway current 41, applied 2 → v43 (16:08:10 UTC, 0.634s); §2.2 `Charges engine ready: 39 rate card(s)`; after: v43, past v41 2, failed 0, §1.33 `account_holder_id` nullable NO, dropped columns 0; §1.37 index as expected; §1.34 – §1.36 same as before; same tables; pool 3, sign-in 200 — OK; m1.26 now on every database |
| 2026-12-08 | dev | start `m1.27` (e6b33b51, PR #118; V44 – V46): §1.38 – §1.40, `deploy-m1.27.sh` (W-536) | owner | first run: dump `dev-pre-m1.27.dump` (v43), v43 → v46 (18:03:23 UTC), then STOP at §1.3: INE885A01032 already named `AMARA RAJA ENERGY MOB LTD` (0 trades), nothing registered. Rerun (accepts v46; dump retaken at v46, same data): fold `AMARA RAJA ENERGY MOB LTD` → ARE&M 1 → 0 rows (its ISIN moved); ISINs created 4 (registry 4 → 8); fill transactions 8, assets 8, outcomes 0 → 0 each; codes without an ISIN 5 → 0; same tables; pool 3, sign-in 200 — OK |
| 2026-12-08 | staging | start `m1.27` (e6b33b51, PR #118; V44 – V46): §1.38 – §1.40, `deploy-m1.27.sh` (W-536) | owner | first run: dump `staging-pre-m1.27.dump` 245949 B (v43); 109 codes without an ISIN; TATAMOTORS waiting 0; v43 → v46 (18:17:28 UTC); renames AMARAJABAT → ARE&M 12, BARBEQUE → UFBL 10, TATAMOTORS → TMPV 5, TIPSINDLTD → TIPSMUSIC 3, ZOMATO → ETERNAL 7 rows, each → 0; 9 folds (202 rows with the renames), each → 0; then STOP at §1.3: 401, the 15-minute access token had expired, nothing registered. Rerun (signs in per step; dump retaken after the folds, 251150 B): 14 pairs 200, 0 → 0; ISINs created 101 (0 → 101); fill transactions 659, assets 431, outcomes 130 → 0 each; codes 101 → 0; pool 3, sign-in 200 — OK |
| 2026-12-08 | prod | start `m1.27` (e6b33b51, PR #118; V44 – V46): §1.38 – §1.40, `deploy-m1.27.sh` (W-536) | owner | first run STOP before the start: code `MOTHERSON ` (trailing space; 3 trades, 2 outcomes) not in the release's files, nothing started. Rerun: dump `prod-pre-m1.27.dump` 244517 B (v43); 122 codes, all registered or folded by the release; TATAMOTORS waiting 0; v43 → v46 (18:59:28 UTC); 5 renames, 19 folds (with `MOTHERSON ` → MOTHERSON 5), 289 rows, each → 0; ISINs created 105 (0 → 105); fill transactions 788, assets 518, outcomes 163 → 0 each; codes 122 → 0; same tables; pool 3, sign-in 200 — OK; m1.27 now on every database; §1.38 – §1.40 logged everywhere (removals W-528, W-529, W-535) |
| 2026-12-09 | prod | §1.41 (W-537, D-1313): two buys stored twice, deleted, their lots restored | owner | check before: lots FMCG 3.74 `[…7ff1,…33bc]`, Quant 7.06 `[…7fef,…33bd]`, sell lists `[]`; repeats 2, charges 0, outcomes 0, P&L rows 0. Backup `prod-w537-transactions.csv` and `prod-w537-assets.csv`, COPY 2 each, 3 lines each. DEDUPE: `DELETE 2`. Check after: FMCG 1.87 `[…7ff1]`, Quant 3.53 `[…7fef]`, sell lists `[]`; repeats 0, charges 0, outcomes 0, P&L rows 0 — OK; both backups to be deleted (that account's trades); §1.41 logged on prod (removal W-538) |
| 2026-12-11 | dev | start `m1.28` (eadf0aad, PR #119; V47): §1.42, `deploy-m1.28.sh` | owner | dump `dev-pre-m1.28.dump` 277850 B; V47 already applied before the start: `installed_on` 2026-12-11 10:41:51 UTC, `success` t (read in `flyway_schema_history`), about an hour before this run, by a start not from this script; cause not recorded (v47 → v47, past v46 1); failed 0 → 0; §1.42 before: assets 0, trade_outcomes 0, transactions 0; after: the three `*_security_isin_check` constraints validated; same tables; pool 3, sign-in 200 — OK |
| 2026-12-11 | staging | start `m1.28` (eadf0aad, PR #119; V47): §1.42, `deploy-m1.28.sh` | owner | dump `staging-pre-m1.28.dump` 263379 B (v46); §1.42 before: assets 0, trade_outcomes 0, transactions 0; v46 → v47 (12:06:18 UTC, 0.189 s), past v46 1, failed 0 → 0; after: the three `*_security_isin_check` constraints validated; same tables; pool 3, sign-in 200 — OK |
| 2026-12-11 | prod | start `m1.28` (eadf0aad, PR #119; V47): §1.42, `deploy-m1.28.sh` | owner | dump `prod-pre-m1.28.dump` 262523 B (v46); §1.42 before: assets 0, trade_outcomes 0, transactions 0; v46 → v47 (12:13:00 UTC, 0.287 s), past v46 1, failed 0 → 0; after: the three `*_security_isin_check` constraints validated; same tables; pool 3, sign-in 200 — OK; m1.28 now on every database; §1.42 logged everywhere (removal W-539) |
| 2026-12-12 | dev | start `m1.29` (b71fcd9d, PR #120; V48 – V50): §1.43 – §1.46, `deploy-m1.29.sh` | owner | dump `dev-pre-m1.29.dump` 284782 B (v47); §1.43 before: held_trades 0, temporary_tx 0; §1.44 before: watermark 0, expected 0; §1.45 before: DEMERGER 1, STOCK_SPLIT 1, demerger_child_rows 1 → expected legs 3; v47 → v50 (06:52:48 UTC, 0.564 s), past v47 3, failed 0 → 0; tables: corporate 3 → 5, portfolio 10 → 11; after: §1.43 pending 0/0, temp 0; §1.44 applied 0/0, watermark 0; §1.45 legs 3/3 (`TO_INSTRUMENT=3`), 4 date columns present; §1.46 dry run: 4 users, 0 diffs (0 v2Only, 0 NOT_REPLAYED); pool 3, sign-in 200 — OK |
| 2026-12-12 | staging | start `m1.29` (b71fcd9d, PR #120; V48 – V50): §1.43 – §1.46, `deploy-m1.29.sh` | owner | dump `staging-pre-m1.29.dump` 264611 B (v47); §1.43 before: held_trades 0, temporary_tx 0; §1.44 before: watermark 10, expected 10; §1.45 before: BONUS 4, DEMERGER 3, NAME_OR_SYMBOL_CHANGE 5, demerger_child_rows 3 → expected legs 15; v47 → v50 (07:07:42 UTC, 0.811 s), past v47 3, failed 0 → 0; tables: corporate 3 → 5, portfolio 10 → 11; after: §1.43 pending 0/0, temp 0; §1.44 applied 10/10, watermark 10; §1.45 legs 15/15 (`TO_INSTRUMENT=15`), 4 date columns present; §1.46 dry run: 14 users, 191 diffs across 2 users (both `totalPages=1`; script printed `totalElements=0` for `.page.totalElements`, fixed before prod): `pthirumalayadav@gmail.com` 127 (0 V2 `LOT`/`OUTCOME`, 14 `NOT_REPLAYED` incl. 3 v2Only demerger children `KWIL`×2, `TMCV`), `rajtest1@gmail.com` 64 (0 V2, 2 `NOT_REPLAYED`); 5 `NOT_REPLAYED` are `NAME_OR_SYMBOL_CHANGE`, 11 are missing applied-action ledger rows; pool 3, sign-in 200 — OK |
| 2026-12-12 | prod | start `m1.29` (b71fcd9d, PR #120; V48 – V50): §1.43 – §1.46, `deploy-m1.29.sh` | owner | dump `prod-pre-m1.29.dump` 263750 B (v47); §1.43 before: held_trades 0, temporary_tx 0; §1.44 before: watermark 11, expected 11; §1.45 before: BONUS 4, DEMERGER 2, NAME_OR_SYMBOL_CHANGE 5, demerger_child_rows 2 → expected legs 13; v47 → v50 (07:13:51 UTC, 1.842 s), past v47 3, failed 0 → 0; tables: corporate 3 → 5, portfolio 10 → 11; after: §1.43 pending 0/0, temp 0; §1.44 applied 11/11, watermark 11; §1.45 legs 13/13 (`TO_INSTRUMENT=13`), 4 date columns present; §1.46 dry run: 12 users, 238 diffs across 2 users (both `totalPages=1`): `pthirumalayadav@gmail.com` 174 (0 V2 `LOT`/`OUTCOME`, 14 `NOT_REPLAYED` incl. 3 v2Only demerger children `KWIL`×2, `TMCV`), `mokkapalliprudviraj@gmail.com` 64 (0 V2, 2 `NOT_REPLAYED`); same two findings as staging placed as W-545 (`NAME_OR_SYMBOL_CHANGE` no-op in replay) and W-546 (missing `applied_corporate_actions` ledger rows for 11 keys); pool 3, sign-in 200 — OK; m1.29 now on every database; §1.43 – §1.46 logged everywhere (removals W-541 – W-544) |
| 2026-12-13 | dev | start `m1.30` (6e7b4759, PR #121; V51 – V53): §1.47 – §1.50, `deploy-m1.30.sh` | Claude, at the owner's word | dump `dev-pre-m1.30.dump` 320372 B (v50); §1.48 before: waiting 0 (also read on m1.29 by `precheck-m1.30-1.48.sh`); v50 → v53 (06:06:55 UTC, 0.285 s), past v50 3, failed 0 → 0; tables: portfolio 11 → 12; after: §1.47 `holding_corrections` 14 columns, `holding_correction_user_idx`, 0 rows; §1.49 `holdings_changed` text, nullable; §1.50 `source_lot_id` varchar, nullable, 0 linked; §1.48 waiting 0; pool 3, sign-in 200; read-only rebuild dry run: 4 users, 0 differences, 0 `NOT_REPLAYED` — OK |
| 2026-12-13 | staging | start `m1.30` (6e7b4759, PR #121; V51 – V53): §1.47 – §1.50, `deploy-m1.30.sh` | Claude, at the owner's word | dump `staging-pre-m1.30.dump` 276692 B (v50); §1.48 before: waiting 0 (also read on m1.29 by `precheck-m1.30-1.48.sh`); v50 → v53 (06:13:41 UTC, 0.216 s), past v50 3, failed 0 → 0; tables: portfolio 11 → 12; after: §1.47 `holding_corrections` 14 columns, `holding_correction_user_idx`, 0 rows; §1.49 `holdings_changed` text, nullable; §1.50 `source_lot_id` varchar, nullable, 0 linked; §1.48 waiting 0; pool 3, sign-in 200; read-only rebuild dry run: 14 users, 251 differences, all on keys with a V1 or flowless trade (0 V2-only), 0 `NOT_REPLAYED` (m1.29: 191, 16) — OK |
| 2026-12-13 | prod | start `m1.30` (6e7b4759, PR #121; V51 – V53): §1.47 – §1.50, `deploy-m1.30.sh` | Claude, at the owner's word | dump `prod-pre-m1.30.dump` 275687 B (v50); §1.48 before: waiting 0 (also read on m1.29 by `precheck-m1.30-1.48.sh`); v50 → v53 (06:22:17 UTC, 0.835 s), past v50 3, failed 0 → 0; tables: portfolio 11 → 12; after: §1.47 `holding_corrections` 14 columns, `holding_correction_user_idx`, 0 rows; §1.49 `holdings_changed` text, nullable; §1.50 `source_lot_id` varchar, nullable, 0 linked; §1.48 waiting 0; pool 3, sign-in 200; read-only rebuild dry run: 12 users, 272 differences, all on keys with a V1 or flowless trade (0 V2-only), 0 `NOT_REPLAYED`; m1.30 now on every database; §1.47, §1.49, §1.50 logged everywhere and removed (W-554, D-1359); §1.48 logged everywhere, removed with W-540m — OK |
| 2026-12-13 | dev | start `m1.31` (557ced88, PR #122; V54, V55): §1.51 – §1.53, `deploy-m1.31.sh` | Claude, at the owner's word | dump `dev-pre-m1.31.dump` 323063 B (v53); waiting 0; v53 → v55, past v53 2, failed 0 → 0; tables: portfolio 12 → 13; §1.52 `trade_nature` varchar and `product` text, nullable, on `transactions` and `pending_trades`, 0 natured; §1.53 `voided_at` timestamp nullable, `trade_amendment_transaction_idx` and `trade_amendment_user_idx`, 0 voided, 0 amendments; §1.51 skipped (no Bajaj Auto trade); pool 3, sign-in 200; read-only rebuild dry run: 4 users, 0 differences — OK |
| 2026-12-13 | staging | start `m1.31` (557ced88; V54, V55): §1.51 – §1.53, `deploy-m1.31.sh` | Claude, at the owner's word | dump `staging-pre-m1.31.dump` 279853 B (v53); waiting 0; v53 → v55, past v53 2, failed 0 → 0; portfolio 12 → 13; §1.52 and §1.53 as on dev, 0 natured, 0 voided, 0 amendments; pool 3, sign-in 200; dry run: 14 users, 251 differences, 0 V2-only, 0 `NOT_REPLAYED`; **§1.51 refused**: `POST /api/v1/admin/corporate-actions` 400, nothing stored (`validateCorporateActionData` required an ex-date; W-561) — CHECK |
| 2026-12-13 | prod | start `m1.31` (557ced88; V54, V55): §1.51 – §1.53, `deploy-m1.31.sh` | Claude, at the owner's word | dump `prod-pre-m1.31.dump` 278526 B (v53); waiting 0; v53 → v55, past v53 2, failed 0 → 0; portfolio 12 → 13; §1.52 and §1.53 as on dev, 0 natured, 0 voided, 0 amendments; pool 3, sign-in 200; dry run: 12 users, 272 differences, 0 V2-only, 0 `NOT_REPLAYED`; **§1.51 refused** as on staging; m1.31 now on every database; §1.52, §1.53 logged everywhere and removed (D-1370); §1.51 waits for m1.31.1 — CHECK |
| 2026-12-13 | staging | start `m1.31.1` (0f9dd2cb, PR #123; W-561, no migration): §1.51, `deploy-m1.31.1.sh` | Claude, at the owner's word | dump `staging-pre-m1.31.1.dump` 283350 B (v55); rerun path, v55 → v55, failed 0; §1.51 `POST /api/v1/admin/corporate-actions` 200: one `BUYBACK` `BAJAJ-AUTO`, window 2024-03-06 / 2024-03-13 / 2024-03-20, `action_price` 10000, leg `CASH_PER_UNIT` 10000; pool 3, sign-in 200; dry run: 14 users, 251 differences, 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-13 | prod | start `m1.31.1` (0f9dd2cb; W-561, no migration): §1.51, `deploy-m1.31.1.sh` | Claude, at the owner's word | dump `prod-pre-m1.31.1.dump` 282131 B (v55); rerun path, v55 → v55, failed 0; §1.51 200: one `BUYBACK` `BAJAJ-AUTO` as on staging; pool 3, sign-in 200; dry run: 12 users, 272 differences, 0 V2-only, 0 `NOT_REPLAYED`; m1.31.1 on staging and prod (dev stays m1.31: no Bajaj Auto trade, W-561 changes nothing it uses); §1.51 logged everywhere it applies and removed (W-559, D-1372) — OK |
| 2026-12-14 | dev | start `m1.32` (8dfa2793, PR #124; V56, V57): §1.54, `deploy-m1.32.sh` | owner (scripted) | dump `dev-pre-m1.32.dump` 378653 B (v55); waiting 0; v55 → v57 (0.539 s), past v55 2, failed 0 → 0; tables: portfolio 13 → 14; V56 `security_movements` 22 cols, 2 indexes (`security_movement_user_idx`, `security_movement_user_stock_idx`), 0 rows; V57 `allotment_or_transfer_date` `date YES`; §1.54 missing 0; W-221a instrument-profiles drift 0 (HTTP 200); Charges engine ready: 40 rate cards; pool 3, sign-in 200; dry run: 4 users, 0 differences, 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-14 | staging | start `m1.32` (8dfa2793, PR #124; V56, V57): §1.54, `deploy-m1.32.sh` | owner (scripted) | dump `staging-pre-m1.32.dump` 284574 B (v55); waiting 0; v55 → v57 (0.363 s), past v55 2, failed 0 → 0; portfolio 13 → 14; V56/V57 as on dev (0 rows); §1.54 missing 0; W-221a drift 0 (HTTP 200); Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run: 14 users, 251 differences, 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-14 | prod | start `m1.32` (8dfa2793, PR #124; V56, V57): §1.54, `deploy-m1.32.sh` | owner (scripted) | dump `prod-pre-m1.32.dump` 283421 B (v55); waiting 0; v55 → v57 (0.852 s), past v55 2, failed 0 → 0; portfolio 13 → 14; V56/V57 as on dev (0 rows); §1.54 missing 0; W-221a drift 0 (HTTP 200); Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run: 12 users, 272 differences, 0 V2-only, 0 `NOT_REPLAYED`; m1.32 now on every database; §1.54 logged everywhere and removed (D-1389) — OK |
| 2026-12-16 | dev | start `m1.33` (04e90c29, PR #126; V58 – V65): §1.55 – §1.58, `deploy-m1.33.sh` | owner | dump `dev-pre-m1.33.dump` 437900 B (v57); waiting 0; lots with unreadable buy ids 0; §1.56 before: none; v57 → v65 (17:50:59 UTC, 0.849 s), past v57 8, failed 0 → 0; tables: corporate 5 → 6, portfolio 14 → 16; new columns and the 4 new indexes as expected; §1.55 missing 0, filled 0; §1.57 missing 0, lots with `available_from` 0; **§1.58: one sale waiting alone** (`BAJAJ-AUTO`, FYERS, 2024-03-19, 1 at ₹10,000; its return buy recorded as a lot by an import before W-583), no pair recorded whole; instrument-profiles drift 0 (HTTP 200); Charges engine ready: 40 rate cards; pool 3, sign-in 200; dry run: 4 users, 0 differences, 0 V2-only, 0 `NOT_REPLAYED` — CHECK for that row only; left as it is, the owner deletes that user's data |
| 2026-12-16 | staging | start `m1.33` (04e90c29, PR #126; V58 – V65): §1.55 – §1.58, `deploy-m1.33.sh` | owner | dump `staging-pre-m1.33.dump` 287922 B (v57); waiting 0; lots with unreadable buy ids 0; §1.56 before: none; v57 → v65 (18:02:02 UTC, 1.400 s), past v57 8, failed 0 → 0; tables: corporate 5 → 6, portfolio 14 → 16; new columns and the 4 new indexes as expected; §1.55 missing 0, filled 0; §1.57 missing 0, lots with `available_from` 0; §1.58 none / none; instrument-profiles drift 0 (HTTP 200); Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run: 14 users, 251 differences, 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-16 | prod | start `m1.33` (04e90c29, PR #126; V58 – V65): §1.55 – §1.58, `deploy-m1.33.sh` | owner | dump `prod-pre-m1.33.dump` 286766 B (v57); waiting 0; lots with unreadable buy ids 0; §1.56 before: none; v57 → v65 (18:11:25 UTC, 2.606 s), past v57 8, failed 0 → 0; tables: corporate 5 → 6, portfolio 14 → 16; new columns and the 4 new indexes as expected; §1.55 missing 0, filled 0; §1.57 missing 0, lots with `available_from` 0; §1.58 none / none; m1.33 now on every database; §1.55 – §1.58 logged everywhere and removed (D-1414); instrument-profiles drift 0 (HTTP 200); Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run: 12 users, 272 differences, 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-18 | dev | start `m1.34` (4b33c8bd, PR #127; W-592a, W-592b; no migration), `deploy-m1.34.sh` | owner (scripted, run twice) | dump `dev-pre-m1.34.dump` 577876 B (v65); pending trades 0; v65 → v65, past v65 0, failed 0; tables unchanged; Charges engine ready: 40 rate cards; pool 3, sign-in 200; dry run: 4 users, 0 differences, 0 V2-only, 0 `NOT_REPLAYED` — OK; the owner's 40-row Fyers file then took ~55 s (m1.33 had been timed at 44 s on another day), so m1.34 went no further (W-594, D-1419) |
| 2026-12-18 | dev | start `m1.34.1` (700ea776, PR #128; W-594; no migration), `deploy-m1.34.1.sh` | owner (scripted) | dump `dev-pre-m1.34.1.dump` 512633 B (v65); pending trades 4 (the owner's m1.34 test import); v65 → v65, past v65 0, failed 0; tables unchanged; Charges engine ready: 40 rate cards; pool 3, sign-in 200; dry run: 4 users, 0 differences, 0 V2-only, 0 `NOT_REPLAYED` — OK; the owner then imported the same files on m1.34.1 and on the m1.33 jar one after the other: 40 rows ~56 s vs ~84 s, 150 rows ~2.5 – 3 min vs ~12 – 15 min, the same result on both (`{RECORDED=36, HELD=4}`, `{RECORDED=130, HELD=20}`) (D-1420) |
| 2026-12-18 | staging | start `m1.34.1` (700ea776, PR #128; W-592a, W-592b, W-594; no migration), `deploy-m1.34.1.sh` | owner (scripted) | dump `staging-pre-m1.34.1.dump` 296773 B (v65); pending trades 0; v65 → v65, past v65 0, failed 0; tables unchanged; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run: 14 users, 251 differences (as at m1.30 – m1.33), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-18 | prod | start `m1.34.1` (700ea776, PR #128; W-592a, W-592b, W-594; no migration), `deploy-m1.34.1.sh` | owner (scripted) | dump `prod-pre-m1.34.1.dump` 295608 B (v65); pending trades 0; v65 → v65, past v65 0, failed 0; tables unchanged; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run: 12 users, 272 differences (as at m1.32, m1.33), 0 V2-only, 0 `NOT_REPLAYED`; m1.34.1 now on every database — OK |
| 2026-12-18 | dev | start `m1.35` (eb827aac, PR #129; W-595, W-593; no migration), `deploy-m1.35.sh` | owner (scripted) | dump `dev-pre-m1.35.dump` 564743 B (v65); pending trades 20 (the owner's m1.34.1 test import); v65 → v65, past v65 0, failed 0; tables unchanged; Charges engine ready: 40 rate cards; pool 3, sign-in 200; dry run: 4 users, 0 differences, 0 V2-only, 0 `NOT_REPLAYED` — OK; the owner then imported the same files on m1.35, the data cleared before each: 40 rows ~27 s (m1.34.1 ~56 s), 150 rows ~42 s after the app sat idle 10 min (13:36:08 → 13:46:18; first row did not stall; m1.34.1 ~2.5 – 3 min), the same results (`{RECORDED=36, HELD=4}`, `{RECORDED=130, HELD=20}`) (D-1423, D-1424) |
| 2026-12-18 | staging | start `m1.35` (eb827aac, PR #129; W-595, W-593; no migration), `deploy-m1.35.sh` | owner (scripted) | dump `staging-pre-m1.35.dump` 297260 B (v65); pending trades 0; v65 → v65, past v65 0, failed 0; tables unchanged; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run: 14 users, 251 differences (as at m1.30 – m1.34.1), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-18 | prod | start `m1.35` (eb827aac, PR #129; W-595, W-593; no migration), `deploy-m1.35.sh` | owner (scripted) | dump `prod-pre-m1.35.dump` 296026 B (v65); pending trades 0; v65 → v65, past v65 0, failed 0; tables unchanged; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run: 12 users, 272 differences (as at m1.32 – m1.34.1), 0 V2-only, 0 `NOT_REPLAYED`; m1.35 now on every database — OK |
| 2026-12-18 | dev | start `m1.36` (f04407d8, PR #130; W-586a, W-586b; V66), `deploy-m1.36.sh` | owner (scripted) | dump `dev-pre-m1.36.dump` 578481 B (v65); pending trades 20 (the owner's test imports); v65 → v66, past v65 1 (V66), failed 0; §1.59 0 of 4 → 4 of 4, all nullable; tables unchanged; Charges engine ready: 40 rate cards; pool 3, sign-in 200; dry run: 4 users, 0 differences, 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-18 | staging | start `m1.36` (f04407d8, PR #130; W-586a, W-586b; V66), `deploy-m1.36.sh` | owner (scripted) | dump `staging-pre-m1.36.dump` 298220 B (v65); pending trades 0; v65 → v66, past v65 1 (V66), failed 0; §1.59 0 of 4 → 4 of 4, all nullable; tables unchanged; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run: 14 users, 251 differences (as at m1.30 – m1.35), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-18 | prod | start `m1.36` (f04407d8, PR #130; W-586a, W-586b; V66), `deploy-m1.36.sh` | owner (scripted) | dump `prod-pre-m1.36.dump` 296951 B (v65); pending trades 0; v65 → v66, past v65 1 (V66), failed 0; §1.59 0 of 4 → 4 of 4, all nullable; tables unchanged; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run: 12 users, 272 differences (as at m1.32 – m1.35), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.36 now on every database, §1.59 removed |
| 2026-12-19 | dev | start `m1.37` (d9e4d1b5, PR #131; V67 – V70), `deploy-m1.37.sh` | owner (scripted) | dump `dev-pre-m1.37.dump` 586554 B; V70 → V70, 4 migrations past V66, 0 failures; §1.60 four of four text columns `NOT NULL`, 0 openings to mark, 0 stated or unknown lots or rows; §1.61 `text YES`; §1.62 and §1.63 tables present, 0 missing valuation candidates; pool 3, sign-in 200; dry run 4 users, 0 differences, 0 V2-only, 0 `NOT_REPLAYED`; script reported `CHECK` because `regclass` returned the visible tables' unqualified names |
| 2026-12-19 | staging | start `m1.37` (d9e4d1b5, PR #131; V67 – V70), `deploy-m1.37.sh` | owner (scripted) | dump `staging-pre-m1.37.dump` 299428 B; V66 → V70, 4 migrations applied, 0 failures; §1.60 four of four text columns `NOT NULL`, 0 openings to mark, 0 stated or unknown lots or rows; §1.61 `text YES`; §1.62 and §1.63 tables present, 0 missing valuation candidates; pool 3, sign-in 200; dry run 14 users, 251 differences (same count as m1.36), 0 V2-only, 0 `NOT_REPLAYED`; script reported `CHECK` for the table-name formatting |
| 2026-12-19 | prod | start `m1.37` (d9e4d1b5, PR #131; V67 – V70), `deploy-m1.37.sh` | owner (scripted) | dump `prod-pre-m1.37.dump` 298098 B; V66 → V70, 4 migrations applied, 0 failures; §1.60 four of four text columns `NOT NULL`, 0 openings to mark, 0 stated or unknown lots or rows; §1.61 `text YES`; §1.62 and §1.63 tables present, 0 missing valuation candidates; pool 3, sign-in 200; dry run 12 users, 272 differences (same count as m1.36), 0 V2-only, 0 `NOT_REPLAYED`; script reported `CHECK` for the table-name formatting |
| 2026-12-20 | dev | start `m1.38` (4f3cbee9, PR #134; W-586e e2 – e4, W-602, W-603; no migration), `deploy-m1.38.sh` | owner (scripted) | dump `dev-pre-m1.38.dump` 650752 B; v70 → v70, 0 past v70, 0 failed; tables unchanged; pending trades 0; §1.64 3 rows before and after — gaps in one FYERS holder's uploads (`8997d41c-…`): 2024-03-20 – 2024-03-31, 2025-03-29 – 2025-04-01, 2025-06-10 – 2026-05-26; the dry run for every user, that holder's included, reports 0 differences, so nothing is held or moved by them now; a later sale across one is held until a file covers it; §1.65 0 rows; Charges engine ready: 40 rate cards; pool 3, sign-in 200; dry run 4 users, 0 differences, 0 V2-only, 0 `NOT_REPLAYED`; script `CHECK` only for the §1.64 rows |
| 2026-12-20 | staging | start `m1.38` (4f3cbee9, PR #134; W-586e e2 – e4, W-602, W-603; no migration), `deploy-m1.38.sh` | owner (scripted) | dump `staging-pre-m1.38.dump` 304966 B; v70 → v70, 0 past v70, 0 failed; tables unchanged; pending trades 0; §1.64 0 rows, §1.65 0 rows, before and after; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run 14 users, 251 differences (same count as m1.36 – m1.37), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-20 | prod | start `m1.38` (4f3cbee9, PR #134; W-586e e2 – e4, W-602, W-603; no migration), `deploy-m1.38.sh` | owner (scripted) | dump `prod-pre-m1.38.dump` 303582 B; v70 → v70, 0 past v70, 0 failed; tables unchanged; pending trades 0; §1.64 0 rows, §1.65 0 rows, before and after; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run 12 users, 272 differences (same count as m1.36 – m1.37), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.38 now on every database, §1.64 and §1.65 removed |
| 2026-12-21 | dev | start `m1.39` (115627c2, PR #135; W-586f, W-586g g1 – g3, W-604 p2 – p3, W-605, W-598, W-606, W-582; V71), `deploy-m1.39.sh` | owner (scripted) | dump `dev-pre-m1.39.dump` 673688 B; v70 → v71, V71 applied in 0.215 s, 1 past v70, 0 failed; tables unchanged; pending trades 0; §1.66 0 → 3 `previous_owner_acquisition` columns, 3 nullable; open-in-view warnings 0; Charges engine ready: 40 rate cards; pool 3, sign-in 200; dry run 4 users, 0 differences (expected 0), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-21 | staging | start `m1.39` (115627c2, PR #135; W-586f, W-586g g1 – g3, W-604 p2 – p3, W-605, W-598, W-606, W-582; V71), `deploy-m1.39.sh` | owner (scripted) | dump `staging-pre-m1.39.dump` 305312 B; v70 → v71, V71 applied in 0.325 s, 1 past v70, 0 failed; tables unchanged; pending trades 0; §1.66 0 → 3 `previous_owner_acquisition` columns, 3 nullable; open-in-view warnings 0; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run 14 users, 251 differences (same count as m1.36 – m1.38), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-21 | prod | start `m1.39` (115627c2, PR #135; W-586f, W-586g g1 – g3, W-604 p2 – p3, W-605, W-598, W-606, W-582; V71), `deploy-m1.39.sh` | owner (scripted) | dump `prod-pre-m1.39.dump` 303632 B; v70 → v71, V71 applied in 0.428 s, 1 past v70, 0 failed; tables unchanged; pending trades 0; §1.66 0 → 3 `previous_owner_acquisition` columns, 3 nullable; open-in-view warnings 0; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run 12 users, 272 differences (same count as m1.36 – m1.38), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.39 now on every database, §1.66 removed |
| 2026-12-21 | dev | start `m1.40` (cea53a62, PR #136; W-599, W-600, W-601 ruling (d); V72), `deploy-m1.40.sh` | owner (scripted) | dump `dev-pre-m1.40.dump` 673866 B; v71 → v72, V72 applied in 0.166 s, 1 past v71, 0 failed; portfolio 18 → 19 tables, others unchanged; pending trades 0; §1.67 no table → `instrument_business_trusts`, 0 rows; open-in-view warnings 0; Charges engine ready: 40 rate cards; pool 3, sign-in 200; dry run 4 users, 0 differences (expected 0), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-21 | staging | start `m1.40` (cea53a62, PR #136; W-599, W-600, W-601 ruling (d); V72), `deploy-m1.40.sh` | owner (scripted) | dump `staging-pre-m1.40.dump` 306579 B; v71 → v72, V72 applied in 0.216 s, 1 past v71, 0 failed; portfolio 18 → 19 tables, others unchanged; pending trades 0; §1.67 no table → `instrument_business_trusts`, 0 rows; open-in-view warnings 0; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run 14 users, 251 differences (same count as m1.36 – m1.39), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-21 | prod | start `m1.40` (cea53a62, PR #136; W-599, W-600, W-601 ruling (d); V72), `deploy-m1.40.sh` | owner (scripted) | dump `prod-pre-m1.40.dump` 304829 B; v71 → v72, V72 applied in 0.298 s, 1 past v71, 0 failed; portfolio 18 → 19 tables, others unchanged; pending trades 0; §1.67 no table → `instrument_business_trusts`, 0 rows; open-in-view warnings 0; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run 12 users, 272 differences (same count as m1.36 – m1.39), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.40 now on every database, §1.67 removed |
| 2026-12-22 | dev | start `m1.41` (072c1b52, PR #137; W-607, W-590, W-581, W-608; V73), `deploy-m1.41.sh` | owner (scripted) | dump `dev-pre-m1.41.dump` 676140 B; v72 → v73, V73 applied in 0.116 s, 1 past v72, 0 failed; tables unchanged; pending trades 0; V73 columns 0 → 2, key and check 2; §1.68, §1.69: 2018-01-31 rows 0 → 33 (BSE 16, NAV 2, NSE 15), hand-entered 0 → 0, seed 200 in 1.0 s, 15607 ISINs unregistered, second seed created 0; copy `dev-instrument-valuations-pre-m1.41.csv` (0 rows); open-in-view warnings 0; Charges engine ready: 40 rate cards; pool 3, sign-in 200; dry run 4 users, 0 differences (expected 0), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-22 | staging | start `m1.41` (072c1b52, PR #137; W-607, W-590, W-581, W-608; V73), `deploy-m1.41.sh` | owner (scripted) | dump `staging-pre-m1.41.dump` 309431 B; v72 → v73, V73 applied in 0.042 s, 1 past v72, 0 failed; tables unchanged; pending trades 0; V73 columns 0 → 2, key and check 2; §1.68, §1.69: 2018-01-31 rows 0 → 80 (BSE 36, NAV 9, NSE 35), hand-entered 0 → 0, seed 200 in 1.9 s, 15580 ISINs unregistered, second seed created 0; copy `staging-instrument-valuations-pre-m1.41.csv` (0 rows); open-in-view warnings 0; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run 14 users, 251 differences (same count as m1.36 – m1.40), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-22 | prod | start `m1.41` (072c1b52, PR #137; W-607, W-590, W-581, W-608; V73), `deploy-m1.41.sh` | owner (scripted) | dump `prod-pre-m1.41.dump` 307630 B; v72 → v73, V73 applied in 0.164 s, 1 past v72, 0 failed; tables unchanged; pending trades 0; V73 columns 0 → 2, key and check 2; §1.68, §1.69: 2018-01-31 rows 0 → 83 (BSE 37, NAV 10, NSE 36), hand-entered 0 → 0, seed 200 in 8.9 s, 15578 ISINs unregistered, second seed created 0; copy `prod-instrument-valuations-pre-m1.41.csv` (0 rows); open-in-view warnings 0; Charges engine ready: 39 rate cards; pool 3, sign-in 200; dry run 12 users, 272 differences (same count as m1.36 – m1.40), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.41 now on every database, §1.68 and §1.69 removed |
| 2026-12-22 | dev | start `m1.42` (219ea0b1, PR #138; W-208, W-209, W-212, W-307, W-308, W-611; no migration), `deploy-m1.42.sh`, first run | Claude Code session, on the owner's word (scripted) | dump 746897 B (kept as `dev-pre-m1.42.dump.first`); v73, 0 failed; §1.70: 13 created, then 0, cards 40 → 53; §1.71, §1.72 not applied: `ZERODHA_EQ_DELIVERY_2025_04` differed in `endDate` too (stored 2026-03-31, file 2026-02-28) — CHECK |
| 2026-12-22 | dev | delete `ZERODHA_EQ_DELIVERY_2026_04`, the api-collection's sample card (“Publish a rate card”), stored 2026-11-27 on plan `TEST_PLAN`; the end date above was moved by “Close a rate card”, sent 8 seconds later | Claude Code session, on the owner's word (scripted) | recorded charges naming it 0; backup `dev-charge-schedule-ZERODHA_EQ_DELIVERY_2026_04-deleted.csv` (1 row); 1 row deleted, cards 53 → 52 |
| 2026-12-22 | dev | start `m1.42` (219ea0b1, PR #138; W-208, W-209, W-212, W-307, W-308, W-611; no migration), `deploy-m1.42.sh`, second run, that end date accepted for dev only | Claude Code session, on the owner's word (scripted) | dump `dev-pre-m1.42.dump` 749474 B; v73, 0 failed; tables unchanged; §1.70: 0 created twice, BSE 13; §1.71, §1.72: the five cards copied to CSV, applied, a second apply changed nothing, no drift left; recorded charges 207 rows, ₹345.09, unchanged; maintenance accounts none, quarterly billings above 0: 0; tenders FYERS 11; pool 3, sign-in 200; dry run 4 users, 0 differences (expected 0), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-22 | staging | start `m1.42` (219ea0b1, PR #138; W-208, W-209, W-212, W-307, W-308, W-611; no migration), `deploy-m1.42.sh` | Claude Code session, on the owner's word (scripted) | dump `staging-pre-m1.42.dump` 314458 B; v73, 0 failed; tables unchanged; §1.70: 13 created, then 0, cards 39 → 52; §1.71, §1.72: the five cards copied to CSV, applied, a second apply changed nothing, no drift left; recorded charges 0; maintenance accounts none, quarterly billings above 0: 0; tenders none; pool 3, sign-in 200; dry run 14 users, 251 differences (same count as m1.41), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-22 | prod | start `m1.42` (219ea0b1, PR #138; W-208, W-209, W-212, W-307, W-308, W-611; no migration), `deploy-m1.42.sh` | Claude Code session, on the owner's word (scripted) | dump `prod-pre-m1.42.dump` 312771 B; v73, 0 failed; tables unchanged; §1.70: 13 created, then 0, cards 39 → 52; §1.71, §1.72: the five cards copied to CSV, applied, a second apply changed nothing, no drift left; recorded charges 0; maintenance accounts none, quarterly billings above 0: 0; tenders none; pool 3, sign-in 200; dry run 12 users, 272 differences (same count as m1.41), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.42 now on every database, §1.70 – §1.72 removed |
| 2026-12-22 | dev | start `m1.48` (ad2d39cd; PRs #139, #142, #143, #144: W-207, W-088i2, W-089d, W-448, W-620, W-460, W-615, W-616, W-617, W-621; no migration), `deploy-m1.48.sh` | Claude Code session, on the owner's word (scripted) | dump `dev-pre-m1.48.dump` 751301 B; v73, 0 failed; tables unchanged; 52 rate cards, none differing from its file; recorded charges 207 rows, ₹345.09, unchanged; trades stored as intraday: 0, so nothing to backfill; pool 3, sign-in 200; dry run 4 users, 0 differences (same count as m1.42), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-22 | staging | start `m1.48` (ad2d39cd; PRs #139, #142, #143, #144: W-207, W-088i2, W-089d, W-448, W-620, W-460, W-615, W-616, W-617, W-621; no migration), `deploy-m1.48.sh` | Claude Code session, on the owner's word (scripted) | dump `staging-pre-m1.48.dump` 318773 B; v73, 0 failed; tables unchanged; 52 rate cards, none differing from its file; recorded charges 0; trades stored as intraday: 0, so nothing to backfill; pool 3, sign-in 200; dry run 14 users, 251 differences (same count as m1.42), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-22 | prod | start `m1.48` (ad2d39cd; PRs #139, #142, #143, #144: W-207, W-088i2, W-089d, W-448, W-620, W-460, W-615, W-616, W-617, W-621; no migration), `deploy-m1.48.sh` | Claude Code session, on the owner's word (scripted) | dump `prod-pre-m1.48.dump` 316626 B; v73, 0 failed; tables unchanged; 52 rate cards, none differing from its file; recorded charges 0; trades stored as intraday: 0, so nothing to backfill; pool 3, sign-in 200; dry run 12 users, 272 differences (same count as m1.42), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.48 now on every database |
| 2026-12-23 | dev | start `m1.51` (773abed4; PRs #145, #146, #147, #148: W-618, W-624, W-600c, W-619, W-625, W-082e, W-090c3, W-303b, W-303c; no migration), `deploy-m1.51.sh` | Claude Code session, on the owner's word (scripted) | dump `dev-pre-m1.51.dump` 751993 B; v73, 0 failed; tables unchanged; 52 rate cards, none differing from its file; §1.73: `HDFCLIQUID` and `PARAGPARIKHFLEXICAP` copied to CSV, applied, a second apply changed nothing; §1.74: 21 created, then 0, profiles 2 → 23, no drift left; recorded charges 207 rows, ₹345.09, unchanged; no charge recorded with or without a scheme profile; pool 3, sign-in 200; dry run 4 users, 0 differences (same count as m1.48), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-23 | staging | start `m1.51` (773abed4; PRs #145, #146, #147, #148: W-618, W-624, W-600c, W-619, W-625, W-082e, W-090c3, W-303b, W-303c; no migration), `deploy-m1.51.sh` | Claude Code session, on the owner's word (scripted) | dump `staging-pre-m1.51.dump` 319975 B; v73, 0 failed; tables unchanged; 52 rate cards, none differing from its file; §1.73: `HDFCLIQUID` and `PARAGPARIKHFLEXICAP` copied to CSV, applied, a second apply changed nothing; §1.74: 21 created, then 0, profiles 2 → 23, no drift left; recorded charges 0; no charge recorded with or without a scheme profile; pool 3, sign-in 200; dry run 14 users, 251 differences (same count as m1.48), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-23 | prod | start `m1.51` (773abed4; PRs #145, #146, #147, #148: W-618, W-624, W-600c, W-619, W-625, W-082e, W-090c3, W-303b, W-303c; no migration), `deploy-m1.51.sh` | Claude Code session, on the owner's word (scripted) | dump `prod-pre-m1.51.dump` 317790 B; v73, 0 failed; tables unchanged; 52 rate cards, none differing from its file; §1.73: `HDFCLIQUID` and `PARAGPARIKHFLEXICAP` copied to CSV, applied, a second apply changed nothing; §1.74: 21 created, then 0, profiles 2 → 23, no drift left; recorded charges 0; no charge recorded with or without a scheme profile; pool 3, sign-in 200; dry run 12 users, 272 differences (same count as m1.48), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.51 now on every database, §1.73 and §1.74 removed |
| 2026-12-23 | dev | start `m1.56` (684eabc6; PRs #149, #150, #151, #152: W-628, W-625b, W-303d, W-626, W-625c; no migration), `deploy-m1.56.sh` | Claude Code session, on the owner's word (scripted) | dump `dev-pre-m1.56.dump` 756057 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; cards 52 -> 52, differing none; profiles 23 -> 24, differed BANDHANNIFTYBANK 2025-04-01 absent from the database, seed created BANDHANNIFTYBANK then 0, after none; charges 207 rows, total 345.09 -> 207 rows, total 345.09; without a profile none; open-in-view warnings 0; pending 0; intraday 0; dry run users 4 diffs 0 (expected 0) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-23 | staging | start `m1.56` (684eabc6; PRs #149, #150, #151, #152: W-628, W-625b, W-303d, W-626, W-625c; no migration), `deploy-m1.56.sh` | Claude Code session, on the owner's word (scripted) | dump `staging-pre-m1.56.dump` 322838 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; cards 52 -> 52, differing none; profiles 23 -> 24, differed BANDHANNIFTYBANK 2025-04-01 absent from the database, seed created BANDHANNIFTYBANK then 0, after none; charges 0 rows, total 0 -> 0 rows, total 0; without a profile none; open-in-view warnings 0; pending 0; intraday 0; dry run users 14 diffs 251 (expected 251) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-23 | prod | start `m1.56` (684eabc6; PRs #149, #150, #151, #152: W-628, W-625b, W-303d, W-626, W-625c; no migration), `deploy-m1.56.sh` | Claude Code session, on the owner's word (scripted) | dump `prod-pre-m1.56.dump` 319581 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; cards 52 -> 52, differing none; profiles 23 -> 24, differed BANDHANNIFTYBANK 2025-04-01 absent from the database, seed created BANDHANNIFTYBANK then 0, after none; charges 0 rows, total 0 -> 0 rows, total 0; without a profile none; open-in-view warnings 0; pending 0; intraday 0; dry run users 12 diffs 272 (expected 272) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-23 | dev | start `m1.58` (d54d62f6; PRs #153, #154: W-629, W-629b, W-630, records; no migration), `deploy-m1.58.sh` | Claude Code session, on the owner's word (scripted) | dump `dev-pre-m1.58.dump` 757207 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; cards 52 -> 52, differing none; profiles 24 -> 24, differing none; charges 207 rows, total 345.09 -> 207 rows, total 345.09; without a profile none; open-in-view warnings 0; pending 0; intraday 0; dry run users 4 diffs 0 (expected 0) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-23 | staging | start `m1.58` (d54d62f6; PRs #153, #154: W-629, W-629b, W-630, records; no migration), `deploy-m1.58.sh` | Claude Code session, on the owner's word (scripted) | dump `staging-pre-m1.58.dump` 324575 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; cards 52 -> 52, differing none; profiles 24 -> 24, differing none; charges 0 rows, total 0 -> 0 rows, total 0; without a profile none; open-in-view warnings 0; pending 0; intraday 0; dry run users 14 diffs 251 (expected 251) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-23 | prod | start `m1.58` (d54d62f6; PRs #153, #154: W-629, W-629b, W-630, records; no migration), `deploy-m1.58.sh` | Claude Code session, on the owner's word (scripted) | dump `prod-pre-m1.58.dump` 321230 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; cards 52 -> 52, differing none; profiles 24 -> 24, differing none; charges 0 rows, total 0 -> 0 rows, total 0; without a profile none; open-in-view warnings 0; pending 0; intraday 0; dry run users 12 diffs 272 (expected 272) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-23 | dev | start `m1.60` (92a7a327; PRs #155, #156: W-303e, W-208b, W-540f3; no migration), §1.76, §1.80, `deploy-m1.60.sh` | Claude Code session, on the owner's word (scripted) | dump `dev-pre-m1.60.dump` 758096 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; cards 52 -> 65, created 13 then 0, differing none; profiles 24 -> 31, created 7, differing none; Fyers Apr-Jun 2025 charges 15; charges 207 rows, total 345.09 -> 207 rows, total 345.09; without a profile none; open-in-view warnings 0; pending 0; intraday 0; dry run users 4 diffs 0 (expected 0) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-23 | staging | start `m1.60` (92a7a327; PRs #155, #156: W-303e, W-208b, W-540f3; no migration), §1.76, §1.80, `deploy-m1.60.sh` | Claude Code session, on the owner's word (scripted) | dump `staging-pre-m1.60.dump` 326013 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; cards 52 -> 65, created 13 then 0, differing none; profiles 24 -> 31, created 7, differing none; Fyers Apr-Jun 2025 charges 0; charges 0 rows, total 0 -> 0 rows, total 0; without a profile none; open-in-view warnings 0; pending 0; intraday 0; dry run users 14 diffs 251 (expected 251) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-23 | prod | start `m1.60` (92a7a327; PRs #155, #156: W-303e, W-208b, W-540f3; no migration), §1.76, §1.80, `deploy-m1.60.sh` | Claude Code session, on the owner's word (scripted) | dump `prod-pre-m1.60.dump` 322645 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; cards 52 -> 65, created 13 then 0, differing none; profiles 24 -> 31, created 7, differing none; Fyers Apr-Jun 2025 charges 0; charges 0 rows, total 0 -> 0 rows, total 0; without a profile none; open-in-view warnings 0; pending 0; intraday 0; dry run users 12 diffs 272 (expected 272) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-23 | dev | start `m1.62` (e41db437; PRs #157, #158: W-631, W-540q3, W-540q4; no migration), §1.77, `deploy-m1.62.sh` | Claude Code session, on the owner's word (scripted) | dump `dev-pre-m1.62.dump` 762625 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; events 11 -> 45, corrected 2, deleted 0, added 34, differing none; review list 0 -> 4455, second load 0; holdings, trades and sales unchanged yes; cards 65; profiles 31; charges 207 rows, total 345.09 -> 207 rows, total 345.09; open-in-view warnings 0; pending 0; intraday 0; dry run users 4 diffs 0 (expected 0) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-23 | staging | start `m1.62` (e41db437; PRs #157, #158: W-631, W-540q3, W-540q4; no migration), §1.77, `deploy-m1.62.sh` | Claude Code session, on the owner's word (scripted) | dump `staging-pre-m1.62.dump` 331523 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; events 13 -> 45, corrected 2, deleted 1, added 33, differing none; review list 0 -> 4455, second load 0; holdings, trades and sales unchanged yes; cards 65; profiles 31; charges 0 rows, total 0 -> 0 rows, total 0; open-in-view warnings 0; pending 0; intraday 0; dry run users 14 diffs 251 (expected 251) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-23 | prod | start `m1.62` (e41db437; PRs #157, #158: W-631, W-540q3, W-540q4; no migration), §1.77, `deploy-m1.62.sh` on port 8081 | Claude Code session, on the owner's word (scripted) | dump `prod-pre-m1.62.dump` 327898 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; events 12 -> 45, corrected 3, deleted 0, added 33, differing none; review list 0 -> 4026, second load 0; holdings, trades and sales unchanged yes; cards 65; profiles 31; charges 0 rows, total 0 -> 0 rows, total 0; open-in-view warnings 0; pending 0; intraday 0; dry run users 12 diffs 272 (expected 272) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **CHECK** (the last file answered 401: the sign-in had expired; run again below) |
| 2026-12-23 | prod | start `m1.62` (e41db437; PRs #157, #158: W-631, W-540q3, W-540q4; no migration), §1.77, `deploy-m1.62.sh` on port 8081, the last file only | Claude Code session, on the owner's word (scripted) | dump `prod-pre-m1.62.dump` 574977 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; events 45 -> 45, corrected 0, deleted 0, added 0, differing none; review list 4026 -> 4455, second load 0; holdings, trades and sales unchanged yes; cards 65; profiles 31; charges 0 rows, total 0 -> 0 rows, total 0; open-in-view warnings 0; pending 0; intraday 0; dry run users 12 diffs 272 (expected 272) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-24 | dev | the owner's second account and its full Fyers history (D-1593), `new-account-dev.sh`, `load-fyers-dev.sh` on `m1.62` | owner (scripted) | dump `dev-pre-fyers-20261224T032537Z.dump` 1026141 B; register 201, sign-in 200; registry: 70 names and ISINs added, 20 already there; three files 64, 58 and 11 recorded in 11, 12 and 5 s, 10 held; 4 buybacks answered as accepted in full, 2 waiting rows recorded; 148 Fyers rows; a second load of the smallest file 0; waiting 0; rebuild differences 0; sales and profit by year as rehearsed; every other login's rows unchanged; **OK** |
| 2026-12-24 | staging | the owner's second account and its full Fyers history (D-1593), `new-account.sh staging`, `load-fyers.sh staging` on `m1.62` | owner (scripted) | dump `staging-pre-fyers-20261224T040151Z.dump` 595334 B; register 201, sign-in 200; registry: 56 names added, 34 ISINs already there; three files 64, 58 and 11 recorded in 11, 11 and 6 s, 10 held; 4 buybacks answered as accepted in full, 2 waiting rows recorded; 148 Fyers rows; a second load of the smallest file 0; waiting 0; rebuild differences 0; sales and profit by year as rehearsed; every other login's rows unchanged; **OK** |
| 2026-12-24 | prod | the owner's second account and its full Fyers history (D-1593), `new-account.sh prod`, `load-fyers.sh prod` on `m1.62` | owner (scripted) | dump `prod-pre-fyers-20261224T041117Z.dump` 598047 B; register 201, sign-in 200; registry: 56 names added, 34 ISINs already there; three files 64, 58 and 11 recorded in 71, 69 and 27 s, 10 held; 4 buybacks answered as accepted in full, 2 waiting rows recorded; 148 Fyers rows; a second load of the smallest file 0; waiting 0; rebuild differences 0; sales and profit by year as rehearsed; every other login's rows unchanged; **OK** |
| 2026-12-24 | dev | start `m1.66` (5b68f966; PRs #159 to #162: W-627, W-632, W-540q8, W-540q9, records; no migration), §1.78, `deploy-m1.66.sh` | Claude Code session, on the owner's word (scripted) | dump `dev-pre-m1.66.dump` 1108830 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; five Zerodha cards backed up and applied; cards 65 -> 81, created 16 then 0, differing none; profiles 31 -> 31; Zerodha charges recorded from 2025-04-01 to 2026-06-18: 0; recorded charges unchanged; open-in-view warnings 0; pending 0; dry run users 5 diffs 0 (expected 0) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-24 | staging | start `m1.66` (5b68f966; PRs #159 to #162: W-627, W-632, W-540q8, W-540q9, records; no migration), §1.78, `deploy-m1.66.sh` | Claude Code session, on the owner's word (scripted) | dump `staging-pre-m1.66.dump` 678851 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; five Zerodha cards backed up and applied; cards 65 -> 81, created 16 then 0, differing none; profiles 31 -> 31; Zerodha charges recorded from 2025-04-01 to 2026-06-18: 0; recorded charges unchanged; open-in-view warnings 0; pending 0; dry run users 15 diffs 251 (expected 251) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-24 | prod | start `m1.66` (5b68f966; PRs #159 to #162: W-627, W-632, W-540q8, W-540q9, records; no migration), §1.78, `deploy-m1.66.sh` | Claude Code session, on the owner's word (scripted) | dump `prod-pre-m1.66.dump` 682908 B; v73 -> v73; past v73 0; failed 0; tables auth 3, brokercharges 8, corporate 6, portfolio 19, shared 7, taxplanning 26, wealthlens 1; five Zerodha cards backed up and applied; cards 65 -> 81, created 16 then 0, differing none; profiles 31 -> 31; Zerodha charges recorded from 2025-04-01 to 2026-06-18: 0; recorded charges unchanged; open-in-view warnings 0; pending 0; dry run users 13 diffs 272 (expected 272) v2 0 NOT_REPLAYED 0; pool 3; sign-in 200; **OK** |
| 2026-12-24 | dev | the owner's Zerodha history in the second account (D-1593), `load-zerodha.sh dev` on `m1.66` | owner (scripted) | dump `dev-pre-zerodha-20261224T061149Z.dump` 1113559 B; registry: 33 names and ISINs added, 18 already there; eight files recorded in 44 s in all, 1 held; the buyback answered as accepted in full; 212 Zerodha rows; a second load of the last file 0; waiting 0; rebuild differences 0; share trades without a rate card 0; sales and profit by year as rehearsed; every other login's rows unchanged; **OK** |
| 2026-12-24 | staging | the owner's Zerodha history in the second account (D-1593), `load-zerodha.sh staging` on `m1.66` | owner (scripted) | dump `staging-pre-zerodha-20261224T061952Z.dump` 683418 B; registry: 10 names and ISINs added, 41 already there; eight files recorded in 49 s in all, 1 held; the buyback answered as accepted in full; 212 Zerodha rows; a second load of the last file 0; waiting 0; rebuild differences 0; share trades without a rate card 0; sales and profit by year as rehearsed; every other login's rows unchanged; **OK** |
| 2026-12-24 | prod | the owner's Zerodha history in the second account (D-1593), `load-zerodha.sh prod` on `m1.66` | owner (scripted) | dump `prod-pre-zerodha-20261224T062851Z.dump` 688543 B; registry: 10 names and ISINs added, 41 already there; eight files recorded in 215 s in all, 1 held; the buyback answered as accepted in full; 212 Zerodha rows; a second load of the last file 0; waiting 0; rebuild differences 0; share trades without a rate card 0; sales and profit by year as rehearsed; every other login's rows unchanged; **OK** |
| 2026-12-24 | dev | the owner's Upstox history in the second account (D-1593), `load-upstox.sh dev` on `m1.66` | owner (scripted) | dump `dev-pre-upstox-20261224T071432Z.dump` 1217614 B; an earlier start, dump `dev-pre-upstox-20261224T071118Z.dump`; the owner reports it done; its output was not brought back, and the app's log of the run holds no error |
| 2026-12-24 | staging | the owner's Upstox history in the second account (D-1593), `load-upstox.sh staging` on `m1.66` | owner (scripted) | dump `staging-pre-upstox-20261224T072301Z.dump` 788011 B; a first start (dump `staging-pre-upstox-20261224T072031Z.dump`) stopped before any file was sent, its 44 codes and ISINs kept; five files recorded in 39 s in all, 1 held; the buyback answered as accepted in full; 132 Upstox rows; a second load of the last file 0; waiting 0; rebuild differences 0; share trades without a rate card 0; sales and profit by year as rehearsed; every other login's rows unchanged; **OK** |
| 2026-12-24 | prod | the owner's Upstox history in the second account (D-1593), `load-upstox.sh prod` on `m1.66` | owner (scripted) | dump `prod-pre-upstox-20261224T072943Z.dump` 793706 B; 22 codes and ISINs added, 22 already there; five files recorded in 179 s in all, 1 held; the buyback answered as accepted in full; 132 Upstox rows; a second load of the last file 0; waiting 0; rebuild differences 0; share trades without a rate card 0; sales and profit by year as rehearsed; every other login's rows unchanged; **OK** |
| 2026-12-24 | dev | start `m1.70` (a9b54367; PRs #163 to #165: W-634, W-540q11, W-540q12, records; V74), §1.79, `deploy-m1.70.sh` | owner (scripted) | dump `dev-pre-m1.70.dump` 1294590 B; v74 before and after, V74 having been applied by an earlier start of the same build; 0 failed; portfolio 20 tables, others unchanged; pending trades 0; §1.79: 1 created, then 0, the maturity on file; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 5 users, 0 differences (same count as m1.66), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-24 | staging | start `m1.70` (a9b54367; PRs #163 to #165: W-634, W-540q11, W-540q12, records; V74), §1.79, `deploy-m1.70.sh` | owner (scripted) | dump `staging-pre-m1.70.dump` 855199 B; v73 → v74, applied in 0.134 s; 0 failed; portfolio 20 tables, others unchanged; pending trades 0; §1.79: 1 created, then 0, the maturity on file; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 15 users, 251 differences (same count as m1.66), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-24 | prod | start `m1.70` (a9b54367; PRs #163 to #165: W-634, W-540q11, W-540q12, records; V74), §1.79, `deploy-m1.70.sh` | owner (scripted) | dump `prod-pre-m1.70.dump` 860587 B; v73 → v74, applied in 0.205 s; 0 failed; portfolio 20 tables, others unchanged; pending trades 0; one lot and its buy of the bond, entered by hand with eight years counted from the demat date, corrected from 2032-03-01 to 2032-02-21 (D-1629), copied first to `prod-gold-bond-assets-pre-m1.70.csv` and `prod-gold-bond-transactions-pre-m1.70.csv`; §1.79: 1 created, then 0, the maturity on file; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 13 users, 272 differences (same count as m1.66), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.70 now on every database |
| 2026-12-24 | dev | start `m1.73` (b0f2e9a7; PRs #166 to #169: W-622a, W-622b, W-540q7, W-635, W-650; V75 – V79), §1.90, §1.5, `deploy-m1.73.sh` | session A, on the owner's word | dump `dev-pre-m1.73.dump` 1348833 B; v74 → v79, 0 failed; portfolio 18 tables, others unchanged; pending trades 0; 112 instruments confirmed from the lists, 3 test or old codes left unconfirmed, a second pass proposed 0; 47 staged BSE events given BSE's number, 0 left; 2025-26 holdings shares of 23 funds registered, then 0; 8 links; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 5 users, 0 differences (same count as m1.70), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-24 | staging | start `m1.73` (b0f2e9a7; PRs #166 to #169: W-622a, W-622b, W-540q7, W-635, W-650; V75 – V79), §1.90, §1.5, `deploy-m1.73.sh` | session A, on the owner's word | dump `staging-pre-m1.73.dump` 858375 B; v74 → v79, 0 failed; portfolio 18 tables, others unchanged; pending trades 0; 115 instruments confirmed from the lists, 5 test or old codes left unconfirmed, a second pass proposed 0; 94 staged BSE events given BSE's number, 0 left; 2025-26 holdings shares of 27 funds registered, then 0; 8 links; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 15 users, 251 differences (same count as m1.70), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-24 | prod | start `m1.73` (b0f2e9a7; PRs #166 to #169: W-622a, W-622b, W-540q7, W-635, W-650; V75 – V79), §1.90, §1.5, `deploy-m1.73.sh` | session A, on the owner's word | dump `prod-pre-m1.73.dump` 863675 B; v74 → v79, 0 failed; portfolio 18 tables, others unchanged; pending trades 0; one ICICIBANK trade and its lot corrected from a mutual fund to a share, copied first; 114 instruments confirmed from the lists, 1 test or old codes left unconfirmed, a second pass proposed 0; 95 staged BSE events given BSE's number, 0 left; 2025-26 holdings shares of 27 funds registered, then 0; 8 links; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 13 users, 272 differences (same count as m1.70), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.73 now on every database |
| 2026-12-25 | dev | start `m1.79` (e72c8298; PRs #170, #172, #174, #175: W-636, W-540q5, W-651, W-653; V80), §1.91, `deploy-m1.79.sh` | session A, on the owner's word | dump `dev-pre-m1.79.dump` 1549719 B; v79 → v80, 0 failed; tables by schema unchanged; pending trades 0; five `STATUTORY_ETF_…` cards created (81 → 86), a second seed creating 0, no drift; a purchase priced and not recorded: a fund bears no securities transaction tax, a share does; every equity code has a kind; `PHARMABEES` and `SMALL250` have no holdings figures; 8 links; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 5 users, 0 differences (same count as m1.73), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-25 | staging | start `m1.79` (e72c8298; PRs #170, #172, #174, #175: W-636, W-540q5, W-651, W-653; V80), §1.91, `deploy-m1.79.sh` | session A, on the owner's word | dump `staging-pre-m1.79.dump` 871520 B; v79 → v80, 0 failed; tables by schema unchanged; pending trades 0; five `STATUTORY_ETF_…` cards created (81 → 86), a second seed creating 0, no drift; a purchase priced and not recorded: a fund bears no securities transaction tax, a share does; 5 test codes have no kind; `SMALL250` has no holdings figures; 8 links; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 15 users, 251 differences (same count as m1.73), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-25 | prod | start `m1.79` (e72c8298; PRs #170, #172, #174, #175: W-636, W-540q5, W-651, W-653; V80), §1.91, `deploy-m1.79.sh` | session A, on the owner's word | dump `prod-pre-m1.79.dump` 876755 B; v79 → v80, 0 failed; tables by schema unchanged; pending trades 0; five `STATUTORY_ETF_…` cards created (81 → 86), a second seed creating 0, no drift; a purchase priced and not recorded: a fund bears no securities transaction tax, a share does; one test code has no kind; `SMALL250` has no holdings figures; 8 links; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 13 users, 272 differences (same count as m1.73), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.79 now on every database |
| 2026-12-25 | dev | start `m1.81` (517b476f; PR #173: W-637, W-640, W-638, W-609; no migration), `deploy-m1.81.sh` | session A, on the owner's word | dump `dev-pre-m1.81.dump` 1552612 B; v80 before and after, 0 failed; tables by schema unchanged; pending trades 0; 86 rate cards before and after; the owner's login has no tax profile here, so no year's capital gains were read; every equity code has a kind; `PHARMABEES` and `SMALL250` have no holdings figures; 8 links; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 5 users, 0 differences (same count as m1.79), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-25 | staging | start `m1.81` (517b476f; PR #173: W-637, W-640, W-638, W-609; no migration), `deploy-m1.81.sh` | session A, on the owner's word | dump `staging-pre-m1.81.dump` 874570 B; v80 before and after, 0 failed; tables by schema unchanged; pending trades 0; 86 rate cards before and after; the owner's login has no tax profile here, so no year's capital gains were read; 5 test codes have no kind; `SMALL250` has no holdings figures; 8 links; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 15 users, 251 differences (same count as m1.79), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-25 | prod | start `m1.81` (517b476f; PR #173: W-637, W-640, W-638, W-609; no migration), `deploy-m1.81.sh` | session A, on the owner's word | dump `prod-pre-m1.81.dump` 879650 B; v80 before and after, 0 failed; tables by schema unchanged; pending trades 0; 86 rate cards before and after; the owner's login has no tax profile here, so no year's capital gains were read; one test code has no kind; `SMALL250` has no holdings figures; 8 links; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 13 users, 272 differences (same count as m1.79), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.81 now on every database |
| 2026-12-25 | dev | start `m1.83` (46815836; PR #178: W-641, W-639, W-078j7d; no migration), `deploy-m1.83.sh` | session B, on the owner's word | dump `dev-pre-m1.83.dump` 1553333 B; v80 before and after, 0 failed; tables by schema unchanged; pending trades 0; 86 rate cards before and after; the owner's login has no tax profile here, so no year's capital gains were read; every equity code has a kind; `PHARMABEES` and `SMALL250` have no holdings figures; 4 days bought and sold recorded as deliveries, for the owner (§1.81); 8 links; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 5 users, 0 differences (same count as m1.81), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-25 | staging | start `m1.83` (46815836; PR #178: W-641, W-639, W-078j7d; no migration), `deploy-m1.83.sh` | session B, on the owner's word | dump `staging-pre-m1.83.dump` 875842 B; v80 before and after, 0 failed; tables by schema unchanged; pending trades 0; 86 rate cards before and after; the owner's login has no tax profile here, so no year's capital gains were read; 5 test codes have no kind; `SMALL250` has no holdings figures; 7 such days, all with old-flow trades, which §1.81 refuses; 8 links; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 15 users, 251 differences (same count as m1.81), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-25 | prod | start `m1.83` (46815836; PR #178: W-641, W-639, W-078j7d; no migration), `deploy-m1.83.sh` | session B, on the owner's word | dump `prod-pre-m1.83.dump` 880850 B; v80 before and after, 0 failed; tables by schema unchanged; pending trades 0; 86 rate cards before and after; the owner's login has no tax profile here, so no year's capital gains were read; one test code has no kind; `SMALL250` has no holdings figures; 8 such days, all with old-flow trades, which §1.81 refuses; 8 links; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 13 users, 272 differences (same count as m1.81), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.83 now on every database |
| 2026-12-25 | dev | §1.5 (W-652), `register-w652-fund-shares.sh`, started on `m1.83`'s jar | session A, on the owner's word | dump `dev-pre-w652.dump` 1554046 B; v80; 2025-26 holdings shares of six funds registered, then 0; stored as in the file; 23 → 29 on file, the others unchanged; lots, trades, movements, sales and recorded charges unchanged — OK |
| 2026-12-25 | staging | §1.5 (W-652), `register-w652-fund-shares.sh`, started on `m1.83`'s jar | session A, on the owner's word | dump `staging-pre-w652.dump` 877110 B; v80; 2025-26 holdings shares of six funds registered, then 0; stored as in the file; 27 → 33 on file, the others unchanged; lots, trades, movements, sales and recorded charges unchanged — OK |
| 2026-12-25 | prod | §1.5 (W-652), `register-w652-fund-shares.sh`, started on `m1.83`'s jar | session A, on the owner's word | dump `prod-pre-w652.dump` 882042 B; v80; 2025-26 holdings shares of six funds registered, then 0; stored as in the file; 27 → 33 on file, the others unchanged; lots, trades, movements, sales and recorded charges unchanged — OK |
| 2026-12-25 | dev | §1.5 (W-652), `register-w652b-fund-shares.sh`, started on `m1.83`'s jar | session A, on the owner's word | dump `dev-pre-w652b.dump` 1554605 B; v80; 2025-26 holdings shares of two funds registered, then 0; stored as in the file; 29 → 31 on file, the others unchanged; lots, trades, movements, sales and recorded charges unchanged — OK |
| 2026-12-25 | staging | §1.5 (W-652), `register-w652b-fund-shares.sh`, started on `m1.83`'s jar | session A, on the owner's word | dump `staging-pre-w652b.dump` 877656 B; v80; 2025-26 holdings shares of two funds registered, then 0; stored as in the file; 33 → 35 on file, the others unchanged; lots, trades, movements, sales and recorded charges unchanged — OK |
| 2026-12-25 | prod | §1.5 (W-652), `register-w652b-fund-shares.sh`, started on `m1.83`'s jar | session A, on the owner's word | dump `prod-pre-w652b.dump` 882580 B; v80; 2025-26 holdings shares of two funds registered, then 0; stored as in the file; 33 → 35 on file, the others unchanged; lots, trades, movements, sales and recorded charges unchanged — OK; one fund there has no 2025-26 figures (D-1638) |
| 2026-12-25 | dev | start `m1.85` (56a6e377; PR #180: W-642 to W-645, W-648, W-649; no migration) and §1.83, `deploy-m1.85.sh` | session B, on the owner's word | dump before the first start `dev-pre-m1.85.dump.first` 1554661 B; v80 before and after, 0 failed; tables by schema unchanged; pending trades 0; 86 rate cards before and after; the owner's login has no tax profile here, so no year's capital gains were read; both totals routes answer 200; three funds' 2024-25 shares registered by the first start (36 → 39 on file), then 0; no sale lacks its charges by code; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; two runs before this one stopped on a dropped network connection, one in the rebuild dry run and one in its backup, before a start; the third passed whole: dry run 5 users, 0 differences (same count as m1.83), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-25 | staging | start `m1.85` (56a6e377; PR #180: W-642 to W-645, W-648, W-649; no migration) and §1.83, `deploy-m1.85.sh` | session B, on the owner's word | dump `staging-pre-m1.85.dump` 878041 B; v80 before and after, 0 failed; tables by schema unchanged; pending trades 0; 86 rate cards before and after; the owner's login has no tax profile here, so no year's capital gains were read; both totals routes answer 200; three funds' 2024-25 shares registered (35 → 38 on file), then 0; 31 sales of 2 logins lack their charges by code (§1.82); 5 test codes have no kind; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; dry run 15 users, 251 differences (same count as m1.83), 0 V2-only, 0 `NOT_REPLAYED` — OK |
| 2026-12-25 | prod | start `m1.85` (56a6e377; PR #180: W-642 to W-645, W-648, W-649; no migration) and §1.83, `deploy-m1.85.sh` | session B, on the owner's word | dump before the first start `prod-pre-m1.85.dump.first` 882960 B; v80 before and after, 0 failed; tables by schema unchanged; pending trades 0; 86 rate cards before and after; the owner's login has no tax profile here, so no year's capital gains were read; both totals routes answer 200; three funds' 2024-25 shares registered by the first start (35 → 38 on file), then 0; 46 sales of 2 logins lack their charges by code (§1.82); one test code has no kind; lots, trades, movements, sales and recorded charges unchanged; open-in-view warnings 0; pool 3, sign-in 200; the first run stopped on a dropped network connection in the rebuild dry run; the second passed whole: dry run 13 users, 272 differences (same count as m1.83), 0 V2-only, 0 `NOT_REPLAYED` — OK; m1.85 now on every database |
| 2026-12-25 | dev | §1.5 (W-652), `register-w652c-fund-shares.sh` | session A, on the owner's word | dump `dev-pre-w652c.dump` 1554757 B; v80; 2025-26 holdings shares of five funds registered, then 0; 31 → 36 on file, the others unchanged; lots, trades, movements, sales and recorded charges unchanged; one of the five was on dev alone until W-654 — OK |
| 2026-12-25 | dev | §1.5 (W-646), `register-w646-fund-shares.sh`, started on `m1.85`'s jar | session A, on the owner's word | dump `dev-pre-w646.dump` 1556885 B; v80; 2024-25 holdings shares of three funds registered, then 0; 39 → 42 on file, the others unchanged; lots, trades, movements, sales and recorded charges unchanged — OK |
| 2026-12-25 | staging | §1.5 (W-646), `register-w646-fund-shares.sh`, started on `m1.85`'s jar | session A, on the owner's word | dump `staging-pre-w646.dump` 879861 B; v80; 2024-25 holdings shares of three funds registered, then 0; 38 → 41 on file, the others unchanged; lots, trades, movements, sales and recorded charges unchanged — OK |
| 2026-12-25 | prod | §1.5 (W-646), `register-w646-fund-shares.sh`, started on `m1.85`'s jar | session A, on the owner's word | dump `prod-pre-w646.dump` 885939 B; v80; 2024-25 holdings shares of three funds registered, then 0; 38 → 41 on file, the others unchanged; lots, trades, movements, sales and recorded charges unchanged — OK |
| 2026-12-25 | dev | W-654, `align-w654.sh`, started on `m1.85`'s jar | session A, on the owner's word | dump `dev-pre-w654.dump` 1556576 B; v80; 186 differences from the one list → 0; three funds folded into the codes staging and prod use; three unused test codes deleted; rebuild differences 0 as before; lots, trades, movements, sales and recorded charges unchanged — OK |
| 2026-12-25 | staging | W-654, `align-w654.sh`, started on `m1.85`'s jar | session A, on the owner's word | dump `staging-pre-w654.dump` 880238 B; v80; 94 differences from the one list → 0; rebuild differences 251 as before; lots, trades, movements, sales and recorded charges unchanged — OK |
| 2026-12-25 | prod | W-654, `align-w654.sh`, started on `m1.85`'s jar | session A, on the owner's word | dump `prod-pre-w654.dump` 886329 B; v80; 93 differences from the one list → 0; rebuild differences 272 as before; lots, trades, movements, sales and recorded charges unchanged — OK |
| 2026-12-25 | dev, staging, prod | §1.92 (W-654), read-only | session A | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-25 | dev | start `m1.86` (b631a682; PRs #181 to #184: W-647 part 1, W-655 to W-657, W-660 to W-663; no migration), `deploy-m1.86.sh` | session B, on the owner's word | dump `dev-pre-m1.86.dump` 1561333 B; v80 before and after, 0 failed; tables by schema, 86 rate cards and 42 fund figures unchanged; lots, trades, movements, sales and recorded charges unchanged; the owner's login holds no trades here, so the searches found 0, as the database counts; rebuild differences 0 as before; an OR outside a group refused with a 400; sign-in 200 — OK |
| 2026-12-25 | staging | start `m1.86` (b631a682; PRs #181 to #184: W-647 part 1, W-655 to W-657, W-660 to W-663; no migration), `deploy-m1.86.sh` | session B, on the owner's word | dump `staging-pre-m1.86.dump` 885353 B; v80 before and after, 0 failed; tables by schema, 86 rate cards and 42 fund figures unchanged; lots, trades, movements, sales and recorded charges unchanged; four trade searches, one with an OR group, found what the database counts (320, 201, 320, 172); both traded days on 59 of 62 holdings; rebuild differences 251 as before; an OR outside a group refused with a 400; sign-in 200 — OK |
| 2026-12-25 | prod | start `m1.86` (b631a682; PRs #181 to #184: W-647 part 1, W-655 to W-657, W-660 to W-663; no migration), `deploy-m1.86.sh` | session B, on the owner's word | dump `prod-pre-m1.86.dump` 891345 B; v80 before and after, 0 failed; tables by schema, 86 rate cards and 42 fund figures unchanged; lots, trades, movements, sales and recorded charges unchanged; four trade searches, one with an OR group, found what the database counts (448, 278, 448, 171); both traded days on 68 of 71 holdings, the other three without a trade of their own; rebuild differences 272 as before; an OR outside a group refused with a 400; sign-in 200 — OK |
| 2026-12-25 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.86` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-25 | dev | start `m1.87` (6bbffcf95; PRs #185 and #186: W-658, W-659, W-664, W-665; no migration), `deploy-m1.87.sh` | session B, on the owner's word | dump `dev-pre-m1.87.dump` 1562435 B; Spring Boot 4.2.1; v80 before and after, 0 failed; tables by schema, 86 rate cards and 42 fund figures unchanged; lots, trades, movements, sales and recorded charges unchanged; trade searches as the database counts (0, no trades here); the charge gaps and the reconciliation by page answered, the owner's login holding no charge rows; the trade template workbook downloaded; no tax report drawn, as no computation is on file; rebuild differences 0 as before; sign-in 200 — OK |
| 2026-12-25 | staging | start `m1.87` (6bbffcf95; PRs #185 and #186: W-658, W-659, W-664, W-665; no migration), `deploy-m1.87.sh` | session B, on the owner's word | dump `staging-pre-m1.87.dump` 887459 B; Spring Boot 4.2.1; v80 before and after, 0 failed; tables by schema, 86 rate cards and 42 fund figures unchanged; lots, trades, movements, sales and recorded charges unchanged; trade searches as the database counts (320, 201, 320, 172); both traded days on 59 of 62 holdings; the charge gaps and the reconciliation by page answered, the owner's login holding no charge rows; the trade template workbook downloaded; no tax report drawn, as no computation is on file; rebuild differences 251 as before; sign-in 200 — OK |
| 2026-12-25 | prod | start `m1.87` (6bbffcf95; PRs #185 and #186: W-658, W-659, W-664, W-665; no migration), `deploy-m1.87.sh` | session B, on the owner's word | dump `prod-pre-m1.87.dump` 893434 B; Spring Boot 4.2.1; v80 before and after, 0 failed; tables by schema, 86 rate cards and 42 fund figures unchanged; lots, trades, movements, sales and recorded charges unchanged; trade searches as the database counts (448, 278, 448, 171); both traded days on 68 of 71 holdings; the charge gaps and the reconciliation by page answered, the owner's login holding no charge rows; the trade template workbook downloaded; no tax report drawn, as no computation is on file; rebuild differences 272 as before; sign-in 200 — OK |
| 2026-12-25 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.87` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-25 | dev | start `m1.88` (54c663006; PRs #187 to #189: W-666 to W-674; no migration) and §1.84, `deploy-m1.88.sh` | session B, on the owner's word | dump `dev-pre-m1.88.dump` 1564305 B; v80 before and after, 0 failed; tables by schema, 86 rate cards and 42 fund figures unchanged; four fund profiles created (31 → 35), a second seed creating none; 179 purchases and 7 sales marked for want of a profile → 1 sale, 185 settled, a second review settling 0; every charge's amount unchanged; lots, trades, movements and sales unchanged; trade searches as the database counts (0, the login holds no trades here); the trade template workbook downloaded; no PDF uploaded, as uploads are switched off; rebuild differences 0 as before; sign-in 200 — OK |
| 2026-12-25 | staging | start `m1.88` (54c663006; PRs #187 to #189: W-666 to W-674; no migration) and §1.84, `deploy-m1.88.sh` | session B, on the owner's word | dump `staging-pre-m1.88.dump` 889830 B; v80 before and after, 0 failed; tables by schema, 86 rate cards and 42 fund figures unchanged; four fund profiles created (31 → 35), a second seed creating none; 113 purchases and 7 sales marked for want of a profile → 1 sale, 119 settled, a second review settling 0; every charge's amount unchanged; lots, trades, movements and sales unchanged; trade searches as the database counts; the trade template workbook downloaded; no PDF uploaded, as uploads are switched off; rebuild differences 251 as before; sign-in 200 — OK |
| 2026-12-25 | prod | start `m1.88` (54c663006; PRs #187 to #189: W-666 to W-674; no migration) and §1.84, `deploy-m1.88.sh` | session B, on the owner's word | dump `prod-pre-m1.88.dump` 895792 B; v80 before and after, 0 failed; tables by schema, 86 rate cards and 42 fund figures unchanged; four fund profiles created (31 → 35), a second seed creating none; 113 purchases and 7 sales marked for want of a profile → 1 sale, 119 settled, a second review settling 0; every charge's amount unchanged; lots, trades, movements and sales unchanged; trade searches as the database counts; the trade template workbook downloaded; no PDF uploaded, as uploads are switched off; rebuild differences 272 as before; sign-in 200 — OK |
| 2026-12-25 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.88` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-25 | dev | start `m1.89` (828d2e3a6; PRs #190 to #196: W-666a, W-675 to W-679, W-690; no migration, no step), `deploy-m1.89.sh` | session B, on the owner's word | dump `dev-pre-m1.89.dump` 1569929 B; v80 before and after, 0 failed; tables by schema, 86 rate cards, 35 fund profiles and 42 fund figures unchanged; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; charge gaps for want of a profile 1 sale, as before; rebuild differences 0, as before; sign-in 200 — OK |
| 2026-12-25 | staging | start `m1.89` (828d2e3a6; PRs #190 to #196: W-666a, W-675 to W-679, W-690; no migration, no step), `deploy-m1.89.sh` | session B, on the owner's word | dump `staging-pre-m1.89.dump` 893467 B; v80 before and after, 0 failed; tables by schema, 86 rate cards, 35 fund profiles and 42 fund figures unchanged; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; charge gaps for want of a profile 1 sale, as before; rebuild differences 251, as before; sign-in 200 — OK |
| 2026-12-25 | prod | start `m1.89` (828d2e3a6; PRs #190 to #196: W-666a, W-675 to W-679, W-690; no migration, no step), `deploy-m1.89.sh` | session B, on the owner's word | dump `prod-pre-m1.89.dump` 899458 B; v80 before and after, 0 failed; tables by schema, 86 rate cards, 35 fund profiles and 42 fund figures unchanged; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; charge gaps for want of a profile 1 sale, as before; rebuild differences 272, as before; sign-in 200 — OK |
| 2026-12-25 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.89` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-25 | dev | start `m1.90` (2ac19c5aa; PRs #197 and #198: W-691, W-680 to W-684; no migration, no step), `deploy-m1.90.sh` | session B, on the owner's word | dump `dev-pre-m1.90.dump` 1570825 B; v80 before and after, 0 failed; tables by schema, 86 rate cards, 35 fund profiles and 42 fund figures unchanged; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; the trade and instrument searches match the database's counts; rebuild differences 0, as before; sign-in 200 — OK |
| 2026-12-25 | staging | start `m1.90` (2ac19c5aa; PRs #197 and #198: W-691, W-680 to W-684; no migration, no step), `deploy-m1.90.sh` | session B, on the owner's word | dump `staging-pre-m1.90.dump` 896041 B; v80 before and after, 0 failed; tables by schema, 86 rate cards, 35 fund profiles and 42 fund figures unchanged; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; the trade and instrument searches match the database's counts; rebuild differences 251, as before; sign-in 200 — OK |
| 2026-12-25 | prod | start `m1.90` (2ac19c5aa; PRs #197 and #198: W-691, W-680 to W-684; no migration, no step), `deploy-m1.90.sh` | session B, on the owner's word | dump `prod-pre-m1.90.dump` 902041 B; v80 before and after, 0 failed; tables by schema, 86 rate cards, 35 fund profiles and 42 fund figures unchanged; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; the trade and instrument searches match the database's counts; rebuild differences 272, as before; sign-in 200 — OK |
| 2026-12-25 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.90` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-25 | dev | start `m1.91` (a9fdea3e5; PRs #199, #200 and #202: W-692, W-693, W-685 to W-688; no migration, no step), `deploy-m1.91.sh` | session B, on the owner's word | dump `dev-pre-m1.91.dump` 1573044 B; v80 before and after, 0 failed; tables by schema, 86 rate cards, 35 fund profiles and 42 fund figures unchanged; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; both drift reports 0; the searches match the database's counts; rebuild differences 0, as before; sign-in 200 — OK |
| 2026-12-25 | staging | start `m1.91` (a9fdea3e5; PRs #199, #200 and #202: W-692, W-693, W-685 to W-688; no migration, no step), `deploy-m1.91.sh` | session B, on the owner's word | dump `staging-pre-m1.91.dump` 899037 B; v80 before and after, 0 failed; tables by schema, 86 rate cards, 35 fund profiles and 42 fund figures unchanged; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; both drift reports 0; the searches match the database's counts; rebuild differences 251, as before; sign-in 200 — OK |
| 2026-12-25 | prod | start `m1.91` (a9fdea3e5; PRs #199, #200 and #202: W-692, W-693, W-685 to W-688; no migration, no step), `deploy-m1.91.sh` | session B, on the owner's word | dump `prod-pre-m1.91.dump` 905044 B; v80 before and after, 0 failed; tables by schema, 86 rate cards, 35 fund profiles and 42 fund figures unchanged; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; both drift reports 0; the searches match the database's counts; rebuild differences 272, as before; sign-in 200 — OK |
| 2026-12-25 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.91` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-25 | dev | start `m1.92` (c4a8cc4b9; PR #201: W-694, V81; §1.93), `deploy-m1.92.sh` | session B, on the owner's word | dump `dev-pre-m1.92.dump` 1575498 B; v80 → v81, 0 failed; tables identity 10, portfolio 32, tax 26, wealthlens 1; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; rate cards 86; the searches match the database's counts; rebuild differences 0, as before; sign-in 200 — OK |
| 2026-12-25 | staging | start `m1.92` (c4a8cc4b9; PR #201: W-694, V81; §1.93), `deploy-m1.92.sh` | session B, on the owner's word | dump `staging-pre-m1.92.dump` 902178 B; v80 → v81, 0 failed; tables identity 10, portfolio 32, tax 26, wealthlens 1; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; rate cards 86; the searches match the database's counts; rebuild differences 251, as before; sign-in 200 — OK |
| 2026-12-25 | prod | start `m1.92` (c4a8cc4b9; PR #201: W-694, V81; §1.93), `deploy-m1.92.sh` | session B, on the owner's word | dump `prod-pre-m1.92.dump` 908168 B; v80 → v81, 0 failed; tables identity 10, portfolio 32, tax 26, wealthlens 1; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; rate cards 86; the searches match the database's counts; rebuild differences 272, as before; sign-in 200 — OK |
| 2026-12-25 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.92` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-25 | dev | start `m1.93` (fccaecc81; PRs #203 and #204: W-689, W-700 to W-702, W-695 to W-697, W-699; no migration) and §1.85, `deploy-m1.93.sh` | session B, on the owner's word | dump `dev-pre-m1.93.dump` 1582902 B; v81, 0 failed; company events naming a trader 0 → 0, a second statement 0, their other columns unchanged; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; rebuild differences 0, as before — OK |
| 2026-12-25 | staging | start `m1.93` (fccaecc81; PRs #203 and #204: W-689, W-700 to W-702, W-695 to W-697, W-699; no migration) and §1.85, `deploy-m1.93.sh` | session B, on the owner's word | dump `staging-pre-m1.93.dump` 902170 B; v81, 0 failed; company events naming a trader 14 → 0, a second statement 0, their other columns unchanged; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; rebuild differences 251, as before — OK |
| 2026-12-25 | prod | start `m1.93` (fccaecc81; PRs #203 and #204: W-689, W-700 to W-702, W-695 to W-697, W-699; no migration) and §1.85, `deploy-m1.93.sh` | session B, on the owner's word | dump `prod-pre-m1.93.dump` 908204 B; v81, 0 failed; company events naming a trader 14 → 0, a second statement 0, their other columns unchanged; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; rebuild differences 272, as before — OK |
| 2026-12-25 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.93` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-25 | dev | start `m1.94` (34ad37a18; PR #205: W-703 to W-707; no migration), `deploy-m1.94.sh` | session B, on the owner's word | dump `dev-pre-m1.94.dump` 1597076 B; v81, 0 failed; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; rebuild differences 0, as before — OK |
| 2026-12-25 | staging | start `m1.94` (34ad37a18; PR #205: W-703 to W-707; no migration), `deploy-m1.94.sh` | session B, on the owner's word | dump `staging-pre-m1.94.dump` 905204 B; v81, 0 failed; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; rebuild differences 251, as before — OK |
| 2026-12-25 | prod | start `m1.94` (34ad37a18; PR #205: W-703 to W-707; no migration), `deploy-m1.94.sh` | session B, on the owner's word | dump `prod-pre-m1.94.dump` 911211 B; v81, 0 failed; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; rebuild differences 272, as before — OK |
| 2026-12-25 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.94` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-26 | dev | start `m1.95` (1dbbef6f4; PR #206: W-708, W-709, W-720 to W-723; no migration), `deploy-m1.95.sh` | session B, on the owner's word | dump `dev-pre-m1.95.dump` 1599646 B; v81, 0 failed; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; rebuild differences 0, as before — OK |
| 2026-12-26 | staging | start `m1.95` (1dbbef6f4; PR #206: W-708, W-709, W-720 to W-723; no migration), `deploy-m1.95.sh` | session B, on the owner's word | dump `staging-pre-m1.95.dump` 908286 B; v81, 0 failed; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; rebuild differences 251, as before — OK |
| 2026-12-26 | prod | start `m1.95` (1dbbef6f4; PR #206: W-708, W-709, W-720 to W-723; no migration), `deploy-m1.95.sh` | session B, on the owner's word | dump `prod-pre-m1.95.dump` 914229 B; v81, 0 failed; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; rebuild differences 272, as before — OK |
| 2026-12-26 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.95` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-26 | dev | start `m1.96` (9ba8cc049; PRs #207, #208, #210: W-710 to W-718, W-725, W-727 to W-729; no migration), `deploy-m1.96.sh` | session B, on the owner's word | dump `dev-pre-m1.96.dump` 1602103 B; v81, 0 failed; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; rebuild differences 0, as before — OK |
| 2026-12-26 | staging | start `m1.96` (9ba8cc049; PRs #207, #208, #210: W-710 to W-718, W-725, W-727 to W-729; no migration), `deploy-m1.96.sh` | session B, on the owner's word | dump `staging-pre-m1.96.dump` 911340 B; v81, 0 failed; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; rebuild differences 251, as before — OK |
| 2026-12-26 | prod | start `m1.96` (9ba8cc049; PRs #207, #208, #210: W-710 to W-718, W-725, W-727 to W-729; no migration), `deploy-m1.96.sh` | session B, on the owner's word | dump `prod-pre-m1.96.dump` 917202 B; v81, 0 failed; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; rebuild differences 272, as before — OK |
| 2026-12-26 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.96` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-26 | dev | start `m1.97` (5b4948dac; PRs #212, #209, #213, #211: W-719, W-730 to W-744, W-760 to W-762; V82, V83), §1.94, `deploy-m1.97.sh` | session B, on the owner's word | dump `dev-pre-m1.97.dump` 1604997 B; v81 → v83, 0 failed; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; rebuild differences 0, as before; §1.94: 0 — OK |
| 2026-12-26 | staging | start `m1.97` (5b4948dac; PRs #212, #209, #213, #211: W-719, W-730 to W-744, W-760 to W-762; V82, V83), §1.94, `deploy-m1.97.sh` | session B, on the owner's word | dump `staging-pre-m1.97.dump` 915035 B; v81 → v83, 0 failed; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; rebuild differences 251, as before; §1.94: 0 — OK |
| 2026-12-26 | prod | start `m1.97` (5b4948dac; PRs #212, #209, #213, #211: W-719, W-730 to W-744, W-760 to W-762; V82, V83), §1.94, `deploy-m1.97.sh` | session B, on the owner's word | dump `prod-pre-m1.97.dump` 920903 B; v81 → v83, 0 failed; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; rebuild differences 272, as before; §1.94: 0 — OK |
| 2026-12-26 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.97` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-26 | dev | start `m1.98` (0e46d89ad; PRs #214 to #218: W-745 to W-749, W-763 to W-781; no migration), `deploy-m1.98.sh` | session B, on the owner's word | dump `dev-pre-m1.98.dump` 1608887 B; v83, 0 failed; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; rebuild differences 0, as before — OK |
| 2026-12-26 | staging | start `m1.98` (0e46d89ad; PRs #214 to #218: W-745 to W-749, W-763 to W-781; no migration), `deploy-m1.98.sh` | session B, on the owner's word | dump `staging-pre-m1.98.dump` 919859 B; v83, 0 failed; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; rebuild differences 251, as before — OK |
| 2026-12-26 | prod | start `m1.98` (0e46d89ad; PRs #214 to #218: W-745 to W-749, W-763 to W-781; no migration), `deploy-m1.98.sh` | session B, on the owner's word | dump `prod-pre-m1.98.dump` 925583 B; v83, 0 failed; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; rebuild differences 272, as before — OK |
| 2026-12-26 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.98` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-26 | dev | start `m1.99` (5c74f1bc9; PRs #219 to #221: W-750, W-782 to W-790; V84), §1.95 before the start, `deploy-m1.99.sh` | session B, on the owner's word | dump `dev-pre-m1.99.dump` 1612966 B; v83 → v84, 0 failed; §1.95: no stock without a kind; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; rebuild differences 0, as before; 37 funds do not say what they hold — OK |
| 2026-12-26 | staging | start `m1.99` (5c74f1bc9; PRs #219 to #221: W-750, W-782 to W-790; V84), §1.95 before the start, `deploy-m1.99.sh` | session B, on the owner's word | dump `staging-pre-m1.99.dump` 925000 B; v83 → v84, 0 failed; §1.95: 5 test stocks marked company shares; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; rebuild differences 251, as before; 37 funds do not say what they hold — OK |
| 2026-12-26 | prod | start `m1.99` (5c74f1bc9; PRs #219 to #221: W-750, W-782 to W-790; V84), §1.95 before the start, `deploy-m1.99.sh` | session B, on the owner's word | dump `prod-pre-m1.99.dump` 930442 B; v83 → v84, 0 failed; §1.95: `ASHOKLEYDUMMY` marked a company share; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; rebuild differences 272, as before; 37 funds do not say what they hold — OK |
| 2026-12-26 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.99` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-26 | dev | start `m1.100` (ba2eb5b85; PRs #222 to #224: W-751, W-791 to W-799; V85), §1.96, then §1.95 after the start, `deploy-m1.100.sh` | session B, on the owner's word | dump `dev-pre-m1.100.dump` 1617949 B; v84 → v85, 0 failed; §1.96: 0 trades never recorded, `held_trades` 0 and `lastly_performed_corporate_action` 0 rows, both tables gone; §1.95: 37 funds confirmed (SHARES 34, MIXED 2, SILVER 1), 0 not saying; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; rebuild differences 0, as before; sales to enter by code 0 — OK |
| 2026-12-26 | staging | start `m1.100` (ba2eb5b85; PRs #222 to #224: W-751, W-791 to W-799; V85), §1.96, then §1.95 after the start, `deploy-m1.100.sh` | session B, on the owner's word | dump `staging-pre-m1.100.dump` 930597 B; v84 → v85, 0 failed; §1.96: 0 trades never recorded, `held_trades` 0 and `lastly_performed_corporate_action` 10 rows (each in `applied_corporate_actions`, checked on a copy), both tables gone; §1.95: 37 funds confirmed (SHARES 34, MIXED 2, SILVER 1), 0 not saying; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; rebuild differences 251, as before; sales to enter by code 31 — OK |
| 2026-12-26 | prod | start `m1.100` (ba2eb5b85; PRs #222 to #224: W-751, W-791 to W-799; V85), §1.96, then §1.95 after the start, `deploy-m1.100.sh` | session B, on the owner's word | dump `prod-pre-m1.100.dump` 936145 B; v84 → v85, 0 failed; §1.96: 0 trades never recorded, `held_trades` 0 and `lastly_performed_corporate_action` 11 rows (each in `applied_corporate_actions`, checked on a copy), both tables gone; §1.95: 37 funds confirmed (SHARES 34, MIXED 2, SILVER 1), 0 not saying; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; rebuild differences 272, as before; sales to enter by code 46 — OK |
| 2026-12-26 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.100` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-27 | dev | start `m1.101` (fa0adb96f; PRs #225 to #227: W-752 to W-756, W-801 to W-807; V86) with §1.97's check, `deploy-m1.101.sh` | session B, on the owner's word | dump `dev-pre-m1.101.dump` 1618264 B; v85 → v86, 0 failed; §1.97: no such column before, three empty text columns after; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; rebuild differences 0, as before; sales to enter by code 0 — OK |
| 2026-12-27 | staging | start `m1.101` (fa0adb96f; PRs #225 to #227: W-752 to W-756, W-801 to W-807; V86) with §1.97's check, `deploy-m1.101.sh` | session B, on the owner's word | dump `staging-pre-m1.101.dump` 931278 B; v85 → v86, 0 failed; §1.97: no such column before, three empty text columns after; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; rebuild differences 251, as before; sales to enter by code 31 — OK |
| 2026-12-27 | prod | start `m1.101` (fa0adb96f; PRs #225 to #227: W-752 to W-756, W-801 to W-807; V86) with §1.97's check, `deploy-m1.101.sh` | session B, on the owner's word | dump `prod-pre-m1.101.dump` 936739 B; v85 → v86, 0 failed; §1.97: no such column before, three empty text columns after; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; rebuild differences 272, as before; sales to enter by code 46 — OK |
| 2026-12-27 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.101` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-27 | dev | start `m1.102` (44526246f; PR #228: W-757 to W-759, W-830, W-831; no migration), `deploy-m1.102.sh` | session B, on the owner's word | dump `dev-pre-m1.102.dump` 1621497 B; v86 → v86, 0 failed; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; company events on shares held: none held by the account that signs in; a rate card's preview named the card it would close and wrote nothing; rebuild differences 0, as before — OK |
| 2026-12-27 | staging | start `m1.102` (44526246f; PR #228: W-757 to W-759, W-830, W-831; no migration), `deploy-m1.102.sh` | session B, on the owner's word | dump `staging-pre-m1.102.dump` 937188 B; v86 → v86, 0 failed; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; company events on shares held: 12, each naming a person; a rate card's preview named the card it would close and wrote nothing; rebuild differences 251, as before — OK |
| 2026-12-27 | prod | start `m1.102` (44526246f; PR #228: W-757 to W-759, W-830, W-831; no migration), `deploy-m1.102.sh` | session B, on the owner's word | dump `prod-pre-m1.102.dump` 942504 B; v86 → v86, 0 failed; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; company events on shares held: 13, each naming a person; a rate card's preview named the card it would close and wrote nothing; rebuild differences 272, as before — OK |
| 2026-12-27 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.102` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-27 | dev | start `m1.103` (271fa57fd; PR #229: W-832 to W-836; no migration), `deploy-m1.103.sh` | session B, on the owner's word | dump `dev-pre-m1.103.dump` 1625901 B; v86 → v86; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; entries: the signed-in account has no entries, so 0 of each; rebuild differences 0, as before — OK |
| 2026-12-27 | staging | start `m1.103` (271fa57fd; PR #229: W-832 to W-836; no migration), `deploy-m1.103.sh` | session B, on the owner's word | dump `staging-pre-m1.103.dump` 942971 B; v86 → v86; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; entries: 272 with "e", 43 sold, 6 made by an event, 0 removed, as counted in the database; 186 days add up to the totals; rebuild differences 251, as before — OK |
| 2026-12-27 | prod | start `m1.103` (271fa57fd; PR #229: W-832 to W-836; no migration), `deploy-m1.103.sh` | session B, on the owner's word | dump `prod-pre-m1.103.dump` 948196 B; v86 → v86; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; entries: 393 with "e", 66 sold, 6 made by an event, 0 removed, as counted in the database; 227 days add up to the totals; rebuild differences 272, as before — OK |
| 2026-12-27 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.103` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2026-12-29 | dev | start `m1.104` (247ee6315; PRs #230 to #237: W-808 to W-829, W-837 to W-846; no migration, no SQL), `deploy-m1.104.sh` | session B, on the owner's word | dump `dev-pre-m1.104.dump` 1628449 B; v86 → v86; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; rebuild differences 0, as before — OK |
| 2026-12-29 | staging, prod | `m1.104` (247ee6315; PRs #230 to #237: W-808 to W-829, W-837 to W-846; no migration, no SQL), marked as released | session B, on the owner's word | Not started there: nothing in a database changes, so the owner had it marked as released. Rehearsed twice on a local copy of prod, OK. Staging's run was stopped before its start, after a dump (`staging-pre-m1.104.dump`, 949425 B) and reads; §1.92 not run |
| 2026-12-29 | dev, staging, prod | `m1.105` (dac63886e; PR #238: W-850 to W-854; no migration, no SQL), marked as released | session A, on the owner's word | Not started on any of the three: nothing in a database changes, so the owner had it marked as released. Not rehearsed; checks of PR #238 green, and no file under `src/main/resources` differs from `m1.103` |
| 2026-12-29 | dev, staging, prod | `m1.106` (a812ab802; PR #240: W-855 to W-858; no migration, no SQL), marked as released | session A, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #240 green, and no file under `src/main/resources` differs from `m1.105` |
| 2026-12-29 | dev, staging, prod | `m1.107` (fbe3e227d; PR #239: W-847 to W-849, W-870, W-871; no migration, no SQL), marked as released | session B, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #239 green, and no file under `src/main/resources` differs from `m1.106`; §1.92 not run |
| 2026-12-29 | dev, staging, prod | `m1.108` (6c78e1f6a; PR #241: W-872 to W-876; no migration, no SQL), marked as released | session B, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #241 green, and no file under `src/main/resources` differs from `m1.107`; §1.92 not run |
| 2026-12-29 | dev, staging, prod | `m1.109` (0b78c9957; PR #242: W-859 to W-863; no migration, no SQL), marked as released | session A, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #242 green, and no file under `src/main/resources` differs from `m1.108`; §1.92 not run |
| 2026-12-29 | dev, staging, prod | `m1.110` (3f78cb10b; PR #243: W-877 to W-881; no migration, no SQL), marked as released | session B, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #243 green, and no file under `src/main/resources` differs from `m1.109`; §1.92 not run |
| 2026-12-29 | dev, staging, prod | `m1.111` (38e8fa933; PR #244: W-864 to W-868; no migration, no SQL), marked as released | session A, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #244 green, and no file under `src/main/resources` differs from `m1.110`; §1.92 not run |
| 2026-12-29 | dev, staging, prod | `m1.112` (dd1989610; PR #245: W-882 to W-886; no migration, no SQL), marked as released | session B, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #245 green, and no file under `src/main/resources` differs from `m1.111`; §1.92 not run |
| 2026-12-29 | dev, staging, prod | `m1.113` (01aa64cb9; PR #246: W-869, the pipeline only; PR #247: W-887 to W-889, W-910, W-911; no migration, no SQL), marked as released | session B, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #247 green, and no file under `src/main/resources` differs from `m1.112`; §1.92 not run |
| 2026-12-30 | dev, staging, prod | `m1.114` (5986a7926; PR #248: W-890 to W-894; no migration, no SQL), marked as released | session A, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #248 green. Under `src/main/resources` only `application.yaml` differs from `m1.113`: `logServerErrorDetail: false`, read at the next start. §1.92 not run; §1.98 is looked at again after that start |
| 2026-12-30 | dev, staging, prod | `m1.115` (8fa058943; PR #249: W-912 to W-916; no migration, no SQL), marked as released | session B, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #249 green, and no file under `src/main/resources` differs from `m1.114`; §1.92 not run |
| 2026-12-30 | dev, staging, prod | `m1.116` (d165a6b77; PR #250: W-895 to W-899; no migration, no SQL), marked as released | session A, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #250 green, and no file under `src/main/resources` differs from `m1.115`; §1.92 not run |
| 2026-12-30 | dev, staging, prod | `m1.117` (313fcd2d7; PR #251: W-917 to W-921; no migration, no SQL), marked as released | session B, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #251 green, and no file under `src/main/resources` differs from `m1.116`; §1.92 not run |
| 2026-12-30 | dev, staging, prod | `m1.118` (e71edd61b; PR #252: W-900 to W-904; no migration, no SQL), marked as released | session A, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #252 green, and no file under `src/main/resources` differs from `m1.117`; §1.92 not run |
| 2026-12-30 | dev, staging, prod | `m1.119` (f2506c306; PR #253: W-922 to W-926; no migration, no SQL), marked as released | session B, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #253 green, and no file under `src/main/resources` differs from `m1.118`; §1.92 not run |
| 2026-12-30 | dev, staging, prod | `m1.120` (c761b657c; PR #254: W-905 to W-909; no migration, no SQL), marked as released | session A, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #254 green, and no file under `src/main/resources` differs from `m1.119`; §1.92 not run |
| 2026-12-30 | dev, staging, prod | `m1.121` (17d6fcb2b; PR #255: W-927 to W-931; no migration, no SQL), marked as released | session B, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #255 green, and no file under `src/main/resources` differs from `m1.120`; §1.92 not run |
| 2026-12-30 | dev, staging, prod | `m1.122` (03732fe2c; PR #256: W-950 to W-954; no migration, no SQL), marked as released | session A, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #256 green; under `src/main/resources` one file differs from `m1.121`, `ValidationMessages.properties`, the sentence for a number with too many digits; §1.92 not run |
| 2026-12-30 | dev, staging, prod | `m1.123` (655090020; PR #258: W-955; no migration, no SQL), marked as released | session A, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #258 green, and no file under `src/main/resources` differs from `m1.122`; §1.92 not run |
| 2026-12-30 | dev, staging, prod | `m1.124` (f440075c6; PR #257: W-932 to W-937; no migration, no SQL), marked as released | session B, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #257 green, and no file under `src/main/resources` differs from `m1.123`; §1.92 not run |
| 2026-12-30 | dev, staging, prod | `m1.125` (070b23140; PR #259: W-956; no migration, no SQL), marked as released | session A, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PR #259 green, and no file under `src/main/resources` differs from `m1.124`; §1.92 not run |
| 2026-12-31 | dev, staging, prod | `m1.126` (88e1f8421; PRs #261 to #266: W-939 to W-943, W-957 to W-965; no migration, no SQL), marked as released | session B, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PRs #261 to #266 green; under `src/main/resources` the claim catalogue and its two lock files differ from `m1.125`; §1.92 not run |
| 2026-12-31 | dev | start `m1.127` (a57d82d96; PRs #267, #269, #270: W-944, W-945, W-966 to W-968; V87, V88) with §1.86's and §1.99's checks, `deploy-m1.127.sh` | session B, on the owner's word | dump `dev-pre-m1.127.dump` 1759737 B; v87 → v88, 0 failed; V87 was already on file from an earlier start, so only V88 was applied; after: both tables and the column, all empty; lots 484, trades 1007, movements 4, sales 408, charges 990, the same before and after with their units and amounts; rebuild differences 0, as before — OK |
| 2026-12-31 | staging | start `m1.127` (a57d82d96; PRs #267, #269, #270: W-944, W-945, W-966 to W-968; V87, V88) with §1.86's and §1.99's checks, `deploy-m1.127.sh` | session B, on the owner's word | dump `staging-pre-m1.127.dump` 949425 B; v86 → v88, 0 failed; after: both tables and the column, all empty; lots 776, trades 1151, movements 3, sales 228, charges 475, the same before and after with their units and amounts; rebuild differences 251, as before — OK |
| 2026-12-31 | prod | start `m1.127` (a57d82d96; PRs #267, #269, #270: W-944, W-945, W-966 to W-968; V87, V88) with §1.86's and §1.99's checks, `deploy-m1.127.sh` | session B, on the owner's word | dump `prod-pre-m1.127.dump` 954433 B; v86 → v88, 0 failed; after: both tables and the column, all empty; lots 863, trades 1278, movements 3, sales 261, charges 475, the same before and after with their units and amounts; rebuild differences 272, as before — OK |
| 2026-12-31 | dev, staging, prod | §1.92 (W-654), read-only, after `m1.127` | session B | `static data: 0 differences between dev, staging, prod` — OK |
| 2027-01-01 | dev, staging, prod | `m1.128` (1767ff9b9; PRs #271, #273: W-968b, W-969; no migration, no SQL), marked as released | session A, on the owner's word | Not started on any of the three: nothing in a database changes, so it is marked as released (owner's rule, 2026-12-29). Not rehearsed; checks of PRs #271 and #273 green; under `src/main/resources` only rule pack files differ from `m1.127`; §1.92 not run |
