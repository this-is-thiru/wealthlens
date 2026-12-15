# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540q1 DONE (D-1396) — staged corporate-action review queue committed and pushed.
Stage           : Ready for OpenCode to execute approved W-540q2 (plans/W-540q1.md — NSE/BSE CSV parsers + held-stocks filter).
Last item commit: "corporate W-540q1: add staged corporate-action review queue — D-1396"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562, W-540n2a0, W-540n2a, W-568, W-540n2b, W-569, W-540q1.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1397. Next W-id: W-570. V58 & §1.55 pending deploy; next runbook §1.56; latest Flyway V59 (for W-540q1).
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : OpenCode executes approved W-540q2 (plans/W-540q1.md §3) and stops at Stage 5 (R); coordinator reviews and commits. Also check PR #126 CI run on the W-540q1 head.
Rules learned   : ApiZones maps the corporate module to `corporate-actions`, so @AdminApi staged routes live at /api/v1/admin/corporate-actions/staged. New @Test methods must follow methodName_whenCondition_expectedResult. W-540q2 import must use the unique source key `(source_exchange, stock_code, ex_date, raw_purpose)` incl. NULLS NOT DISTINCT.
Flags for owner : W-567 / WL-60 removes §1.55 after deploy. W-540l needs Zerodha sample; S2–S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
