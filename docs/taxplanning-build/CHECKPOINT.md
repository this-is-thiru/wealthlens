# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-616 closed (D-1570); W-615 and W-617 closed. No session A item can start without the owner.
Stage           : none open in session A. Session B: W-621 next, then W-600c on m1.45, PR #142 (green on 608447e6), in ../wealthlens-tax; its resume point is its item's plan.
Last item commit: "docs W-616: close the same-day set-off on import — PR #144 is green and merged (D-1570)"
Branch / PR     : m1.49, no PR yet; PR #144 merged as b76be8df.
Current position: m1.42 (PR #138, merge 219ea0b1) on dev, staging, prod, at Flyway V73. Next D-row: D-1571 (to D-1589; B has D-1553 – D-1569). Next W-id: W-618 (to W-619; B has W-620 on). Next runbook §1.73 (to §1.79; B has §1.80 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589), W-418 (21 or 22 Sep 2023), W-210 (is any Fyers account on Prime?), what ASHOKLEYDUMMY of 2025-07-01 in prod is. Session B connects W-615 (W-621). master holds unreleased work: PR #139's tax changes, W-615, W-616, W-617 (no migration, no runbook entry): proposed for release once W-621 is merged; ~/wealthlens-runs/deploy-next-draft.sh is the draft script.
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
