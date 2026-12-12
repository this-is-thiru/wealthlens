# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : None in flight (W-540d2c committed and pushed, D-1338; the W-540d2 split a/b/c is complete).
Stage           : IDLE — ready for the next item's Stage 2 plan. Next in the W-540d family is W-540d3 (late actions), then W-540d4 (stale drafts); per plans/W-540d.md.
Last item commit: "portfolio W-540d2c: rebuild a key when a trade lands before its later entries — D-1338"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29; pushed; no PR yet). W-545, W-546 and W-540d2a – W-540d2c are on it, unreleased.
Current position: m1.29 (v50) on dev, staging, prod. Next D-row: D-1339. Next W-id: W-547. Runbook §1: §1.3, §1.5, §1.11, §1.47; next §1.48. Next Flyway: V52.
Files touched   : none (W-540d2c committed). AGENTS.md and .DS_Store are untracked, unrelated leftovers.
Next step       : Stage 2 (EXPLAIN) for the next item, with a probe first, on the owner's word. d3 (late actions: adding or performing an action rebuilds every key it reaches; CorporateActionDue and new temporaries end) has no schema.
Rules learned   : one PR only; no @JsonFormat on a response's datetime (WireTimeFormat). A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. The V2 trade route answers plain text, not JSON.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. Dumps *-pre-m1.29 etc. in ~/wealthlens-runs (personal data). W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525. W-545/W-546/d2a – d2c are proven only by integration tests until a later dry run; §1.47 is pending on dev, staging and prod.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean except untracked AGENTS.md / .DS_Store
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
