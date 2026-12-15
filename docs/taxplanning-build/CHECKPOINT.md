# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-569 DONE (D-1395) — PR #126 CI gate failures repaired; committed and pushed.
Stage           : Ready to check PR #126 CI run; when green, release/deploy m1.33 (V58 + §1.55) or start W-540q1.
Last item commit: "taxplanning W-569: repair W-540n2b PR #126 CI gate failures — D-1395"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562 (D-1390), W-540n2a0 (D-1391), W-540n2a (D-1392), W-568 (D-1393), W-540n2b (D-1394), W-569 (D-1395).
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1396. Next W-id: W-570. V58 & §1.55 pending deploy (WL-A-2 published; W-567 / WL-60 removes §1.55 after deploy); next runbook §1.56; next Flyway V59.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store, docs/taxplanning-build/plans/W-540q.md (approved coordinator plan, queued after W-569).
Next step       : Check PR #126 CI run on W-569 head; when green, release/deploy m1.33 (V58 + §1.55) or execute approved W-540q (split W-540q1 + W-540q2).
Rules learned   : Derived other-source receipts flow via OtherSourcesHead into ReturnFigures, SurchargeNode, and DefermentRelief. PackLint flags rules dropped in TY 2026-27 unless provision2025 is ABSENT_IN_THIS_ACT. Adding rule-sets to rulepacks-synthetic requires relocking 2099-00/2100-01/2101-02. User requires imports rather than inline fully qualified Java names.
Flags for owner : W-567 / WL-60 removes §1.55 after deploy. W-540l needs Zerodha sample; S2–S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
