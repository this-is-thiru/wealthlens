# CHECKPOINT — where to pick up

Overwrite this file at every stage change. See [00-START-HERE §5b](00-START-HERE.md#5-resuming-after-an-interruption).

```
Item            : W-563, compare chit payout months at a common benchmark.
Stage           : DONE (D-1372). XIRR labels, visible MIRR assumptions and provisional XNPV handling are built and verified.
Last item commit: finance W-563: compare chit payout months at a common benchmark — D-1372
Baseline        : W-563 builds on master at fba4ab86, with PR #123 and the chit MVP PR #125 merged.
Board           : Open items are in BACKLOG.md. W-563 is recorded in DECISIONS.md.
Files touched   : Pre-existing local changes are the api-collection checkout and untracked .DS_Store and AGENTS.md.
Verification    : 46 targeted tests and validate passed. Loopback curl verified both XIRR labels and ranked 19 complete scenarios, then 18 with month 20 provisional.
Next step       : Check the W-563 CI result at the next review. No further Finance item is selected.
IDs             : Next W-id W-564. Next D-row D-1373. Next Flyway V56.
Operations      : Prior checkpoint records m1.31 (v55) on dev, staging and prod. Runbook §1.51 still awaits confirmation on staging and prod after m1.31.1. Pending §1 entries carried forward: §1.3, §1.5, §1.11, §1.51; next §1.54.
Other gates     : W-540l needs a Zerodha external tradebook sample. W-525 needs S2 and S3 sources.
```

## Resume check

- Compare `git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1` with the last item commit.
- Compare `git branch --show-current` and `git status --short` with the baseline and paths above.
- Read the status in `BACKLOG.md` before taking the next step.
