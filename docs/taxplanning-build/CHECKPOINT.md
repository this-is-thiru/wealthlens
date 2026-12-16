# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-573 – W-579 and W-540l2 (revision 2) APPROVED by the owner (2026-12-16), from the review of every commit after f0e87de8; not built yet.
Stage           : PR #126 is green (run 49803133517) but **m1.33 is held**: W-575, W-576, W-577 and W-579 are defects in it; W-573, W-574 and W-578 are live since m1.32.
Last item commit: "test W-572: repair W-526 PR #126 CI gate fixtures — D-1404"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562, W-540n2a0, W-540n2a, W-568, W-540n2b, W-569, W-540q1, W-540q2, W-570, W-571, W-540l1, W-525a, W-525b, W-526, W-572.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1405. Next W-id: W-580. V58 & §1.55 pending deploy; next runbook §1.56; latest Flyway V61.
Files touched   : none uncommitted once the plans commit is in. Untracked, not ours: AGENTS.md, .DS_Store. While OpenCode builds batch 2 its local commits sit on top, unpushed.
Next step       : OpenCode builds batch 2 (plans/batch-2-handoff.md: W-573, W-574, W-578; one local commit each, no push); Claude then reviews it once. Then batch 3 (W-575, W-576), batch 4 (W-577, W-579, W-540l2), release m1.33.
Rules learned   : Coordinator plans & reviews; OpenCode executes approved batches and stops before commit. PR CI unit/integration jobs can show success because failure.ignore=true; the gate job is the failure signal. Custody transfers replay per key with outward reservations; gifts use V61 previous owner date/counterparty holder and refuse ESOP lots under 1961 s.47(iii). Adding constructor dependencies breaks Mockito @InjectMocks tests that lack the new mocks; run tests naming changed classes before commit. Zerodha external tradebook reuses the 13-column header; IPO rows have blank ISIN and Trade ID/Order ID IPO, so classify by row shape. A unit fixture that uses the buy id as the lot id, or zero charges, hides replay defects: test live, then rebuild, and expect no difference. At most two subagents at a time.
Flags for owner : Until fixed: perform no merger, consolidation, scheme merger, segregation, partly-paid call or entitlement lapse, and rename or merge no stock or holder with an IPO/ESOP movement. Wanted: the JPL credit date; one real NSE and BSE action export. W-567 after m1.33. W-525a adds V60, W-526 V61.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
