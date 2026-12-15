# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540n2a0 DONE (D-1391); amended W-540n2a approved; W-540n2b queued.
Stage           : Ready for W-540n2a execution in a separate session.
Last item commit: "taxplanning W-540n2a0: replay corporate-action sales safely — D-1391"
Branch / PR     : m1.32-runlog (from master 8dfa2793 / tag m1.32). Unreleased: W-562 (D-1390), W-540n2a0 (D-1391).
Current position: m1.32 (v57) on dev, staging, prod. Next D-row D-1392; next W-id W-567; next Flyway V58; next runbook §1.55.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : Check pipeline for W-540n2a0 commit, including TenderEventIntegrationTest; execute approved W-540n2a (plans/W-540n2a.md), then coordinator reviews and commits.
Verify          : W-540n2a0 validate passed; 77 targeted tests passed; old-guard regression failed as expected and fix restored. Tender integration assertion compiled; pipeline must execute it. Local JaCoCo execution data was stale.
Rules learned   : Buyback sale marker and its copies are not lot-changing actions; preserve other action marks. Marked sales count for V1/flowless and intervening-trade guards. Transaction SQL column is corporate_action. Integration tiers run only on pipeline.
Flags for owner : W-540l needs a Zerodha external tradebook sample. S2–S3 (D-1298) need sources before W-525.
```
