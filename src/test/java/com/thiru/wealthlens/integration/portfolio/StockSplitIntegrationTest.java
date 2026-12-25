package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import java.net.URI;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A stock split changes the lots it reaches and nothing else, and a malformed one is refused (W-213, W-216, D-438). Every figure
 * is the hand-worked table in {@code docs/modules/event.md} §5 (moved from W-213's plan, W-357b5).
 */
class StockSplitIntegrationTest extends AbstractIntegrationTest {

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("RELIANCE");
    }

    private static final String EMAIL = "splitter@example.com";

    private static final String AUTHOR = "admin@example.com";

    private static final LocalDate RECORD_DATE = LocalDate.of(2024, 1, 15);

    @Autowired
    private CorporateActionService corporateActionService;

    private AssetEntity lot(BrokerName broker, double quantity, double price, LocalDate bought) {
        AssetEntity lot = new AssetEntity();
        lot.setEmail(EMAIL);
        lot.setAccountHolderId(ownHolderId(EMAIL));
        lot.setStockCode("RELIANCE");
        lot.setStockName("Reliance Industries");
        lot.setBrokerName(broker);
        lot.setAssetType(AssetType.EQUITY);
        lot.setExchangeName("NSE");
        lot.setQuantity(quantity);
        lot.setPrice(price);
        lot.setBrokerCharges(20);
        lot.setTransactionDate(bought);
        return saveAsset(lot);
    }

    private CorporateActionEntity split(String ratio) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode("RELIANCE");
        action.setStockName("Reliance Industries");
        action.setType(CorporateActionType.STOCK_SPLIT);
        action.setAssetType(AssetType.EQUITY);
        action.setRecordDate(RECORD_DATE);
        action.setExDate(RECORD_DATE.plusDays(5));
        action.setRatio(ratio);
        action.setPriority(1);
        return corporateActionRepository.save(action);
    }

    private AssetEntity reread(AssetEntity lot) {
        return portfolioRepository.findById(lot.getId()).orElse(null);
    }

    private long performedRows() {
        return appliedCorporateActionRepository.findAll().stream().filter(r -> EMAIL.equals(r.getEmail())).count();
    }

    @Test
    void performPendingCorporateAction_whenTheExDateIsBeforeTheRecordDateAndItRunsTwice_splitsOnce() {
        // Given — a 2:1 split whose ex-date is the trading day before its record date (the T+2 settlement shape)
        AssetEntity held = lot(BrokerName.ZERODHA, 100, 1000, LocalDate.of(2024, 1, 10));
        CorporateActionEntity action = split("2:1");
        action.setExDate(RECORD_DATE.minusDays(1));
        corporateActionRepository.save(action);
        corporateActionService.performPendingCorporateAction(EMAIL, action, BrokerName.ZERODHA);

        // When — performed again
        corporateActionService.performPendingCorporateAction(EMAIL, action, BrokerName.ZERODHA);

        // Then — 100 → 200 once, not 400
        assertThat(reread(held).getQuantity()).isEqualTo(200.0);
        MoneyAssert.assertMoney(500, reread(held).getPrice());
    }

    @Test
    void performPendingCorporateAction_whenTwoLotsOfOneBroker_splitsThemAndKeepsTheirCost() {
        // Given
        AssetEntity first = lot(BrokerName.ZERODHA, 100, 1000, LocalDate.of(2024, 1, 10));
        AssetEntity second = lot(BrokerName.ZERODHA, 30, 900, LocalDate.of(2023, 6, 1));

        // When
        corporateActionService.performPendingCorporateAction(EMAIL, split("2:1"), BrokerName.ZERODHA);

        // Then — 100 @ 1,000 → 200 @ 500; 30 @ 900 → 60 @ 450; date, charges and cost as they were
        AssetEntity after = reread(first);
        assertThat(after.getQuantity()).isEqualTo(200.0);
        MoneyAssert.assertMoney(500, after.getPrice());
        MoneyAssert.assertMoney(20, after.getBrokerCharges());
        assertEquals(LocalDate.of(2024, 1, 10), after.getTransactionDate());
        assertEquals(1, after.getCorporateActions().size());
        assertThat(reread(second).getQuantity()).isEqualTo(60.0);
        MoneyAssert.assertMoney(450, reread(second).getPrice());
        assertEquals(1, performedRows());
    }

    @Test
    void performPendingCorporateAction_whenTheActionNamesItsAuthor_storesTheAuthorPlainOnTheLotsCopy() {
        // Given — the copy a lot keeps carries the action's audit fields (W-341)
        AssetEntity held = lot(BrokerName.ZERODHA, 100, 1000, LocalDate.of(2024, 1, 10));
        CorporateActionEntity action = split("2:1");
        action.getAuditMetadata().setCreatedBy(AUTHOR);

        // When
        corporateActionService.performPendingCorporateAction(EMAIL, action, BrokerName.ZERODHA);

        // Then — stored plain since W-428a (D-1036), read back as the email
        String stored = new JdbcTemplate(postgresDataSource).queryForObject("SELECT corporate_actions_json FROM portfolio.assets WHERE id = ?",
                String.class, held.getId());
        assertTrue(stored.contains("\"createdBy\":\"" + AUTHOR + "\""), stored);
        assertEquals(AUTHOR, reread(held).getCorporateActions().getFirst().getAuditMetadata().getCreatedBy());
    }

    @Test
    void performPendingCorporateAction_whenAnotherBrokerHoldsALot_leavesIt() {
        // Given
        lot(BrokerName.ZERODHA, 100, 1000, LocalDate.of(2024, 1, 10));
        AssetEntity other = lot(BrokerName.UPSTOX, 40, 800, LocalDate.of(2024, 1, 10));

        // When
        corporateActionService.performPendingCorporateAction(EMAIL, split("2:1"), BrokerName.ZERODHA);

        // Then
        assertThat(reread(other).getQuantity()).isEqualTo(40.0);
        MoneyAssert.assertMoney(800, reread(other).getPrice());
    }

    @Test
    void performPendingCorporateAction_whenALotIsBoughtOnOrAfterTheExDate_leavesIt() {
        // Given — entitlement runs from the open holding before the ex-date (W-540e1), not the record date
        lot(BrokerName.ZERODHA, 100, 1000, LocalDate.of(2024, 1, 10));
        AssetEntity onTheDay = lot(BrokerName.ZERODHA, 10, 1000, RECORD_DATE.plusDays(5));
        AssetEntity after = lot(BrokerName.ZERODHA, 10, 1000, RECORD_DATE.plusDays(6));

        // When
        corporateActionService.performPendingCorporateAction(EMAIL, split("2:1"), BrokerName.ZERODHA);

        // Then
        assertThat(reread(onTheDay).getQuantity()).isEqualTo(10.0);
        assertThat(reread(after).getQuantity()).isEqualTo(10.0);
    }

    @Test
    void performPendingCorporateAction_whenAStoredRatioIsMalformed_refusesAndWritesNoPerformedRow() {
        // Given
        AssetEntity held = lot(BrokerName.ZERODHA, 100, 1000, LocalDate.of(2024, 1, 10));

        // When / Then
        assertThrows(IllegalArgumentException.class,
                () -> corporateActionService.performPendingCorporateAction(EMAIL, split("two:one"), BrokerName.ZERODHA));
        assertEquals(0, performedRows());
        assertThat(reread(held).getQuantity()).isEqualTo(100.0);
    }

    @Test
    void performPendingCorporateAction_whenPerformedTwice_appliesOnce() {
        // Given
        AssetEntity held = lot(BrokerName.ZERODHA, 100, 1000, LocalDate.of(2024, 1, 10));
        CorporateActionEntity action = split("2:1");

        // When
        corporateActionService.performPendingCorporateAction(EMAIL, action, BrokerName.ZERODHA);
        corporateActionService.performPendingCorporateAction(EMAIL, action, BrokerName.ZERODHA);

        // Then — 200, not 400
        assertThat(reread(held).getQuantity()).isEqualTo(200.0);
    }

    @Test
    void addTransactionV2_whenSellingAfterASplit_costsTheSoldPartAtTheSplitPrice() {
        // Given
        lot(BrokerName.ZERODHA, 100, 1000, LocalDate.of(2024, 1, 10));
        corporateActionService.performPendingCorporateAction(EMAIL, split("2:1"), BrokerName.ZERODHA);
        AssetRequest sale = new AssetRequest();
        sale.setEmail(EMAIL);
        sale.setStockCode("RELIANCE");
        sale.setStockName("Reliance Industries");
        sale.setExchangeName("NSE");
        sale.setBrokerName(BrokerName.ZERODHA);
        sale.setAssetType(AssetType.EQUITY);
        sale.setPrice(700.0);
        sale.setQuantity(50.0);
        sale.setTransactionType(TransactionType.SELL);
        sale.setAccountHolder("Self");
        sale.setTransactionDate(RECORD_DATE.plusDays(30));
        sale.setBrokerCharges(0.0);
        sale.setMiscCharges(0.0);
        sale.setTimezoneId("Asia/Kolkata");
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(EMAIL));
        headers.setContentType(MediaType.APPLICATION_JSON);

        // When
        exchangeSuccessfully(URI.create(serverUrl + "/api/v1/me/portfolio/transaction/v2"), HttpMethod.POST, new HttpEntity<>(sale, headers), String.class);

        // Then — 50 × 500 = 25,000, and the lot's own date, so the holding period starts where it did
        TradeOutcomeEntity row = tradeOutcomeRepository.findByEmail(EMAIL).stream().findFirst().orElse(null);
        assertThat(row.getBuyQuantity()).isEqualTo(50.0);
        MoneyAssert.assertMoney(25000, row.getCorporateActionAdjustedBuyPrice() * row.getBuyQuantity());
        assertEquals(LocalDate.of(2024, 1, 10), row.getBuyDate());
    }

    @Test
    void addCorporateAction_whenASplitsRatioIsMalformed_refusesAndStoresNothing() {
        // Given
        CorporateActionDto dto = new CorporateActionDto();
        dto.setStockCode("RELIANCE");
        dto.setStockName("Reliance Industries");
        dto.setType(CorporateActionType.STOCK_SPLIT);
        dto.setAssetType(AssetType.EQUITY);
        dto.setRecordDate(RECORD_DATE);
        dto.setExDate(RECORD_DATE.plusDays(5));
        dto.setRatio("2:0");

        // When / Then
        assertThrows(IllegalArgumentException.class, () -> corporateActionService.addCorporateAction(dto));
        assertEquals(0, corporateActionRepository.count());
    }
}
