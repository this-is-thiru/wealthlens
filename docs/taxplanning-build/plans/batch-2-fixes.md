# Batch 2 — review fixes for opencode (2026-12-16)

Reviewed: `bb530a4d` (W-573), `5b1e8aa6` (W-574), `453d22f1` (W-578). W-578 is accepted as built. One local commit on top, **no push**:
`portfolio W-574: refuse voiding half a gift, keep merged lots' charges and name V62 in the schema test — batch 2 review`

Before starting, `git status` shows only the review's own edits (this file, `W-575.md`, `W-576.md`, `CHECKPOINT.md`) and `AGENTS.md`, `.DS_Store`. Leave them out of the commit.

1. **Voiding one half of a gift creates or destroys shares (W-574).** `SecurityMovementService.voidMovement` voids one row and rebuilds one holding, but a gift between tracked holders is a debit and one or more credits. Voiding the debit gives the giver the shares back while the receiver keeps them.
   - Refuse a movement whose `counterpartyHolderId` is set: "A gift between account holders cannot be voided yet". W-576 voids the pair.
   - Tests: the debit and a credit each refused, nothing saved or rebuilt; an external gift (no counterparty) still voids.
   - Correct the docs text of `api-collection/Portfolio/Void a Security Movement.yml`, which promises that a gift debit's lots are restored. Local submodule commit, and the pointer in this commit.
2. **A merged lot that earns no whole share loses its charges (W-573; the plan left this out).** In `CorporateActionEffects.convertAtRatio` a lot whose `targetQuantity` is 0 is closed without its charges going anywhere.
   - Carry its remaining charges (broker, misc, and by code) to the next lot that is allotted shares. What is left after the last allotment belongs to the dropped fraction and is not carried.
   - Test: ten lots of 1 @ ₹100, each with ₹1 of charges, ten old for one new: one share @ ₹1,000 with **₹10** of charges, ₹10 by code. Today it is ₹1.
   - Test: lots of 10 and 1 with ₹10 and ₹1, ten for one: one share with ₹10.
3. **The pipeline will fail on V62.** `FlywaySchemaBaselineIntegrationTest` lists every migration in order and ends at "gift movement fields"; add "asset available from".
4. **`LateTradeRebuild.java`:** the new method was put between `rebuildToTake` and its Javadoc, leaving two Javadoc blocks on one method. Move the old block back.

Run: `SecurityMovementServiceTest,GiftMovementServiceTest,CorporateActionEffectsTest,HoldingReplayTest,LotChargeAllocatorTest,ArchitectureTest` and `./mvnw validate`. Report the hash, each `Tests run:` line, and the new tests' messages from before the fix.
