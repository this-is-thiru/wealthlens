# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.31 on dev, staging, prod (D-1370); W-561 built (D-1371) for m1.31.1; lane B W-489c with opencode.
Stage           : A: m1.31 deployed everywhere (dev OK; staging, prod CHECK only on the §1.51 400). W-561 green + bite, uncommitted. B: opencode editing taxengine in this tree — never stage its files.
Last item commit: "corporate W-561: let a buyback be entered without an ex-date, as runbook §1.51 enters it — D-1371"
Branch / PR     : m1.31-runlog (from master 557ced88), no PR yet. Released on merge: nothing deployed yet.
Current position: m1.31 (v55) on dev, staging, prod. Next D-row: D-1372. Next W-id: W-563 (W-562 is the C-18 law read, placed by W-489d). Runbook §1: §1.3, §1.5, §1.11, §1.51 (waits m1.31.1), next §1.54. Next Flyway: V56.
Files touched   : none of mine uncommitted; opencode: taxengine W-489c files. Untracked: AGENTS.md, .DS_Store.
Next step       : owner "commit and push" → docs commit + W-561 commit on m1.31-runlog, PR, gate → merge, tag m1.31.1, jar → "run the staging/prod §1.51" (deploy-m1.31.sh rerun path with the m1.31.1 jar).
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
