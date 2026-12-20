# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586e e3a closed (D-1455). Open: W-582 (approval), W-586e e3b – e4 (plans), W-598 – W-602.
Stage           : Stage 6 done for W-586e e3a; pushed to m1.38 (no PR yet).
Last item commit: "portfolio W-586e: hold trades before an opening and retire it when uploaded history reproduces it — check and rebuild in one transaction"
Branch / PR     : m1.38 (from origin/master d9e4d1b5; no PR yet); PRs #132 and #133 open on their own branches.
Current position: m1.37 (V70) on dev, staging, prod; m1.38 holds W-586e e2 and e3a (no migration; runbook §1.64, §1.65 before release). Next D-row: D-1456. Next W-id: W-603. Next runbook §1.66; latest Flyway V70.
Files touched   : none (untracked AGENTS.md, .DS_Store, .mcp.json are not ours).
Next step       : Owner chooses: plan W-586e e3b (the import start moves earlier), open the m1.38 PR, or W-582.
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.38
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
