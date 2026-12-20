# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586e e2 closed (D-1449). Open: W-582 (approval), W-586e e3 – e4 (plans), W-598 – W-601.
Stage           : Stage 6 done for W-586e e2; pushed to m1.38 (no PR yet).
Last item commit: "portfolio W-586e: hold a sale rather than match a lot across an uncovered upload gap — the file's period commits with the first family that uses it"
Branch / PR     : m1.38 (from origin/master d9e4d1b5; no PR yet); PRs #132 and #133 open on their own branches.
Current position: m1.37 (V70) on dev, staging, prod; m1.38 holds W-586e e2 (no migration). Next D-row: D-1450. Next W-id: W-602. Next runbook §1.65; latest Flyway V70.
Files touched   : none (untracked AGENTS.md, .DS_Store, .mcp.json are not ours).
Next step       : Check the m1.38 pipeline once a PR is open; owner chooses: plan W-586e e3 (openings as checkpoints), or W-582.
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
