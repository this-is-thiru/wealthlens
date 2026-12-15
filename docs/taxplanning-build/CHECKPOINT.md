# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-568 DONE (D-1393) & W-540n2b DONE (D-1394) — entire W-540n2 buyback family complete; pushed to PR #126.
Stage           : Ready to check PR #126 CI run and release m1.33 (V58 + §1.55), or await external inputs (W-525, W-540l, W-540q).
Last item commit: "taxplanning W-540n2b: add buyback-by-period rules, derived dividend receipts, and independent recomputation — D-1394"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562 (D-1390), W-540n2a0 (D-1391), W-540n2a (D-1392), W-568 (D-1393), W-540n2b (D-1394).
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1395. Next W-id: W-569. V58 & §1.55 pending deploy (WL-A-2 published; W-567 / WL-60 removes §1.55 after deploy); next runbook §1.56; next Flyway V59.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : Check PR #126 CI run on W-540n2b head; when green, release/deploy m1.33 (V58 + §1.55) or pick next item (W-525 needs S2/S3, W-540l needs Zerodha sample, W-540q needs source/CSV design).
Rules learned   : Derived other-source receipts flow via OtherSourcesHead into ReturnFigures (dated ITR accrual cells), SurchargeNode (15% dividend cap), and DefermentRelief (independent CG/OS IncomeProjection). NotModelled test row ruleSetPosition must advance when a new RS-CG-NOT-MODELLED rule is added. User requires imports rather than inline fully qualified Java names.
Flags for owner : W-567 / WL-60 removes §1.55 after deploy. W-540l needs Zerodha sample; S2–S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
