# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-570 DONE (D-1398) — Fyers parser trims padded order ids and accepts Intraday as intraday.
Stage           : Ready to check PR #126 CI on the W-570 head; when green, release/deploy m1.33 (V58 + V59 + §1.55) or pick next item.
Last item commit: "portfolio W-570: parse Fyers intraday product and whitespace-padded order ids — D-1398"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562, W-540n2a0, W-540n2a, W-568, W-540n2b, W-569, W-540q1, W-540q2, W-570.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1399. Next W-id: W-571. V58 & §1.55 pending deploy; next runbook §1.56; latest Flyway V59.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : Check PR #126 CI on the W-570 head; when green, release/deploy m1.33 (V58 + V59 + §1.55), else choose next approved item (W-567 removes §1.55 after deploy; W-540l needs Zerodha sample; W-525 needs S2–S3).
Rules learned   : ApiZones maps corporate to corporate-actions, so staged/import routes live under /api/v1/admin/corporate-actions/staged. FinishedPlanTest treats a plan absent from BACKLOG as finished, so each sub-item's open step must live in its own plan file; W-570's plan is complete. Exchange headers normalize case/spacing/hyphens/underscores; ratios only from one explicit new:old token. Fyers pads some ids with spaces inside `="..."` and writes `Intraday` as a product type; both map to trade nature.
Flags for owner : W-567 / WL-60 removes §1.55 after deploy. W-540l needs Zerodha sample; S2–S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
