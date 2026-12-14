# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-504b committed (D-1380); W-221a built & verified, committing next (D-1381). Owner: "commit and push".
Stage           : Stage 6 REVIEW — owner approved; committing one commit per item and pushing both to m1.31.1-runlog.
Last item commit: "taxplanning W-504b: link draft employments by entry id and retire PositionalLinks — D-1380"
Branch / PR     : m1.31.1-runlog → PR #124. Unreleased: W-489c, W-489d, W-563, W-564, W-550, W-497, W-504a, W-504b, W-221a.
Current position: m1.31.1 (v55) on staging, prod; m1.31 on dev. Next D-row: D-1381 (W-221a). Next W-id: W-565. Runbook §1: §1.3, §1.5, §1.11, next §1.54. Next Flyway: V56.
Files touched   : W-221a only (W-504b committed): new brokercharges/dto/response/ChargeInstrumentDrift.java; brokercharges/{controller/ChargeSchedulePublishingController,service/ChargeSeederService,dto/response/ChargeSeedReport}.java, test brokercharges/service/ChargeSeederServiceTest.java, docs/taxplanning-build/post-deployment-runbook.md §3; api-collection Charges Engine/{Scheme-profile drift (admin),Apply a shipped scheme profile (admin)}.yml; BACKLOG.md (W-221a → D), plans/W-221a.md, CHECKPOINT.md, DECISIONS.md (D-1381).
Next step       : commit W-221a (R→D, D-1381, tick plan, api-collection submodule + main), push, republish YouTrack WL-A-2 (runbook §3 changed), then report done.
Rules learned   : Renaming a compute query param (employment → employmentId) means every integration-test patch that adds a linked entry must set that entry's id in the same patch, since the server-assigned id is unknown before the save. Adding a field to a response record (ChargeSeedReport) changes its constructor call in the seeder. A legacy employment link is upgraded on read, so only a patch's new integer `employment` is refused on save. The D-rows live at the end of DECISIONS.md, before the D-003 footer. api-collection is a submodule: commit inside it first (subject = the item), then stage the pointer in the parent commit.
Flags for owner : Docker/OrbStack down, so integration tests compile but do not run locally (CI runs them). Machine runs hot: Maven under nice -n 19.
```
