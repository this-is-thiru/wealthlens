# Batch 1 — hand-off to opencode (2026-12-12)

Claude plans and reviews; opencode builds. Build in this order, one local commit each, **no push**, then stop and say "batch 1 built" with, per item: the commit hash, the classes run with their `Tests run:` lines, the bite result, and anything you stopped on.

1. `W-548.md` — CI pins its plugins.
2. `W-489f.md` — imports, no behaviour change.
3. `W-489e.md` — tax-engine dead weight (rows 1 – 7 only).
4. `W-509.md` — P&L exact sums.
5. `W-540d4.md` — drafts marked stale.

**Resume (2026-12-12, after review of W-548, W-489f, W-489e — all accepted, now 72bb4846, 4501ddd1, a33ea237 with their D-rows):** W-509's plan is revised (read it whole again), then W-540d4. The three built commits are pushed; build on top of them.

Before each: `git status` clean except `AGENTS.md`/`.DS_Store`; read the plan whole. Do not edit `BACKLOG.md`, `DECISIONS.md`, `CHECKPOINT.md` — Claude does at review. Runbook only where a plan says so (W-540d4 §1.49).
