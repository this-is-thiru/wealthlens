# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-624 planned; m1.48 on every database (D-1571); W-615, W-616, W-617 closed.
Stage           : W-624 waiting for the owner's word on its plan and C1. Session B: W-621 closed and merged (PR #142), W-600c next on a new branch from master, in ../wealthlens-tax.
Last item commit: "docs m1.48: log the release on dev, staging and prod and plan W-624 — every database runs ad2d39cd with intraday trades taxed (D-1571)"
Branch / PR     : m1.49, no PR yet; PRs #142 and #144 merged, master at ad2d39cd.
Current position: m1.48 (master at ad2d39cd) on dev, staging, prod, at Flyway V73. Next D-row: D-1572 (to D-1589; B has D-1557 – D-1569). Next W-id: W-618 (to W-619; B has W-620 on). Next runbook §1.73 (to §1.79; B has §1.80 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Paused by the owner 2026-12-22 at the session limit. First ask: build W-624 with C1a (plans/W-624.md; plan and C1 NOT yet approved)? Then republish the runbook to YouTrack (WL-A-2; it lacks the m1.48 run-log rows). Session B next: W-600c on a new branch from master. Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589), W-418 (21 or 22 Sep 2023), W-210 (is any Fyers account on Prime?), what ASHOKLEYDUMMY of 2025-07-01 in prod is, W-618 (price an amended delivery trade again?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.49
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
