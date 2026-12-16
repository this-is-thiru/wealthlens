# Batch 2 — hand-off to opencode (fixes to what is live; 2026-12-16)

Claude plans and reviews; opencode builds. Build in this order: one local commit per item, **no push**, then stop and say "batch 2 built".

1. `W-573.md` — conversions, lapses and mergers.
2. `W-574.md` — availability date, renames and merges, voiding a movement.
3. `W-578.md` — draft revisions.

**Before each item:** `git status` clean except `AGENTS.md` and `.DS_Store`; read the whole plan; write the plan's §Tests first and see them fail on today's code.

**Rules for the batch**
- Build only what the plan says. If the plan is wrong, stop that item, change nothing further and say what you found (R13).
- Run only the classes the plan names, plus unit tests that name a class you changed. No full tier, no integration class locally; write the integration tests and leave them to the pipeline.
- An expected value changes only where the plan says so (R3).
- A migration takes the next free Flyway number at the time you build it. Never edit V56 – V61.
- The runbook changes only where the plan says so. Leave `BACKLOG.md`, `DECISIONS.md`, `CHECKPOINT.md` and the plans' steps to Claude's review.
- No attribution line in any commit.

**Watch for**
- W-573: assert the whole stored lot list, never a filtered part; that is how the defect was missed. The two segregated-portfolio tests that expect 90 and 10 units change, as the plan says.
- W-574: `AssetEntity` gains a column, so grep its all-arguments constructor and every fixture. The new route needs its `api-collection` request; push nothing in the submodule, and report its local commit.

**Report, per item:** the commit hash; each class run with its `Tests run:` line; which new tests failed before the fix and their message; anything you stopped on.

**After the review:** Claude reviews the batch once; on the owner's word it is pushed and the pipeline's `gate` job is read. Then batch 3.
