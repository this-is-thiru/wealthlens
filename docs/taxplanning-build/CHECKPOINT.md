# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586a (D-1425) and W-586b (D-1426) built and reviewed; release m1.36 (V66).
Stage           : Committed; PR open for m1.36. Next: gate green, merge, tag m1.36, deploy script, owner deploys.
Last item commit: "portfolio W-586b: hold a broker-import sale that exceeds its holding — retried when an opening covers it, never refused"
Branch / PR     : m1.33-runlog; no open PR (m1.35 merged as eb827aac).
Current position: m1.35 (v65) on dev, staging, prod; W-586a (V66) committed and awaiting release. Next D-row: D-1427. Next W-id: W-597. Next runbook §1.60.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Verification    : Claude re-ran W-586b: unit 65/0 and 82/0, integration 95/0 and 127/0 (broker import, round trip, equivalence, pending, held, movements).
Next step       : Check the m1.36 PR gate; on green and the owner's word merge, tag m1.36, build the jar, write deploy-m1.36.sh (V66, §1.59 check); owner runs dev, staging, prod.
Rules learned   : Check a broker sale using its date-eligible lots after due actions and fund rounding. Retry its pending key after the opening commits. Hand and template sales still refuse a shortfall. W-540m removed the legacy redrive route (D-1360).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.33-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
