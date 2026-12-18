# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586b (a short sale in an import is held, not refused), plan approved (D-1426): plans/W-586b.md, C1 – C5. W-586a built (0b6d1588), released with it.
Stage           : Plan committed; Codex builds next.
Last item commit: "docs W-586b: approve holding a sale with no holding before it — released by an opening; W-596 placed for old symbols"
Branch / PR     : m1.33-runlog; no open PR (m1.35 merged as eb827aac).
Current position: m1.35 (v65) on dev, staging, prod; W-586a (V66) committed, not released. Next D-row: D-1427. Next W-id: W-597. Next runbook §1.60; latest Flyway V66.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Codex builds W-586b from plans/W-586b.md (C1 – C4 and its Tests list), runs validate and the named tests, stops before commit and reports.
Rules learned   : Opening date controls availability and the stated acquisition date controls FIFO and the buy date. The ordinary sale writer and replay both carry the stated acquisition mode.
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.33-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
