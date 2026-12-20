# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586e e3a approved (D-1450), C3/C4 revised (D-1451 – D-1453); Codex builds from plans/batch-8-handoff.md. Open: W-582 (approval), W-586e e3b – e4 (plans), W-598 – W-602.
Stage           : Stage 3 (build) handed off; Claude reviews when Codex reports "W-586e e3a built".
Last item commit: "docs W-586e: revise e3a so a due corporate action waits and sale charges are written without gains — every trade-path write has one step (D-1453)"
Branch / PR     : m1.38 (from origin/master d9e4d1b5; no PR yet); PRs #132 and #133 open on their own branches.
Current position: m1.37 (V70) on dev, staging, prod; m1.38 holds W-586e e2 (no migration). Next D-row: D-1454. Next W-id: W-603. Next runbook §1.66 (§1.65 is e3a's, D-?); latest Flyway V70.
Files touched   : none (untracked AGENTS.md, .DS_Store, .mcp.json are not ours).
Next step       : Review Codex's e3a build narrowly (diff, the plan's classes, both bites, the red-test answer); the owner commits.
Rules learned   : A file-wide fact a figure depends on commits in the same transaction as that figure (D-1448). In CoveredPeriodsIntegrationTest, GETs go through HttpClient — a RestAssured GET throws there.
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.38
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
