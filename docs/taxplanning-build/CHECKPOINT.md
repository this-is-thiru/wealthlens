# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-562 DONE (D-1390); W-540n2a & W-540n2b approved (S1a, C1a, C2a, C3a) and queued.
Stage           : Ready for W-540n2a execution (plans/W-540n2a.md, approved 2026-12-15).
Last item commit: "taxplanning W-562: verify s.49(4) Gazette text for taxed-on-receipt cost and relock 2025-26 — D-1390"
Branch / PR     : m1.32-runlog (from master 8dfa2793 / tag m1.32). Unreleased: W-562 (D-1390).
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1391. Next W-id: W-567. Runbook §1: §1.3, §1.5, §1.11, next §1.55. Next Flyway: V58.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : Codex executes W-540n2a (plans/W-540n2a.md — V58 disposal_corporate_action + BUYBACK propagation + runbook §1.55); coordinator reviews and commits, then W-540n2b.
Rules learned   : Workflow split (owner, 2026-12-14): coordinator plans 2 items at a time + reviews/commits; Codex executes 1 item per session. one PR only; LocalDate responses use TCollectionUtil.DATE_FORMAT, no @JsonFormat on a datetime. A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. A gate failure with unit+integration green may be infrastructure (Maven Central 429) — read the gate log; a re-run clears it. A demerger credit's parent link is the parent lot's FIRST BUY TRANSACTION ID, not its own id (a stored lot id is a fresh UUID). A service that reads "today" takes the injected Clock (LocalDate.now(clock)), or no_time_without_the_clock fails.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
