# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-504b (D-1380) and W-221a (D-1381) COMMITTED & PUSHED. Owner: "commit and push".
Stage           : Stage 6 REVIEW — both items closed; only the YouTrack WL-A-2 republish (runbook §3) is left.
Last item commit: "taxplanning W-221a: drift check and apply-shipped route for charge instrument profiles — D-1381"
Branch / PR     : m1.31.1-runlog → PR #124. Unreleased: W-489c, W-489d, W-563, W-564, W-550, W-497, W-504a, W-504b, W-221a.
Current position: m1.31.1 (v55) on staging, prod; m1.31 on dev. Next D-row: D-1382. Next W-id: W-565. Runbook §1: §1.3, §1.5, §1.11, next §1.54. Next Flyway: V56.
Files touched   : nothing uncommitted but untracked AGENTS.md and .DS_Store. Both items are in git (4b30eae0 W-504b, then the W-221a commit).
Next step       : republish YouTrack WL-A-2 (runbook §3 changed): python3 -I docs/taxplanning-build/tools/youtrack_publish_runbook.py WL-A-2 docs/taxplanning-build/post-deployment-runbook.md ; then report done and wait for the next item.
Rules learned   : Renaming a compute query param (employment → employmentId) means every integration-test patch that adds a linked entry must set that entry's id in the same patch. Adding a field to a response record (ChargeSeedReport) changes its constructor call in the seeder. A legacy employment link is upgraded on read, so only a patch's new integer `employment` is refused on save. The D-rows live at the end of DECISIONS.md before the D-003 footer. api-collection is a submodule: commit inside it first (subject = the item), then stage the pointer in the parent commit.
Flags for owner : Docker/OrbStack down, so integration tests compile but do not run locally (CI runs them). Machine runs hot: Maven under nice -n 19.
```
