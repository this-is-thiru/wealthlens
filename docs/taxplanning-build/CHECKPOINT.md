# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Batch 2 DONE: W-573 (D-1405), W-574 (D-1406), W-578 (D-1407); reviewed with the fixes in 430f9a7e, 2026-12-16.
Stage           : PR #126 stays open; m1.33 is held for batch 3 (W-575, W-576) and batch 4 (W-577, W-579, W-540l2). Batch 2's integration tests first run on the pipeline after the push.
Last item commit: "portfolio W-574: refuse voiding half a gift, keep merged lots' charges and name V62 in the schema test — batch 2 review"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562, W-540n2a0, W-540n2a, W-568, W-540n2b, W-569, W-540q1, W-540q2, W-570, W-571, W-540l1, W-525a, W-525b, W-526, W-572.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1408. Next W-id: W-581. V58 & §1.55 pending deploy; next runbook §1.58; latest Flyway V62.
Files touched   : none uncommitted once the close-out commit is in. Untracked, not ours: AGENTS.md, .DS_Store.
Next step       : Push api-collection (79f1534) first, then the branch, on the owner's word; republish WL-A-2; read the gate job of PR #126. Green: OpenCode builds batch 3 (plans/batch-3-handoff.md).
Rules learned   : Coordinator plans & reviews; OpenCode executes approved batches and stops before commit. PR CI unit/integration jobs can show success because failure.ignore=true; the gate job is the failure signal. Custody transfers replay per key with outward reservations; gifts use V61 previous owner date/counterparty holder and refuse ESOP lots under 1961 s.47(iii). Adding constructor dependencies breaks Mockito @InjectMocks tests that lack the new mocks; run tests naming changed classes before commit. Zerodha external tradebook reuses the 13-column header; IPO rows have blank ISIN and Trade ID/Order ID IPO, so classify by row shape. A unit fixture that uses the buy id as the lot id, or zero charges, hides replay defects: test live, then rebuild, and expect no difference. At most two subagents at a time.
Flags for owner : Until m1.33 is deployed: perform no merger, consolidation, scheme merger, segregation, partly-paid call or entitlement lapse, and rename or merge no stock or holder with an IPO/ESOP movement. Wanted: the JPL credit date; one real NSE and BSE action export. W-567 and W-580 after m1.33.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
