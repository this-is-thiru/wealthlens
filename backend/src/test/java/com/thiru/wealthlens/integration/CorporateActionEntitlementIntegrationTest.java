package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.corporate.dto.CorporateActionPerformResult.HoldingOutcome;
import com.thiru.wealthlens.corporate.dto.CorporateActionPerformResult.PerformedAction;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionPerformOutcome;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.corporate.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import java.time.LocalDate;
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
        registerIsins("INFY");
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
        transactionRepository.save(credit);
        AssetEntity lot = portfolioRepository.findByEmail(EMAIL).getFirst();
        lot.setQuantity(1.0);
        portfolioRepository.save(lot);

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
        transactionRepository.save(buy);

        // When
        PerformedAction refused = perform(bonus());

        // Then
        assertThat(refused.outcome()).isEqualTo(CorporateActionPerformOutcome.SKIPPED);
        assertThat(refused.reason()).contains(ownHolderId(EMAIL), "legacy opening holding");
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

    private void recordSaleOnExDate(int sold) {
        record("BUY", 4, "2024-01-10");
        record("SELL", sold, EX_DATE.toString());
    }

    private void record(String side, int quantity, String date) {
        record(trade("INFY", "DELIVERY", side, quantity, "BUY".equals(side) ? 100 : 120, date));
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
