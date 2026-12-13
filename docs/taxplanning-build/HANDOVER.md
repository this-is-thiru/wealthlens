# Handover — Claude Code → Codex (2026-12-13)

Read `AGENTS.md`, then `CHECKPOINT.md` (where the work stands), then this note. It holds how the owner works, which the repo
does not record elsewhere. Delete it once Codex has taken it into its own notes.

## Where the work stands

- **Releases:** m1.31.1 (v55) on staging and prod, m1.31 (v55) on dev. No pending one-time runbook entry from them.
- **Open PR #124** (branch `m1.31.1-runlog`): `94ba937d` (the m1.31.1 run log, W-559, D-1372; gate green) and `afdff18f`
  (W-489c, D-1373; gate run 49106105750 was in progress at handover). Check it with
  `gh run view 49106105750 --json conclusion`. If red, read `gh run view <id> --log-failed`, fix it as its own small item
  (next W-id, next D-row), and commit onto the same branch.
- **Next item:** W-489d, then W-550, from `docs/taxplanning-build/plans/W-489d.md` (approved). Each is built whole, reviewed
  once, and committed with its own D-row. W-489d also adds the **W-562** row to `BACKLOG.md` (D4: whether acquisition charges
  belong in a cost taxed on receipt, which needs the section read from a Gazette copy).
- **Counters:** next D-row D-1374, next W-id W-563, next runbook entry §1.54, next Flyway V56.
- **Open owner question:** 21 old dumps (m1.19, m1.25 – m1.29, w399, per database) are still in `~/wealthlens-runs`. Delete only on
  the owner's word.

## How the owner works

- **Roles:** until now Claude planned and reviewed and opencode built. The owner relays reports and wants big batches and
  short answers. Don't spend the session on small separate steps.
- **Words that authorise, and nothing less:**
  - "X approved" approves a plan only.
  - "commit and push" authorises a commit.
  - "you fix F1–Fn, then commit and push" means fix the review findings yourself, then commit.
  - "run the <env> deploy" authorises running that one deploy against a real database. CLAUDE.md says a session never runs
    against a real database; this word is the owner's override, one environment at a time, recorded in the D-row.
- **Commits:**
  - Name every path: `git add <paths> && git diff --cached --stat && git commit`. Never stage another agent's files.
  - Untracked `AGENTS.md` and `.DS_Store` stay out.
  - No AI attribution anywhere.
  - Subject: `<scope> W-nnn: <imperative> — D-nnnn`.
  - Update `CHECKPOINT.md` first, so its "Last item commit" is the commit's own subject.
  - One PR at a time: add commits to the open PR's branch. Work from a branch, never `master`.
- **Closing an item:**
  - Remove its `BACKLOG.md` row and add its D-row to `DECISIONS.md`: what the owner said, verbatim, what changed, and the
    tests and their counts.
  - Tick or mark "not taken" every plan step. When a plan still holds later items, move them to their own plan file first,
    or `FinishedPlanTest` fails.
  - Run `FinishedPlanTest` before the commit.
- **Runbook:** after any commit touching `post-deployment-runbook.md`, republish YouTrack article WL-A-2:
  `python3 -I docs/taxplanning-build/tools/youtrack_publish_runbook.py WL-A-2 docs/taxplanning-build/post-deployment-runbook.md`.
  Read it back with the token in `~/.config/youtrack/token`, and never print the token.
- **Deploys:** `~/wealthlens-runs/deploy-<tag>.sh dev|staging|prod`, modelled on `deploy-m1.31.sh`. It dumps, checks before
  and after, starts the app, runs the read-only rebuild dry run and prints a run-log line. The run-log rows go into the runbook.
  Dumps are deleted at the owner's word.
- **Commands for the owner** are complete copy-paste blocks, with no `#` comments and no `!` (zsh).
- **Privacy:** never put the owner's email in an external request.

## Build traps met this session

- **The machine runs hot:** run Maven under `nice -n 19`, with at most 6 classes per `-Dtest`. Never run the full tiers or
  `-Pbenchmark` locally; the pipeline runs them. Push, then check the run id later.
- **Integration tests need** `DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock`.
- **`-Dtest=Name` skips `@Nested` classes:** use `-Dtest='Name*'`. A report saying "Tests run: 0" means you ran it wrong.
- **Old reports:** when compilation fails, the old surefire reports stay behind. Check the timestamps, or run `test-compile`
  first.
- **The pre-commit hook** runs `./mvnw validate` (Checkstyle, Spotless). The traps it caught:
  - `CyclomaticComplexity` 12: extract a method.
  - Unused imports.
  - `./mvnw spotless:apply` fixes format.
- **Coverage:** `taxengine`'s branch-coverage gate (90 % / 85 %) fails on branches no test reaches. Don't add unreachable guards.
- **A runbook entry calling an API** needs a test that posts the exact request through the route. W-540g's did not, and §1.51
  failed on staging and prod (W-561).
- **A new table** moves `SchemaPerModuleIntegrationTest`'s count; a new table holding emails needs
  `UserRecordsErasureService` and `AccountErasureIntegrationTest`.
- **Rule-pack JSON changes need a relock:** `zsh docs/taxplanning-build/tools/run_relock.sh 1 <scratch dir>` from the repo root,
  with the scratch directory made first.
- **Zsh:** a glob that matches nothing aborts the whole command. Name the files.
