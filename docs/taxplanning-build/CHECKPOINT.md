# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-526 DONE (D-1403) — gift/family transfer movements (V61); W-525a + W-525b + W-526 batch complete and pushed.
Stage           : Ready to check PR #126 CI on the W-526 head (integration tier); when green, release/deploy m1.33 (V58 + V59 + §1.55) or pick next item.
Last item commit: "portfolio W-526: record gift and family-transfer movements with prior-owner facts — D-1403"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562, W-540n2a0, W-540n2a, W-568, W-540n2b, W-569, W-540q1, W-540q2, W-570, W-571, W-540l1, W-525a, W-525b, W-526.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1404. Next W-id: W-572. V58 & §1.55 pending deploy; next runbook §1.56; latest Flyway V61.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : Check PR #126 CI on the W-526 head; when green, release/deploy m1.33 (V58 + V59 + §1.55), else choose next approved item (W-567 removes §1.55 after deploy; W-540l2 needs Zerodha sample; W-525 is closed by W-525a/b).
Rules learned   : Coordinator plans & reviews; OpenCode executes approved batches and stops before commit. Custody transfers replay per key with outward reservations; gifts use V61 previous owner date/counterparty holder and refuse ESOP lots under 1961 s.47(iii).
Flags for owner : W-540l2 waits on Zerodha sample; W-567 after m1.33 deploy; W-525a adds V60 two portfolio tables (14 -> 16); W-526 adds V61 two nullable movement columns. Integration tier verifies on PR #126 CI after push.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
