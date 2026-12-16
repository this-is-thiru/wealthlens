# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Batch 3 DONE: W-575 (D-1408), W-576 (D-1409); reviewed with the fixes in b60ca3f5, 2026-12-16. Batch 2 is green (run 49826787677).
Stage           : PR #126 stays open; m1.33 is held for batch 4 (W-577, W-579, W-540l2). Batch 3's integration tests first run on the pipeline after the push.
Last item commit: "portfolio W-575: keep a sale's charge through replay, restore an undone lot whole and refuse late trades only for moved lots — batch 3 review"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562, W-540n2a0, W-540n2a, W-568, W-540n2b, W-569, W-540q1, W-540q2, W-570, W-571, W-540l1, W-525a, W-525b, W-526, W-572, W-573 – W-576, W-578.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1410. Next W-id: W-582. V58 & §1.55 pending deploy; next runbook §1.58; latest Flyway V64.
Files touched   : none uncommitted once the close-out commit is in. Untracked, not ours: AGENTS.md, .DS_Store.
Next step       : Push api-collection first, then the branch, on the owner's word; republish WL-A-2; read the gate job of PR #126. Green: OpenCode builds batch 4 (plans/batch-4-handoff.md). Red: fix first.
Rules learned   : Coordinator plans & reviews; OpenCode executes approved batches and stops before commit. PR CI unit/integration jobs can show success because failure.ignore=true; the gate job is the failure signal. Custody transfers replay per key with outward reservations; gifts use V61 previous owner date/counterparty holder and refuse ESOP lots under 1961 s.47(iii). Adding constructor dependencies breaks Mockito @InjectMocks tests that lack the new mocks; run tests naming changed classes before commit. Zerodha external tradebook reuses the 13-column header; IPO rows have blank ISIN and Trade ID/Order ID IPO, so classify by row shape. A unit fixture that uses the buy id as the lot id, or zero charges, hides replay defects: test live, then rebuild, and expect no difference. At most two subagents at a time.
Flags for owner : Until m1.33 is deployed: perform no merger, consolidation, scheme merger, segregation, partly-paid call or entitlement lapse, and rename or merge no stock or holder with an IPO/ESOP movement. Wanted: the JPL credit date. The real NSE and BSE exports were received 2026-12-16 and W-579 is revised from them. W-567 and W-580 after m1.33.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
