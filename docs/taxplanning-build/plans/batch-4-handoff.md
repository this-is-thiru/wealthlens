# Batch 4 — hand-off to opencode (tax gaps, small gaps and the Zerodha IPO rows; 2026-12-16)

Claude plans and reviews; opencode builds. Build in this order: one local commit per item, **no push**, then stop and say "batch 4 built".

`W-577` is done (built by Claude, D-1410); do not touch it. What is left:

1. `W-579.md` — exchange files, chit calculator, runbook.
2. `W-540l2.md` — IPO rows as IPO credits.

**Before each item:** `git status` clean except `AGENTS.md` and `.DS_Store`; read the whole plan; write the plan's §Tests first and see them fail on today's code.

**Rules for the batch**
- Build only what the plan says. If the plan is wrong, stop that item, change nothing further and say what you found (R13).
- Run only the classes the plan names, plus unit tests that name a class you changed. No full tier, no integration class locally; write the integration tests and leave them to the pipeline.
- An expected value changes only where the plan says so (R3).
- A migration takes the next free Flyway number at the time you build it. Never edit V56 – V65.
- The runbook changes only where the plan says so. Leave `BACKLOG.md`, `DECISIONS.md`, `CHECKPOINT.md` and the plans' steps to Claude's review.
- No attribution line in any commit.

**Start only after W-577 is pushed and its pipeline is green.**

**Watch for**
- W-579: revised 2026-12-16 from two real exports (defects 3, 8 – 10). Build test files in the same shape; never copy or read the owner's files.
- W-540l2: no value from the owner's sample in any test.

**Report, per item:** the commit hash; each class run with its `Tests run:` line; which new tests failed before the fix and their message; anything you stopped on.

**After the review:** as batch 2. Then m1.33 is released with everything on the branch.
