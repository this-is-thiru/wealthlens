# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540n2a DONE (D-1392); W-568 is next; W-540n2b approved and queued.
Stage           : W-540n2a closed; runbook §1.55 must be published to WL-A-2 after commit.
Last item commit: "taxplanning W-540n2a: carry disposal actions to tax inputs — D-1392"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased W-562, W-540n2a0, W-540n2a.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row D-1393; next W-id W-569; V58 pending deployment; next runbook §1.56.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : Publish WL-A-2 after W-540n2a commit; check exact-head CI. Plan W-568, the W-562 lock-version gate failure, before W-540n2b.
Verify          : validate BUILD SUCCESS; backend compiled and 159 targeted tests passed after import cleanup; prior input/golden batch 159 passed. Test-report and integration await CI. Prior run 49575216423 gate failed on stale law.153 assertion, tracked W-568.
Rules learned   : Disposal action is part of bucket identity, summary reference and rebuild comparison. Transaction column is corporate_action. W-567 / WL-60 removes §1.55 after all databases are logged.
Flags for owner : W-540l needs Zerodha sample; S2–S3 (D-1298) need sources before W-525.
```
