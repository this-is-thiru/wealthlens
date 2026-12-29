package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.event.entity.model.DemergerDetail;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * The holding rebuild's dry run (W-540d1a): holdings the trade path made, priced by the shipped cards, replay to exactly what is
 * stored; a stored figure altered by hand is named; splits and bonuses performed between the trades replay too (W-540d1b1), and a
 * demerger across its parent, main and child holdings (W-540d1b2); a holding
 * an action marked without a ledger row behind it is listed as not replayed.
 */
class HoldingRebuildDryRunIntegrationTest extends AbstractChargeAuditIntegrationTest {

    @Autowired
    private CorporateActionService corporateActionService;

    @Autowired
    private AppliedCorporateActionRepository appliedCorporateActionRepository;

    @Autowired
    private CorporateActionLegRepository corporateActionLegRepository;

    private static final String DIFFERENCES = "/api/v1/admin/portfolio/users/" + EMAIL + "/holding-rebuild/differences";

    @BeforeEach
    void registerTheTradedIsins() {
        haveAccounts(EMAIL);
        registerIsins("INFY", "TCS", "HDFCBANK", "PARENTCO", "MAINCO", "CHILDCO");
    }

    @Test
    void differences_whenEveryHoldingCameThroughTheTradePath_listsNone() {
        // Given: two buys and a sale on one day, a later buy and sale, an intraday round trip, and a second holder's holding
        record(trade("INFY", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        record(trade("INFY", "DELIVERY", "BUY", 5, 1200, "2025-06-10"));
        record(trade("INFY", "DELIVERY", "SELL", 12, 1300, "2025-06-10"));
        record(trade("INFY", "DELIVERY", "BUY", 3, 1100, "2025-06-11"));
        record(trade("INFY", "DELIVERY", "SELL", 4, 1250, "2025-06-12"));
        record(trade("INFY", "INTRADAY", "BUY", 5, 1010, "2025-06-10"));
        record(trade("INFY", "INTRADAY", "SELL", 5, 1020, "2025-06-10"));
        Map<String, Object> spouseBuy = trade("TCS", "DELIVERY", "BUY", 8, 3000, "2025-06-10");
        spouseBuy.put("accountHolderId", holderId(EMAIL, "Spouse"));
        record(spouseBuy);
        Map<String, Object> spouseSale = trade("TCS", "DELIVERY", "SELL", 8, 3100, "2025-06-13");
        spouseSale.put("accountHolderId", holderId(EMAIL, "Spouse"));
        record(spouseSale);

        // When
        JsonNode page = differences();

        // Then
        assertEquals(0, page.get("content").size(), page::toString);
        assertEquals(0, page.get("page").get("totalElements").asInt());
    }

    @Test
    void differences_whenAStoredRowWasAltered_namesTheFieldThatDiffers() {
        // Given
        record(trade("HDFCBANK", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        record(trade("HDFCBANK", "DELIVERY", "SELL", 4, 1100, "2025-06-11"));
        TradeOutcomeEntity row = tradeOutcomeRepository.findByEmail(EMAIL).getFirst();
        row.setNetProfit(row.getNetProfit() + 1.00);
        tradeOutcomeRepository.save(onFile(row));

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(1, content.size(), content::toString);
        JsonNode difference = content.get(0);
        assertEquals("OUTCOME", difference.get("kind").asString());
        assertEquals("netProfit", difference.get("field").asString());
        assertEquals(row.getSourceSellTransactionId(), difference.get("id").asString());
        assertFalse(difference.get("hasV1OrFlowlessTrade").asBoolean());
    }

    @Test
    void differences_whenListed_nameTheStockAndThePersonBesideTheirCodes() {
        // Given: a lot of the spouse's altered in each of two stocks, one of which has no name on file
        for (String stock : List.of("HDFCBANK", "INFY")) {
            Map<String, Object> buy = trade(stock, "DELIVERY", "BUY", 10, 1000, "2025-06-10");
            buy.put("accountHolderId", holderId(EMAIL, "Spouse"));
            record(buy);
        }
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        jdbc.update("UPDATE portfolio.instruments SET name = 'HDFC Bank Limited' WHERE stock_code = 'HDFCBANK'");
        jdbc.update("UPDATE portfolio.instruments SET name = NULL WHERE stock_code = 'INFY'");
        portfolioRepository.findByEmail(EMAIL).forEach(lot -> {
            lot.setQuantity(9.0);
            portfolioRepository.save(onFile(lot));
        });

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(2, content.size(), content::toString);
        assertEquals("HDFCBANK", content.get(0).get("stockCode").asString());
        assertEquals("HDFC Bank Limited", content.get(0).get("stockName").asString());
        assertEquals("Spouse", content.get(0).get("accountHolderName").asString());
        assertEquals(holderId(EMAIL, "Spouse"), content.get(0).get("accountHolderId").asString());
        assertEquals("INFY", content.get(1).get("stockCode").asString());
        assertTrue(content.get(1).path("stockName").isNull() || content.get(1).path("stockName").isMissingNode(), content::toString);
    }

    @Test
    void differences_whenTheHoldingHoldsAFlowlessTrade_marksEachDifference() {
        // Given: the buy stored as before trades recorded their flow, and a lot figure altered
        record(trade("HDFCBANK", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        TransactionEntity buy = transactionRepository.findByEmail(EMAIL).getFirst();
        buy.setTradeFlow(null);
        transactionRepository.save(onFile(buy));
        AssetEntity lot = portfolioRepository.findByEmail(EMAIL).getFirst();
        lot.setQuantity(9.0);
        portfolioRepository.save(onFile(lot));

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(1, content.size(), content::toString);
        assertEquals("quantity", content.get(0).get("field").asString());
        assertTrue(content.get(0).get("hasV1OrFlowlessTrade").asBoolean());
    }

    @Test
    void differences_whenACorporateActionReachedTheHolding_listsItAsNotReplayed() {
        // Given
        record(trade("INFY", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        AssetEntity lot = portfolioRepository.findByEmail(EMAIL).getFirst();
        lot.setCorporateActionType(CorporateActionType.BONUS);
        portfolioRepository.save(onFile(lot));

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(1, content.size(), content::toString);
        assertEquals("NOT_REPLAYED", content.get(0).get("kind").asString());
        assertEquals("INFY", content.get(0).get("stockCode").asString());
    }

    @Test
    void differences_whenAnAppliedActionHasNoExDate_listsItAsNotReplayed() {
        // Given
        record(trade("INFY", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        CorporateActionEntity split = action("INFY", CorporateActionType.STOCK_SPLIT, "2:1");
        split.setExDate(null);
        corporateActionRepository.save(split);
        recordApplied(split, "INFY");

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(1, content.size(), content::toString);
        JsonNode difference = content.get(0);
        assertEquals("NOT_REPLAYED", difference.get("kind").asString());
        assertEquals("INFY", difference.get("stockCode").asString());
        assertEquals("applied action has no ex-date: [" + split.getId() + "]", difference.get("replayed").asString());
        assertMoney(10.0, portfolioRepository.findByEmail(EMAIL).getFirst().getQuantity());
    }

    @Test
    void differences_whenASplitWasPerformedBetweenTheTrades_listsNoneUntilALotIsAltered() {
        // Given: 10 bought, a 2:1 split performed, 6 of the 20 sold (plans/W-540d1b.md (tag docs-history-m6) Numbers, row 1)
        record(trade("INFY", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        perform(action("INFY", CorporateActionType.STOCK_SPLIT, "2:1"));
        record(trade("INFY", "DELIVERY", "SELL", 6, 520, "2025-07-15"));
        assertEquals(0, differences().get("content").size(), () -> differences().toString());
        AssetEntity lot = portfolioRepository.findByEmail(EMAIL).getFirst();
        lot.setQuantity(13.0);
        portfolioRepository.save(onFile(lot));

        // When
        JsonNode content = differences().get("content");

        // Then: the replay holds 14, the store 13
        assertEquals(1, content.size(), content::toString);
        assertEquals("LOT", content.get(0).get("kind").asString());
        assertEquals("quantity", content.get(0).get("field").asString());
        assertEquals("14.0", content.get(0).get("replayed").asString());
    }

    @Test
    void differences_whenABonusWasAllottedAndPartSold_listsNone() {
        // Given: 7 and 4 held, a 1:2 bonus of (7 + 4) × 1 / 2 = 5 allotted, then 12 sold, the last 1 from the bonus lot
        record(trade("TCS", "DELIVERY", "BUY", 7, 300, "2025-06-10"));
        record(trade("TCS", "DELIVERY", "BUY", 4, 300, "2025-06-20"));
        perform(action("TCS", CorporateActionType.BONUS, "1:2"));
        record(trade("TCS", "DELIVERY", "SELL", 12, 310, "2025-07-15"));

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(0, content.size(), content::toString);
    }

    @Test
    void differences_whenADemergerMovedLotsToItsMainAndChildStocks_listsNoneUntilAChildLotIsAltered() {
        // Given: plans/W-540d1b.md (tag docs-history-m6) (W-540d1b2) Numbers through the trade path: PARENTCO becomes MAINCO, CHILDCO allotted
        record(trade("PARENTCO", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        record(trade("PARENTCO", "DELIVERY", "BUY", 5, 1200, "2025-06-20"));
        record(trade("PARENTCO", "DELIVERY", "SELL", 4, 1100, "2025-06-25"));
        perform(demerger());
        record(trade("CHILDCO", "DELIVERY", "SELL", 3, 450, "2025-07-15"));
        record(trade("MAINCO", "DELIVERY", "SELL", 6, 900, "2025-07-15"));
        assertEquals(0, differences().get("content").size(), () -> differences().toString());
        AssetEntity childLot = portfolioRepository.findByEmail(EMAIL).stream()
                .filter(lot -> "CHILDCO".equals(lot.getStockCode())).findFirst().orElseThrow();
        childLot.setPrice(481.0);
        portfolioRepository.save(onFile(childLot));

        // When
        JsonNode content = differences().get("content");

        // Then: the replay prices the child at 1,200 × 20/100 × 2/1 = ₹480
        assertEquals(1, content.size(), content::toString);
        assertEquals("CHILDCO", content.get(0).get("stockCode").asString());
        assertEquals("price", content.get(0).get("field").asString());
    }

    @Test
    void differences_whenANameOrSymbolChangeIsInTheLedger_replaysTheHoldingUntilALotIsAltered() {
        // Given: W-545 — a renamed holding with a NAME_OR_SYMBOL_CHANGE ledger row replays cleanly and still catches a lot diff
        record(trade("INFY", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        CorporateActionEntity rename = action("INFY", CorporateActionType.NAME_OR_SYMBOL_CHANGE, null);
        recordApplied(rename, "INFY");
        assertEquals(0, differences().get("content").size(), () -> differences().toString());
        AssetEntity lot = portfolioRepository.findByEmail(EMAIL).getFirst();
        lot.setQuantity(9.0);
        portfolioRepository.save(onFile(lot));

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(1, content.size(), content::toString);
        assertEquals("LOT", content.get(0).get("kind").asString());
        assertEquals("quantity", content.get(0).get("field").asString());
        assertEquals("10.0", content.get(0).get("replayed").asString());
    }

    @Test
    void differences_whenANameOrSymbolChangeCoexistsWithAnUnrecordedBonus_stillListsNotReplayed() {
        // Given: W-545 — a rename ledger row must not mask a missing bonus/split/demerger ledger row
        record(trade("INFY", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        CorporateActionEntity rename = action("INFY", CorporateActionType.NAME_OR_SYMBOL_CHANGE, null);
        recordApplied(rename, "INFY");
        AssetEntity lot = portfolioRepository.findByEmail(EMAIL).getFirst();
        lot.setCorporateActionType(CorporateActionType.BONUS);
        portfolioRepository.save(onFile(lot));

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(1, content.size(), content::toString);
        assertEquals("NOT_REPLAYED", content.get(0).get("kind").asString());
        assertEquals("reached by an action the applied-action ledger does not record", content.get(0).get("replayed").asString());
    }

    @Test
    void differences_whenTheLedgerRowNamesNoHolder_aBonusStillReplaysUntilALotIsAltered() {
        // Given: W-546 — V49 backfilled the ledger from the date watermark, which named no holder
        record(trade("TCS", "DELIVERY", "BUY", 7, 300, "2025-06-10"));
        record(trade("TCS", "DELIVERY", "BUY", 4, 300, "2025-06-20"));
        perform(action("TCS", CorporateActionType.BONUS, "1:2"));
        record(trade("TCS", "DELIVERY", "SELL", 12, 310, "2025-07-15"));
        clearLedgerHolders();
        assertEquals(0, differences().get("content").size(), () -> differences().toString());
        AssetEntity lot = portfolioRepository.findByEmail(EMAIL).getFirst();
        lot.setQuantity(lot.getQuantity() + 1);
        portfolioRepository.save(onFile(lot));

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(1, content.size(), content::toString);
        assertEquals("LOT", content.get(0).get("kind").asString());
        assertEquals("quantity", content.get(0).get("field").asString());
    }

    @Test
    void differences_whenTheLedgerRowNamesNoHolder_aDemergerStillJoinsItsFamily() {
        // Given: W-546 — the plan's PARENTCO / MAINCO / CHILDCO figures, the ledger row stripped of its holder
        record(trade("PARENTCO", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        record(trade("PARENTCO", "DELIVERY", "BUY", 5, 1200, "2025-06-20"));
        record(trade("PARENTCO", "DELIVERY", "SELL", 4, 1100, "2025-06-25"));
        perform(demerger());
        record(trade("CHILDCO", "DELIVERY", "SELL", 3, 450, "2025-07-15"));
        record(trade("MAINCO", "DELIVERY", "SELL", 6, 900, "2025-07-15"));
        clearLedgerHolders();
        assertEquals(0, differences().get("content").size(), () -> differences().toString());
        AssetEntity childLot = portfolioRepository.findByEmail(EMAIL).stream()
                .filter(lot -> "CHILDCO".equals(lot.getStockCode())).findFirst().orElseThrow();
        childLot.setPrice(481.0);
        portfolioRepository.save(onFile(childLot));

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(1, content.size(), content::toString);
        assertEquals("CHILDCO", content.get(0).get("stockCode").asString());
        assertEquals("price", content.get(0).get("field").asString());
    }

    @Test
    void differences_whenTwoEqualUnlinkedDemergerCreditsCannotBeTold_refusesNamingThem() {
        // Given — a demerger of two equal parent lots (2 and 2, both 10 Jun); its credits stripped of their parent link
        record(trade("PARENTCO", "DELIVERY", "BUY", 2, 1000, "2025-06-10"));
        record(trade("PARENTCO", "DELIVERY", "BUY", 2, 1001, "2025-06-10"));
        perform(demerger());
        List<TransactionEntity> credits = transactionRepository.findByEmail(EMAIL).stream()
                .filter(transaction -> transaction.getCorporateActionType() == CorporateActionType.DEMERGER).toList();
        assertEquals(2, credits.size(), () -> credits.toString());
        credits.forEach(credit -> {
            credit.setSourceLotId(null);
            transactionRepository.save(onFile(credit));
        });

        // When
        JsonNode content = differences().get("content");

        // Then — the family is not replayed, naming both credit ids
        assertFalse(content.isEmpty());
        content.forEach(entry -> {
            assertEquals("NOT_REPLAYED", entry.get("kind").asString(), entry::toString);
            assertTrue(entry.get("replayed").asString().contains(credits.get(0).getId()), entry::toString);
            assertTrue(entry.get("replayed").asString().contains(credits.get(1).getId()), entry::toString);
        });
    }

    private void clearLedgerHolders() {
        List<AppliedCorporateActionEntity> ledger = appliedCorporateActionRepository.findByEmail(EMAIL);
        assertFalse(ledger.isEmpty());
        ledger.forEach(row -> row.setAccountHolderId(null));
        appliedCorporateActionRepository.saveAll(ledger);
    }

    private void recordApplied(CorporateActionEntity action, String stockCode) {
        AppliedCorporateActionEntity applied = new AppliedCorporateActionEntity();
        applied.setCorporateActionId(action.getId());
        applied.setEmail(EMAIL);
        applied.setStockCode(stockCode);
        applied.setBrokerName(BrokerName.ZERODHA);
        applied.setAccountHolderId(ownHolderId(EMAIL));
        applied.setAppliedAt(LocalDateTime.now());
        appliedCorporateActionRepository.save(applied);
    }

    @Test
    void differences_whenRightsCreditConnectsParentAndTarget_replaysBothHoldings() {
        // Given
        record(trade("PARENTCO", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        CorporateActionEntity rights = action("PARENTCO", CorporateActionType.RIGHTS_ENTITLEMENT, null);
        CorporateActionLegEntity leg = new CorporateActionLegEntity();
        leg.setCorporateActionId(rights.getId());
        leg.setLegIndex(0);
        leg.setKind(CorporateActionLegKind.TO_INSTRUMENT);
        leg.setTargetStockCode("CHILDCO");
        leg.setRatio("1:2");
        leg.setCostSharePercent(BigDecimal.ZERO);
        corporateActionLegRepository.save(leg);
        perform(rights);

        // When
        JsonNode content = differences().get("content");

        // Then
        assertEquals(0, content.size(), content::toString);
        assertTrue(portfolioRepository.findByEmail(EMAIL).stream().anyMatch(lot -> "CHILDCO".equals(lot.getStockCode())));
    }

    @Test
    void perform_whenADemergerNamesAStockNotOnFile_refusesAndMovesNoLot() {
        // Given
        record(trade("PARENTCO", "DELIVERY", "BUY", 10, 1000, "2025-06-10"));
        CorporateActionEntity demerger = demerger();
        demerger.getDemergerDetail().setMainStockCode("GHOSTCO");
        corporateActionRepository.save(demerger);

        // When / Then
        assertThatThrownBy(() -> perform(demerger)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("GHOSTCO is not on file");
        assertEquals(List.of("PARENTCO"), portfolioRepository.findByEmail(EMAIL).stream().map(AssetEntity::getStockCode).toList());
    }

    private CorporateActionEntity demerger() {
        DemergerDetail detail = new DemergerDetail();
        detail.setDemergerRatio("1:2");
        detail.setDemergerPriceRatio("80:20");
        detail.setMainStockCode("MAINCO");
        detail.setMainStockName("MAINCO");
        DemergerDetail.DemergerStock demerged = new DemergerDetail.DemergerStock();
        demerged.setStockCode("CHILDCO");
        demerged.setStockName("CHILDCO");
        detail.setDemergerStocks(List.of(demerged));
        CorporateActionEntity action = action("PARENTCO", CorporateActionType.DEMERGER, null);
        action.setDemergerDetail(detail);
        return corporateActionRepository.save(action);
    }

    private CorporateActionEntity action(String stockCode, CorporateActionType type, String ratio) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode(stockCode);
        action.setStockName(stockCode);
        action.setType(type);
        action.setAssetType(AssetType.EQUITY);
        action.setRecordDate(LocalDate.of(2025, 7, 1));
        action.setExDate(LocalDate.of(2025, 7, 1));
        action.setAllotmentDate(LocalDate.of(2025, 7, 3));
        action.setRatio(ratio);
        action.setPriority(1);
        return corporateActionRepository.save(action);
    }

    private void perform(CorporateActionEntity action) {
        corporateActionService.performPendingCorporateAction(EMAIL, action, BrokerName.ZERODHA);
    }

    private void record(Map<String, Object> trade) {
        ResponseEntity<String> recorded = tradeV2(trade);
        assertEquals(200, recorded.getStatusCode().value(), recorded.getBody());
    }

    private JsonNode differences() {
        ResponseEntity<String> answered = call(HttpMethod.GET, DIFFERENCES, admin(), null);
        assertEquals(200, answered.getStatusCode().value(), answered.getBody());
        return json(answered);
    }
}
