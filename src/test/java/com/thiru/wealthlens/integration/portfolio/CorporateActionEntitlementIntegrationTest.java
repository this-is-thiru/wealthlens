package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformResult.HoldingOutcome;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformResult.PerformedAction;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionPerformOutcome;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionSkipReason;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.model.DemergerDetail;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

class CorporateActionEntitlementIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final LocalDate EX_DATE = LocalDate.of(2024, 2, 1);

    @Autowired
    private CorporateActionService corporateActionService;
    @Autowired
    private AppliedCorporateActionRepository appliedActions;

    @BeforeEach
    void registerTheTradedIsin() {
        registerIsins("INFY", "CHILDCO");
    }

    @Test
    void perform_whenTheHoldingSoldOutOnTheExDate_creditsTheOpeningQuantityOnce() {
        // Given
        recordSaleOnExDate(4);
        assertThat(portfolioRepository.findByEmail(EMAIL)).isEmpty();
        CorporateActionEntity bonus = bonus();

        // When
        PerformedAction first = perform(bonus);
        TransactionEntity credit = credits().getFirst();
        PerformedAction again = perform(bonus);

        // Then
        assertThat(first.outcome()).isEqualTo(CorporateActionPerformOutcome.PERFORMED);
        assertThat(first.holdings()).extracting(HoldingOutcome::accountHolderId).containsExactly(ownHolderId(EMAIL));
        assertThat(again.outcome()).isEqualTo(CorporateActionPerformOutcome.ALREADY_PERFORMED);
        assertThat(credits()).extracting(TransactionEntity::getId).containsExactly(credit.getId());
        assertMoney(4, credit.getQuantity());
        assertMoney(4, portfolioRepository.findByEmail(EMAIL).getFirst().getQuantity());
        assertThat(appliedActions.findByEmail(EMAIL)).extracting(AppliedCorporateActionEntity::getAccountHolderId)
                .containsExactly(ownHolderId(EMAIL));
    }

    @Test
    void perform_whenAnExistingCreditWasUnderstated_correctsItUnderItsOriginalId() {
        // Given
        recordSaleOnExDate(4);
        CorporateActionEntity bonus = bonus();
        perform(bonus);
        record("SELL", 1, "2024-02-06");
        TransactionEntity credit = credits().getFirst();
        credit.setQuantity(2.0);
        transactionRepository.save(onFile(credit));
        AssetEntity lot = portfolioRepository.findByEmail(EMAIL).getFirst();
        lot.setQuantity(1.0);
        portfolioRepository.save(onFile(lot));

        // When
        PerformedAction repaired = perform(bonus);

        // Then
        assertThat(repaired.outcome()).isEqualTo(CorporateActionPerformOutcome.PERFORMED);
        assertThat(credits()).extracting(TransactionEntity::getId).containsExactly(credit.getId());
        assertMoney(4, credits().getFirst().getQuantity());
        assertMoney(3, portfolioRepository.findByEmail(EMAIL).getFirst().getQuantity());
        assertThat(appliedActions.findByEmail(EMAIL)).hasSize(1);
    }

    @Test
    void perform_whenOtherHoldersAndBrokersHaveTrades_scopesEachCreditToItsHolding() {
        // Given
        recordSaleOnExDate(4);
        String spouse = holderId(EMAIL, "Spouse");
        recordBuy("ZERODHA", spouse, 3);
        recordBuy("UPSTOX", ownHolderId(EMAIL), 2);

        // When
        perform(bonus());

        // Then
        assertThat(credits()).hasSize(2).allSatisfy(credit -> {
            assertThat(credit.getBrokerName()).isEqualTo(BrokerName.ZERODHA);
            assertMoney(spouse.equals(credit.getAccountHolderId()) ? 3 : 4, credit.getQuantity());
        });
        assertThat(credits()).extracting(TransactionEntity::getAccountHolderId)
                .containsExactlyInAnyOrder(ownHolderId(EMAIL), spouse);
        assertThat(appliedActions.findByEmail(EMAIL)).hasSize(2);
    }

    @Test
    void perform_whenLegacyHistoryHasAnExDateSale_refusesWithoutRecordingApplication() {
        // Given
        recordSaleOnExDate(1);
        TransactionEntity buy = transactionRepository.findByEmail(EMAIL).stream()
                .filter(transaction -> transaction.getTransactionDate().isBefore(EX_DATE)).findFirst().orElseThrow();
        buy.setTradeFlow(null);
        transactionRepository.save(onFile(buy));

        // When
        PerformedAction refused = perform(bonus());

        // Then
        assertThat(refused.outcome()).isEqualTo(CorporateActionPerformOutcome.SKIPPED);
        assertThat(refused.reason()).contains(ownHolderId(EMAIL), "legacy opening holding");
        assertThat(refused.skipReason()).isEqualTo(CorporateActionSkipReason.HOLDING_NOT_RECONCILED);
        assertThat(credits()).isEmpty();
        assertThat(appliedActions.findByEmail(EMAIL)).isEmpty();
        assertMoney(3, portfolioRepository.findByEmail(EMAIL).getFirst().getQuantity());
    }

    @Test
    void perform_whenGainsCannotBeWritten_rollsBackTheCreditLedgerAndHolding() {
        // Given
        recordSaleOnExDate(4);
        record("BUY", 1, "2024-02-06");
        record("SELL", 1, "2024-02-07");
        CorporateActionEntity bonus = bonus();
        List<String> storedRows = tradeOutcomeRepository.findByEmail(EMAIL).stream().map(TradeOutcomeEntity::getId).toList();
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        jdbc.execute("""
                CREATE FUNCTION portfolio.reject_entitlement() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'forced entitlement failure'; END;
                $$""");
        try {
            jdbc.execute("CREATE TRIGGER reject_entitlement BEFORE UPDATE ON portfolio.profit_and_loss "
                    + "FOR EACH ROW EXECUTE FUNCTION portfolio.reject_entitlement()");

            // When and then
            assertThatThrownBy(() -> perform(bonus)).hasStackTraceContaining("forced entitlement failure");
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS reject_entitlement ON portfolio.profit_and_loss");
            jdbc.execute("DROP FUNCTION IF EXISTS portfolio.reject_entitlement");
        }
        assertThat(credits()).isEmpty();
        assertThat(appliedActions.findByEmail(EMAIL)).isEmpty();
        assertThat(portfolioRepository.findByEmail(EMAIL)).isEmpty();
        assertThat(tradeOutcomeRepository.findByEmail(EMAIL)).extracting(TradeOutcomeEntity::getId)
                .containsExactlyInAnyOrderElementsOf(storedRows);
        assertThat(perform(bonus).outcome()).isEqualTo(CorporateActionPerformOutcome.PERFORMED);
        assertMoney(4, credits().getFirst().getQuantity());
    }

    @Test
    void perform_whenTwoCallsApplyTheSameAction_recordsOneCreditAndMarker() throws Exception {
        // Given
        recordSaleOnExDate(4);
        CorporateActionEntity bonus = bonus();

        // When
        CompletableFuture<PerformedAction> first = CompletableFuture.supplyAsync(() -> perform(bonus));
        CompletableFuture<PerformedAction> second = CompletableFuture.supplyAsync(() -> perform(bonus));

        // Then
        assertThat(List.of(first.get(15, TimeUnit.SECONDS).outcome(), second.get(15, TimeUnit.SECONDS).outcome()))
                .containsExactlyInAnyOrder(CorporateActionPerformOutcome.PERFORMED, CorporateActionPerformOutcome.ALREADY_PERFORMED);
        assertThat(credits()).hasSize(1);
        assertThat(appliedActions.findByEmail(EMAIL)).hasSize(1);
    }

    @Test
    void perform_whenTheHolderSoldOutOnADemergerExDate_creditsTheChild() {
        // Given — BUY 4 INFY 2024-01-10; SELL 4 on the ex-date; a 1:2 demerger of INFY into CHILDCO
        record("BUY", 4, "2024-01-10");
        record("SELL", 4, EX_DATE.toString());
        assertThat(portfolioRepository.findByEmail(EMAIL)).isEmpty();
        CorporateActionEntity demerger = demerger();
        String buyId = buyIds().getFirst();

        // When
        PerformedAction first = perform(demerger);
        PerformedAction again = perform(demerger);

        // Then — one child credit of 2, linked to the buy, priced at 100 × 20/100 × 2/1 = 40 (s.49(2C)); one ledger row; a second
        // perform is ALREADY_PERFORMED
        assertThat(first.outcome()).isEqualTo(CorporateActionPerformOutcome.PERFORMED);
        assertThat(demergerCredits()).hasSize(1);
        assertMoney(2, demergerCredits().getFirst().getQuantity());
        assertMoney(40, demergerCredits().getFirst().getPrice());
        assertMoney(80, demergerCredits().getFirst().getTotalValue());
        assertThat(demergerCredits().getFirst().getSourceLotId()).isEqualTo(buyId);
        assertThat(appliedActions.findByEmail(EMAIL)).hasSize(1);
        assertThat(again.outcome()).isEqualTo(CorporateActionPerformOutcome.ALREADY_PERFORMED);
        assertThat(demergerCredits()).hasSize(1);
    }

    @Test
    void perform_whenADemergerLeavesOneParentWithNoShare_creditsOnlyTheOther() {
        // Given — parents 1 (10 Jan) and 4 (15 Jan) at 1:2; the first earns floor(1/2) = 0
        record("BUY", 1, "2024-01-10");
        record("BUY", 4, "2024-01-15");
        CorporateActionEntity demerger = demerger();

        // When
        PerformedAction performed = perform(demerger);

        // Then — one credit of 2, from the second buy (floor(5/2) − 0 = 2)
        assertThat(performed.outcome()).isEqualTo(CorporateActionPerformOutcome.PERFORMED);
        assertThat(demergerCredits()).hasSize(1);
        assertMoney(2, demergerCredits().getFirst().getQuantity());
        assertThat(demergerCredits().getFirst().getSourceLotId()).isEqualTo(buyIds().getLast());
    }

    @Test
    void perform_whenAnUnlinkedCreditWasPartlySold_adoptsItAsAllotted() {
        // Given — a demerger credit of 2 at ₹40, 1 child share sold, and the credit's parent link stripped (a pre-V53 row)
        record("BUY", 4, "2024-01-10");
        CorporateActionEntity demerger = demerger();
        perform(demerger);
        record(trade("CHILDCO", "DELIVERY", "SELL", 1, 50, "2024-02-10"));
        TransactionEntity credit = demergerCredits().getFirst();
        String creditId = credit.getId();
        String buyId = buyIds().getFirst();
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.transactions SET source_lot_id = NULL WHERE id = ?", creditId);

        // When
        PerformedAction again = perform(demerger);

        // Then — the same credit is adopted, still the 2 shares as allotted (2 at 40, total 80), linked to the buy
        assertThat(again.outcome()).isEqualTo(CorporateActionPerformOutcome.PERFORMED);
        assertThat(demergerCredits()).hasSize(1);
        TransactionEntity adopted = demergerCredits().getFirst();
        assertThat(adopted.getId()).isEqualTo(creditId);
        assertThat(adopted.getSourceLotId()).isEqualTo(buyId);
        assertMoney(2, adopted.getQuantity());
        assertMoney(40, adopted.getPrice());
        assertMoney(80, adopted.getTotalValue());
    }

    private void recordSaleOnExDate(int sold) {
        record("BUY", 4, "2024-01-10");
        record("SELL", sold, EX_DATE.toString());
    }

    private void record(String side, int quantity, String date) {
        record(trade("INFY", "DELIVERY", side, quantity, "BUY".equals(side) ? 100 : 120, date));
    }

    private List<String> buyIds() {
        return transactionRepository.findByEmail(EMAIL).stream()
                .filter(transaction -> transaction.getTransactionType() == TransactionType.BUY
                        && transaction.getCorporateActionType() == null)
                .sorted(Comparator.comparing(TransactionEntity::getTransactionDate))
                .map(TransactionEntity::getId).toList();
    }

    private List<TransactionEntity> demergerCredits() {
        return transactionRepository.findByEmail(EMAIL).stream()
                .filter(transaction -> transaction.getCorporateActionType() == CorporateActionType.DEMERGER).toList();
    }

    private CorporateActionEntity demerger() {
        DemergerDetail detail = new DemergerDetail();
        detail.setDemergerRatio("1:2");
        detail.setDemergerPriceRatio("80:20");
        detail.setMainStockCode("INFY");
        detail.setMainStockName("INFY");
        DemergerDetail.DemergerStock child = new DemergerDetail.DemergerStock();
        child.setStockCode("CHILDCO");
        child.setStockName("Child Co");
        detail.setDemergerStocks(List.of(child));
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode("INFY");
        action.setStockName("INFY");
        action.setAssetType(AssetType.EQUITY);
        action.setType(CorporateActionType.DEMERGER);
        action.setRecordDate(EX_DATE);
        action.setExDate(EX_DATE);
        action.setAllotmentDate(EX_DATE.plusDays(2));
        action.setPriority(1);
        action.setDemergerDetail(detail);
        return corporateActionRepository.save(action);
    }

    private void recordBuy(String broker, String holder, int quantity) {
        Map<String, Object> buy = trade("INFY", "DELIVERY", "BUY", quantity, 100, "2024-01-10");
        buy.put("brokerName", broker);
        buy.put("accountHolderId", holder);
        record(buy);
    }

    private void record(Map<String, Object> request) {
        ResponseEntity<String> response = tradeV2(request);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
    }

    private PerformedAction perform(CorporateActionEntity action) {
        return corporateActionService.performPendingCorporateAction(EMAIL, action, BrokerName.ZERODHA);
    }

    private List<TransactionEntity> credits() {
        return transactionRepository.findByEmail(EMAIL).stream()
                .filter(transaction -> transaction.getCorporateActionType() == CorporateActionType.BONUS).toList();
    }

    private CorporateActionEntity bonus() {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode("INFY");
        action.setStockName("INFY");
        action.setAssetType(AssetType.EQUITY);
        action.setType(CorporateActionType.BONUS);
        action.setRecordDate(EX_DATE.plusDays(1));
        action.setExDate(EX_DATE);
        action.setAllotmentDate(EX_DATE.plusDays(2));
        action.setPriority(1);
        action.setRatio("1:1");
        return corporateActionRepository.save(action);
    }
}
