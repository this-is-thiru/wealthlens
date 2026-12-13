# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.31.1 on staging and prod (D-1372), m1.31 on dev; §1.51 run and removed, W-559 done. Lane B W-489c awaiting review.
Stage           : A: done (m1.31.1 run log committed; dumps deleted). B: W-489c awaiting Claude review. Never stage opencode files.
Last item commit: "docs W-559: log m1.31.1 on staging and prod and remove runbook §1.51 — D-1372"
Branch / PR     : m1.31.1-runlog (from master 0f9dd2cb), no PR yet.
Current position: m1.31.1 (v55) on staging, prod; m1.31 (v55) on dev. Next D-row: D-1373. Next W-id: W-563. Runbook §1: §1.3, §1.5, §1.11, next §1.54. Next Flyway: V56.
Files touched   : none of mine uncommitted; opencode: W-489c taxengine files (catalogue, compiler, ClaimPlaybook, nodes, RulePack/RuleRow, ComputedTax/TaxCalculator, PipelineRunner, JsonPackAssembler, FilingFacts, OmittedIncomePricing + their tests), plans/W-489c.md. Untracked: AGENTS.md, .DS_Store.
Next step       : PR for m1.31.1-runlog → gate; B: "review W-489c" → commit; then W-489d, W-550.
Rules learned   : one PR only; LocalDate responses use TCollectionUtil.DATE_FORMAT, no @JsonFormat on a datetime. A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. A gate failure with unit+integration green may be infrastructure (Maven Central 429) — read the gate log; a re-run clears it. A demerger credit's parent link is the parent lot's FIRST BUY TRANSACTION ID, not its own id (a stored lot id is a fresh UUID). A service that reads "today" takes the injected Clock (LocalDate.now(clock)), or no_time_without_the_clock fails.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
