# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-525a DONE (D-1401) — custody transfer schema V60, service & API; W-525b + W-526 AWAITING_REVIEW.
Stage           : W-525a committed and pushed; W-525b (59/59) and W-526 (63/63) verified locally awaiting separate commits.
Last item commit: "portfolio W-525a: record own-account custody transfers with undoable lot links — D-1401"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562, W-540n2a0, W-540n2a, W-568, W-540n2b, W-569, W-540q1, W-540q2, W-570, W-571, W-540l1, W-525a.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1402 (W-525b), D-1403 (W-526). Next W-id: W-572. V58 & §1.55 pending deploy; next runbook §1.56; latest Flyway V61.
Files touched   : W-525b + W-526 code/tests/docs/api-collection/plans uncommitted pending their separate commits. Untracked: AGENTS.md, .DS_Store.
Next step       : Commit W-525b (D-1402) separately with its api-collection gitlink, then W-526 (D-1403), then push to PR #126 and verify CI integration tier.
Rules learned   : Coordinator plans & reviews; OpenCode executes approved batches and stops before commit. Custody transfers replay per key with outward reservations; gifts use V61 previous owner date/counterparty holder and refuse ESOP lots under 1961 s.47(iii).
Flags for owner : W-525a V60 adds 2 portfolio tables (14 -> 16); W-526 V61 adds 2 nullable movement columns. Integration tests run on CI after commit.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
