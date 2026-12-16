# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-572 DONE (D-1404) — PR #126 CI gate failures after W-526 repaired; committed and pushed.
Stage           : Ready to check PR #126 CI on W-572 head; when green, release/deploy m1.33 (V58 + V59 + §1.55).
Last item commit: "test W-572: repair W-526 PR #126 CI gate fixtures — D-1404"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562, W-540n2a0, W-540n2a, W-568, W-540n2b, W-569, W-540q1, W-540q2, W-570, W-571, W-540l1, W-525a, W-525b, W-526, W-572.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1405. Next W-id: W-573. V58 & §1.55 pending deploy; next runbook §1.56; latest Flyway V61.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : Check PR #126 CI on the W-572 head; when green, release/deploy m1.33 (V58 + V59 + §1.55), else report CI failures (W-567 after deploy; W-540l2 needs Zerodha sample).
Rules learned   : Coordinator plans & reviews; OpenCode executes approved batches and stops before commit. PR CI unit/integration jobs can show success because failure.ignore=true; the gate job is the failure signal. Custody transfers replay per key with outward reservations; gifts use V61 previous owner date/counterparty holder and refuse ESOP lots under 1961 s.47(iii). Adding constructor dependencies breaks Mockito @InjectMocks tests that lack the new mocks; run tests naming changed classes before commit.
Flags for owner : W-540l2 waits on Zerodha sample; W-567 after m1.33 deploy; W-525a adds V60 two portfolio tables (14 -> 16); W-526 adds V61 two nullable movement columns.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
