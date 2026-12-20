# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586e e2 approved (D-1445), C3 settled by D-1448 (supersedes D-1446, D-1447); Codex resumes from plans/batch-7-handoff.md. Open: W-582 (approval), W-586e e3 – e4 (plans), W-598 – W-601.
Stage           : Stage 3 (build) handed off; Claude reviews when Codex reports "W-586e e2 built".
Last item commit: "docs W-586e: store a file's covered period with its first committed family — e2 revisions that kept a figure from depending on an unsaved period (D-1446 – D-1448)"
Branch / PR     : m1.38 (from origin/master d9e4d1b5; no PR yet); PRs #132 and #133 open on their own branches.
Current position: m1.37 (V70) on dev, staging, prod. Next D-row: D-1449. Next W-id: W-602. Next runbook §1.65 (§1.64 is e2's, D-?); latest Flyway V70.
Files touched   : none (untracked AGENTS.md, .DS_Store, .mcp.json are not ours).
Next step       : Review Codex's e2 build narrowly (diff, the plan's classes, one bite, the C3 transaction finding); the owner commits.
Rules learned   : A file-wide fact a figure depends on must commit in the same transaction as that figure; broker imports commit per holding family (TradeCollisionRetry).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.38
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
