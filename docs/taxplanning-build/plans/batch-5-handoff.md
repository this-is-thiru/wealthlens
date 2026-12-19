# Batch 5 — hand-off to Gemini (W-586c; 2026-12-19)

Claude plans and reviews; Gemini builds (Codex is out of its session limit). The plans say "Codex": read that as you.

**Build now:** `plans/W-586c.md` only — approved as D-1429 (`DECISIONS.md`). Every other plan dated 2026-12-19 (W-585, W-582,
W-597, W-596, W-591, W-586e) is waiting for the owner's approval: do not build them until this file names them.

**Before you start:** `git status` shows only these, all Claude's and uncommitted — do not edit, stage or commit any of them:
`BACKLOG.md`, `CHECKPOINT.md`, `DECISIONS.md`, the seven new `plans/W-*.md`, this file, and the untracked `AGENTS.md`,
`GEMINI.md`, `.DS_Store`. Read the whole of `plans/W-586c.md` and its decision row D-1429. Write the plan's tests (hand figures
1 – 8) first and see each fail on today's code.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- Run only the classes you add or change and the unit tests that name a class you changed; Checkstyle and Spotless with
  `./mvnw validate`. No full tier, no `-Pbenchmark`; write integration tests and leave them to the pipeline.
- The migration is `V67__lot_cost_evidence.sql` (V66 is the latest). Append its description to
  `FlywaySchemaBaselineIntegrationTest`'s list — the PR #130 gate failed once without it.
- A new field on a service is `null` in `@InjectMocks` tests with no compile error: grep the tests of every service you change
  and run them.
- Runbook §1.60 is yours to write, as the plan says, with SQL read from V66's column names; leave `(D-?)` for Claude.
- Change no expected value the plan does not name. Leave `BACKLOG.md`, `DECISIONS.md`, `CHECKPOINT.md` and the plan's steps to
  Claude's review.
- **Do not commit and do not push.** Leave the change in the working tree; the owner commits after Claude's review.
- No attribution line anywhere (no AI, Claude, Gemini or Co-Authored-By).

**Report:** the files changed; each class run with its `Tests run:` line; which new tests failed before the change and with what
message; the bite (drop the `UNKNOWN_COST` refusal → figure 1's tax test fails) and its revert; anything you stopped on.
Then say "W-586c built".
