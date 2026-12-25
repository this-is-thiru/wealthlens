# W-351d — the operations review: findings

Pass d of W-351 (`plans/W-351d.md` (tag docs-history-m6), approved C1a, C2a): the deploy runbook's §0, §1 (its three remaining entries), §2 and
§3, and `~/wealthlens-runs/deploy-m1.22.sh`, read against `plans/W-351.md` (tag docs-history-m6)'s nine defect classes. Read 2026-12-05.

**How the statements were run.**
- The database was a throwaway `postgres:18` container: the image the runbook's `PSQL` uses (`post-deployment-runbook.md:61`).
- It was built by applying the 32 Flyway scripts in version order under `search_path=wealthlens`, as Flyway's
  `default-schema: wealthlens` does (`application.yaml:33`).
- It ended with the same tables per schema that `deploy-m1.22.sh:42` expects of a real database: `auth 3, brokercharges 8,
  corporate 3, portfolio 9, shared 7, taxplanning 26`. Flyway's own history table in `wealthlens` is absent, since no
  Flyway ran.
- Each statement then ran verbatim through the runbook's `PSQL` function, from a second `postgres:18` container with the
  working folder mounted at `/w`. This is closer to the owner's run than the planned `execInContainer`, which has no
  `/w` mount.
- Both containers and the network were removed afterwards. Nothing ran against dev, staging or prod.

## Slice — the runbook and the deploy script

**Read whole:** `post-deployment-runbook.md:36` – `:261`; `deploy-m1.22.sh:1` – `:103`.

**Checked and holding:**
- **§0.1:**
  - Every variable named is read: `DATABASE_URL`, `DATABASE_USERNAME` and `DATABASE_PASSWORD` at
    `application.yaml:11` – `:13`, `JWT_SECURITY_KEY` at `:61`, `PRIVACY_CONTACT` at `:64`.
  - The role grant matches what is stored: `user_details.roles` is `TEXT`, and registration writes `USER`
    (`AuthService.java:59`).
  - Run twice, the grant answered `UPDATE 1`, then `UPDATE 0`.
- **§0.2:** `SHOW search_path` read back the seven schemas. No `insurance` schema exists to be missed: V23 dropped its
  tables and V25 made none.
- **§2:**
  - Both log lines exist as quoted: `ChargeReadinessAuditor.java:33` (which adds "on file") and `:37`.
  - `shipped-years.json` names 2025-26 and 2026-27.
- **§3:**
  - The routes exist: `GET …/charge-schedules/drift` (`ChargeSchedulePublishingController.java:100`), `PUT
    …/{scheduleCode}/shipped` (`:53`) and `POST /seed` (`:81`).
  - `differingFields` is a field of `ChargeScheduleDrift`.
  - A card is one row: its rules are `rules_json` (`brokercharges/V8__brokercharges.sql:4` – `:22`). So the restore's
    `DELETE` + `INSERT … SELECT *` touches no child table, and with the file found it answered `COPY 1`, `DELETE 1`,
    `INSERT 0 1`.
- **§1.3, §1.5, §1.11:**
  - The routes exist: `/instrument-aliases`, `/instrument-fund-shares` and `/instrument-bond-facts` (their
    `*AdminController.java:25`).
  - The bodies' fields match `InstrumentAliasesRequest`, `InstrumentFundSharesListRequest` and
    `InstrumentBondFactsListRequest`, and the answers carry `created` and `skipped`.
  - The three backups to `/w/…` and the deletes by `created_at` ran.
  - §1.11's bond query ran.
- **The deploy script:**
  - All 32 versions are whole numbers, so `version::int` (`:46`, `:76`, `:77`) cannot fail on a dotted one.
  - The fixed 32 is the version m1.22 starts from (`:2`).
  - `:43`'s count by schema ran and gave the figures above.
  - The app's port is the default 8080 (no `server.port`), which `:84` calls.

### O-1 · S3 · class 3 (a name that does not exist) — §3's rate-card backup is written where it is lost, so its way back cannot run → W-494

- **Where:** `post-deployment-runbook.md:231` writes `\copy (…) TO 'charge-schedule-CODE.csv'`, and `:252` reads
  `\copy restore_card FROM 'charge-schedule-CODE.csv'`.
  - `PSQL` runs `psql` in a `--rm` container whose working folder is `/`: `docker image inspect postgres:18` gives an
    empty `WorkingDir`.
  - Only `/w` is the owner's folder (`:61`). Every other backup in the runbook writes to `/w/…` (`:94`, `:137`,
    `:175`, `:205`).
- **Input → wrong outcome:** run verbatim, step 2 printed `COPY 1` (the "Expected" of `:234`) and left the folder
  empty.
  - The way back then printed `charge-schedule-CODE.csv: No such file or directory` and stopped before its `DELETE`,
    so the card stayed as it was.
  - So step 3's `PUT …/shipped` overwrites a stored card that was never backed up, while the check said it was.
  - With `/w/` in both paths, the same run gave `COPY 1`, a file in the folder, then `DELETE 1`, `INSERT 0 1`.
  - §3 has not run yet: there is no run-log line for it, so no backup has been lost.
- **Fix:** write `/w/charge-schedule-CODE.csv` at `:231` and `:252`, and add "the file is in your folder" to step 2's
  Expected.

### O-2 · S4 · classes 3 and 9 (removed after use) — §1 keeps start steps that ran everywhere; one now fails, and a number is reused → W-495

- **Where:** §1.3's "At the start" (`:114`) and §1.5's "Before the start" and "At the start" (`:148`, `:151`).
  - V15 ran on all three databases with m1.10 (run log `:271`, `:275`, `:279`), and V18 with m1.12 (`:291` – `:293`).
  - CLAUDE.md "Operations" says an entry goes once its run is logged for every database. §1.11 was trimmed that way to
    its owner's part (`:82`); §1.3 and §1.5 were not.
- **Input → wrong outcome:**
  - §1.5's precheck, `SELECT count(*) FROM trade_outcomes WHERE instrument_sub_class IS NOT NULL;`, now answers
    `ERROR: column "instrument_sub_class" does not exist` (exit 3): V18 dropped that column.
  - The number "§1.5" is used twice: `:73` says "§1.5 (V17) … removed after use", while `:141` is §1.5, W-437a's V18.
- **Fix:** cut §1.3 and §1.5 down to the owner's register steps and way back, as §1.11 was cut, and stop reusing a
  removed entry's number.
- **Also in the fix:**
  - §2.3 (`:215`) says new scripts apply "to schema `wealthlens`". Since V25 each script names its module's schema
    (`portfolio/V26__…sql:3`), and only the history is in `wealthlens`.
  - §2.2 quotes `Charges engine ready: N rate card(s)` without the logged "on file". This is harmless, since the
    script's grep at `deploy-m1.22.sh:72` matches the prefix.

### Noted, not placed

- **The deploy script is outside git** (`~/wealthlens-runs`; W-351d R1). It holds each host and `OWNER_EMAIL`, which is
  why it lives there, and the next release's script is copied from it. Nothing in it was found wrong.
- **`deploy-m1.22.sh:49` and `:80` count `pg_stat_activity` rows by `application_name`.** Behind Neon's proxy this
  cannot be reproduced on a container (R2). It is unverified and left as it is; the run log shows the expected pool of 3
  on every database.
- **For W-351e:** no test reads a runbook statement or log line, so a renamed column (as with O-2) or log line fails no
  build. The test pass is to sample this.

## Close

- **One slice read; two findings placed:**
  - O-1 → W-494;
  - O-2 → W-495;
  - both in Phase 2 (Operations), the phase for a database's operations. The plan named Phase 1 or 4 before reading,
    but Phase 2 is the right one.
- No code, runbook or script was changed. D-1254.
