# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540l1 DONE (D-1400) — registered pluggable broker tradebook reader registry; W-571 closed earlier in D-1399.
Stage           : Ready to check PR #126 CI on the W-540l1 head; when green, release/deploy m1.33 (V58 + V59 + §1.55) or pick next item.
Last item commit: "portfolio W-540l1: register pluggable broker tradebook readers — D-1400"
Branch / PR     : m1.32-runlog / PR #126 (from master 8dfa2793 / tag m1.32). Unreleased: W-562, W-540n2a0, W-540n2a, W-568, W-540n2b, W-569, W-540q1, W-540q2, W-570, W-571, W-540l1.
Current position: m1.32 (v57) on dev, staging, prod. Next D-row: D-1401. Next W-id: W-572. V58 & §1.55 pending deploy; next runbook §1.56; latest Flyway V59.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : Check PR #126 CI on the W-540l1 head; when green, release/deploy m1.33 (V58 + V59 + §1.55), else choose next approved item (W-567 removes §1.55 after deploy; W-540l2 needs Zerodha sample; W-525 needs S2–S3).
Rules learned   : Coordinator plans & reviews; OpenCode executes approved batches; PostgreSQL rejects untyped `(:param IS NULL AND col IS NULL)` in JPQL for LocalDate (Spring Data derived `existsBy…ExDateIsNull…` avoids it); `BrokerTradebookRegistry` validates file-level exchangeName with exact Fyers wording and fails startup on duplicate/missing broker reader.
Flags for owner : W-540l2 waits on Zerodha sample; W-567 after m1.33 deploy; W-525/W-526 wait on S3 (CBDT Circular 768).
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
