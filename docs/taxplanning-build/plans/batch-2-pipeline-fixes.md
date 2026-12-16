# Batch 2 — pipeline fixes for opencode (2026-12-16)

Run 49818967115 on `61c26cb4`: `gate` red, three integration tests. One is a defect in the code, two are mistakes in the tests. One local commit, **no push**:
`portfolio W-573: carry a converted lot's whole remaining charge total and correct two W-574 integration tests — batch 2 pipeline`

Leave this file, `AGENTS.md` and `.DS_Store` out of the commit.

1. **A conversion loses a paisa of the buy charges (code, W-573).** `CorporateActionIntegrationTest` line 1273: 59.36 carried, 59.37 left. A sale takes its share of the lot's total (`deductBroker`) and of each code (`shareOfWhatIsLeft`) with separate rounding, so what is left of the codes need not add up to what is left of the total. `LotChargeAllocator.carryRemainingShare` sets the target's `brokerCharges` from the sum of the codes.
   - In the private `carryRemainingShare`, always add `TMoney.scale(remaining.remainingBroker() * sharePercent / 100.0)` to the target's `brokerCharges`; the breakdown by code stays as it is.
   - A demerger keeps today's figures: in `splitForDemerger`, inside the branch that has a breakdown, set the child's `brokerCharges` to the sum of its own breakdown, before the parent's is reduced. Without this `splitForDemerger_whenEarlierSalesTookPartOfACode_givesTheChildItsShareOfWhatIsLeft` fails.
   - New test first, in `LotChargeAllocatorTest`: `carryRemainingShare_whenCodesAndTheTotalRoundApart_carriesTheWholeRemainingTotal`. Codes A 1.01 and B 1.01, lot total 2.02; half was sold, taking 0.51 of each code and 1.01 of the total; carry 100%. Expected: charges 2.02 − 1.01 = 1.01, code A 1.01 − 0.51 = 0.50. Today it gives 1.00.
   - Do not change the integration test: its expected value is right.
2. **`AssetAvailabilityMigrationIntegrationTest` (test).** `DATE ?` is not valid with a bound value. Write `CAST(? AS date)`. V62 itself is not changed.
3. **`SecurityMovementIntegrationTest.voidMovement_whenOwnCredit_removesTheLotAndSecondVoidChangesNothing` (test).** `GET …/stocks/MEESHO` answers 400 "Stock not found" when no lot is left, as it did before W-574. In both places assert instead that `portfolioRepository.findByEmailAndStockCodeOrderByTransactionDate(OWNER, "MEESHO")` is empty.

**Run:** show the new unit test failing first. Then `LotChargeAllocatorTest,HoldingReplayTest,TradeOutcomeRecorderTest,CorporateActionEffectsTest,ArchitectureTest` and `./mvnw validate`. If Docker is already running, also these three integration classes by name; otherwise say they were not run. Report the real output. Batch 3 waits for a green `gate`.
