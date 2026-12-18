# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-592 — broker import round trips. W-592a done (D-1417); W-592b next.
Stage           : W-592a committed and reviewed: 19.7 statements a row (was 33), budget test bites at 25.4 with the memo off. Owner to time a 150-row file on dev.
Last item commit: "portfolio W-592a: read a broker file's corporate actions, holder and trade keys once, and only the sale's year of outcomes — a row made 33 statements"
Branch / PR     : m1.33-runlog (from master 04e90c29 / tag m1.33), no PR yet. Unreleased: W-592a (no schema or data change).
Current position: m1.33 (v65) on dev, staging, prod. Next D-row: D-1418. Next W-id: W-593. Next runbook §1.59; latest Flyway V65.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Claude runs the W-592b probe B1 (one writer at a time), compares it byte for byte with the row-by-row path, measures round trips per key, then writes the W-592b plan. Then W-586a (opening positions) from the mid-history PRD. W-585 and W-582 stay open.
Rules learned   : Coordinator plans & reviews; Codex (from 2026-12-18, was OpenCode) executes approved batches and stops before commit. PR CI unit/integration jobs can show success because failure.ignore=true; the gate job is the failure signal. Custody transfers replay per key with outward reservations; gifts use V61 previous owner date/counterparty holder and refuse ESOP lots under 1961 s.47(iii). Adding constructor dependencies breaks Mockito @InjectMocks tests that lack the new mocks; run tests naming changed classes before commit. Zerodha external tradebook reuses the 13-column header; IPO rows have blank ISIN and Trade ID/Order ID IPO, so classify by row shape. A unit fixture that uses the buy id as the lot id, or zero charges, hides replay defects: test live, then rebuild, and expect no difference. At most two subagents at a time.
Flags for owner : The limits on mergers, conversions, calls, lapses, renames and holder merges ended with m1.33. Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.33-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
