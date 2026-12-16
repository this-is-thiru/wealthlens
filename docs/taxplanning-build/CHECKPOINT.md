# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Batch 4 part: W-577 DONE (D-1410), built by Claude. Batch 3 DONE: W-575 (D-1408), W-576 (D-1409).
Stage           : PR #126 stays open; m1.33 is held for W-579 and W-540l2 (OpenCode builds both).
Last item commit: "taxengine W-577: tax long-term ESOP sales and old buybacks and flag a dividend entered twice — D-1410"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562, W-540n2a0, W-540n2a, W-568, W-540n2b, W-569, W-540q1, W-540q2, W-570, W-571, W-540l1, W-525a, W-525b, W-526, W-572, W-573 – W-578.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1411. Next W-id: W-583. V58 & §1.55 pending deploy; next runbook §1.58; latest Flyway V65.
Files touched   : none uncommitted once the close-out commit is in. Untracked, not ours: AGENTS.md, .DS_Store.
Next step       : Push on the owner's word; republish WL-A-2 (§1.55 changed); read the gate job of PR #126. Green: OpenCode builds W-579 and W-540l2 (plans/batch-4-handoff.md). Red: fix first.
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
