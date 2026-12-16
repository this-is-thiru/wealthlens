# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-583 BUILT, awaiting Claude's review: a broker file's buyback pair pends whichever leg it lists first (plans/W-583.md). Batch 4 DONE: W-577 (D-1410), W-579 (D-1411), W-540l2 (D-1412).
Stage           : PR #126 stays open; m1.33 is held for W-583's review. W-583 is committed locally, not pushed.
Last item commit: "portfolio W-583: order a buyback pair's sale before its buy — the window was never reached when Fyers listed the buy first"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562, W-540n2a0, W-540n2a, W-568, W-540n2b, W-569, W-540q1, W-540q2, W-570, W-571, W-540l1, W-525a, W-525b, W-526, W-572, W-573 – W-579, W-540l2, W-583.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1413. Next W-id: W-585. V58 & §1.55 pending deploy; next runbook §1.59; latest Flyway V65.
Files touched   : none uncommitted once the W-583 commit is in. Untracked, not ours: AGENTS.md, .DS_Store.
Next step       : Read the gate job of PR #126 (red: fix first). Claude reviews W-583 (integration classes on the pipeline); on review and push, then the m1.33 release. WL-A-2 republished after the W-583 commit (§1.58 added).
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
