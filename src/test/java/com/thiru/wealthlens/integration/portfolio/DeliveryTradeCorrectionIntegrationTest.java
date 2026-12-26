package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractChargeAuditIntegrationTest;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.testsupport.UploadForm;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Correcting a delivery trade prices it, and the sales it touches, again before the holding is rebuilt (W-618), on the shipped
 * cards; a late trade (W-625), security movement (W-625b) or custody transfer (W-625c) prices a scheme's sales again too. Figures by hand in
 * {@code docs/taxplanning-build/plans/W-618.md (tag docs-history-m6)}.
 */
class DeliveryTradeCorrectionIntegrationTest extends AbstractChargeAuditIntegrationTest {

    private static final String YEAR = "2026-2027";
    private static final String FUND = "PARAGPARIKHFLEXICAP";
    private static final String MOVEMENTS = "/api/v1/me/portfolio/movements";

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY");
        registerIsins(AssetType.MUTUAL_FUND, FUND);
    }

    @Test
    void amend_whenABuysPriceChanges_pricesItAgainIntoTheCostAndTheProfit() {
        // Given
        String buy = traded("BUY", 100, 1000, "2026-06-22");
        String sale = traded("SELL", 100, 1200, "2026-07-06");
        assertMoney(118.74, chargeOf(buy));

        // When
        assertThat(amend(buy, Map.of("price", 1100)).getStatusCode().value()).isEqualTo(200);

        // Then -- 10,000 - 131.12 - 139.82
        assertMoney(131.12, chargeOf(buy));
        assertMoney(139.82, chargeOf(sale));
        assertThat(tradeOutcomeRepository.findByEmail(EMAIL)).singleElement()
                .satisfies(row -> assertMoney(9_729.06, row.getNetProfit()));
        assertMoney(270.94, yearsCharges(YEAR));
    }

    @Test
    void amend_whenTheDaysFirstSaleIsVoided_movesTheDepositoryChargeToTheNext() {
        // Given
        traded("BUY", 100, 1000, "2026-06-22");
        String first = traded("SELL", 20, 1200, "2026-07-06");
        String second = traded("SELL", 10, 1200, "2026-07-06");
        assertMoney(12.45, chargeOf(second));

        // When
        assertThat(amend(first, Map.of("kind", "VOID")).getStatusCode().value()).isEqualTo(200);

        // Then -- 0.37 + 0.01 + 12 + 13 + 2.41, on the sale's row too; 118.74 for the buy
        assertMoney(27.79, chargeOf(second));
        assertThat(tradeOutcomeRepository.findByEmail(EMAIL)).singleElement()
                .satisfies(row -> assertMoney(27.79, row.getSellBrokerCharges()));
        assertMoney(146.53, yearsCharges(YEAR));
        assertThat(charges()).hasSize(2);
    }

    @Test
    void amend_whenASaleMovesToAnotherYear_movesItsChargesWithIt() {
        // Given -- the buy costs 0.31 + 0.01 + 10 + 2 + 0.06 = 12.38, the sale 0.37 + 0.01 + 12 + 13 + 2.41 = 27.79
        traded("BUY", 10, 1000, "2026-03-02");
        String sale = traded("SELL", 10, 1200, "2026-03-30");
        assertMoney(40.17, yearsCharges("2025-2026"));

        // When
        assertThat(amend(sale, Map.of("transactionDate", "2026-04-01")).getStatusCode().value()).isEqualTo(200);

        // Then
        assertMoney(12.38, yearsCharges("2025-2026"));
        assertMoney(27.79, yearsCharges(YEAR));
    }

    @Test
    void amend_whenAFundsBuyDateMovesInsideTheExitLoad_chargesTheLoadOnItsSale() {
        // Given -- 409 days held: 1 % of the 90 units that are not free, at 100
        String buy = tradedFund("BUY", 80, "2025-05-02");
        String sale = tradedFund("SELL", 100, "2026-06-15");
        assertMoney(90, exitLoadOf(sale));

        // When -- 318 days held
        assertThat(amend(buy, Map.of("transactionDate", "2025-08-01")).getStatusCode().value()).isEqualTo(200);

        // Then -- 2 % of 9,000
        assertMoney(180, exitLoadOf(sale));
    }

    /** W-625, W-303b: 318 days held pays 2 % of 9,000; the lot recorded late was held 409 days and pays 1 %. */
    @Test
    void addTransactionV2_whenALateFundBuyGivesASaleOlderUnits_lowersItsExitLoad() {
        // Given
        tradedFund("BUY", 80, "2025-08-01");
        String sale = tradedFund("SELL", 100, "2026-06-15");
        assertMoney(180, exitLoadOf(sale));

        // When
        tradedFund("BUY", 80, "2025-05-02");

        // Then
        assertMoney(90, exitLoadOf(sale));
        assertThat(tradeOutcomeRepository.findByEmail(EMAIL)).singleElement().satisfies(row -> {
            assertThat(row.getBuyDate()).isEqualTo(LocalDate.of(2025, 5, 2));
            assertMoney(chargeOf(sale), row.getSellBrokerCharges());
        });
        assertMoney(chargeOf(sale), yearsCharges(YEAR));
    }

    /** W-303b: 10 of a purchase's 100 units go free; 5 went on the first sale, so the second pays 2 % of 15 x 100. */
    @Test
    void amend_whenAnEarlierSaleOfAFundIsVoided_givesItsFreeUnitsToTheNext() {
        // Given
        tradedFund("BUY", 80, "2025-08-01");
        String first = tradedFund("SELL", 5, 100, "2026-06-10");
        String second = tradedFund("SELL", 20, 100, "2026-06-15");
        assertMoney(0, exitLoadOf(first));
        assertMoney(30, exitLoadOf(second));

        // When
        assertThat(amend(first, Map.of("kind", "VOID")).getStatusCode().value()).isEqualTo(200);

        // Then -- all 10 free units: 2 % of 10 x 100
        assertMoney(20, exitLoadOf(second));
    }

    @Test
    void addTransactionV2_whenALateFundSaleTakesFreeUnits_chargesTheLaterSaleMore() {
        // Given
        tradedFund("BUY", 80, "2025-08-01");
        String later = tradedFund("SELL", 20, 100, "2026-06-15");
        assertMoney(20, exitLoadOf(later));

        // When
        String late = tradedFund("SELL", 5, 100, "2026-06-10");

        // Then
        assertMoney(0, exitLoadOf(late));
        assertMoney(30, exitLoadOf(later));
    }

    /** W-625b: 318 days held pays 2 % of 9,000; the opening's units, acquired 409 days before the sale, pay 1 %. */
    @Test
    void record_whenALateOpeningGivesAFundSaleOlderUnits_lowersItsExitLoad() {
        // Given
        tradedFund("BUY", 80, "2025-08-01");
        String sale = tradedFund("SELL", 100, "2026-06-15");
        assertMoney(180, exitLoadOf(sale));

        // When
        moved(opening());

        // Then
        assertMoney(90, exitLoadOf(sale));
        assertMoney(chargeOf(sale), yearsCharges(YEAR));
        assertThat(tradeOutcomeRepository.findByEmail(EMAIL)).singleElement()
                .satisfies(row -> assertMoney(chargeOf(sale), row.getSellBrokerCharges()));
    }

    @Test
    void voidMovement_whenAFundSaleTookTheOpeningsUnits_chargesTheLoadOfTheUnitsLeft() {
        // Given
        String opening = moved(opening());
        tradedFund("BUY", 80, "2025-08-01");
        String sale = tradedFund("SELL", 100, "2026-06-15");
        assertMoney(90, exitLoadOf(sale));

        // When
        assertThat(call(HttpMethod.POST, MOVEMENTS + "/" + opening + "/void", generateToken(EMAIL), null).getStatusCode().value())
                .isEqualTo(200);

        // Then
        assertMoney(180, exitLoadOf(sale));
        assertMoney(chargeOf(sale), yearsCharges(YEAR));
    }

    /** W-625b: the gift's units carry the previous owner's date, 2025-05-02, so the sale takes them first. */
    @Test
    void record_whenALateGiftGivesAFundSaleOlderUnits_lowersItsExitLoad() {
        // Given
        tradedFund("BUY", 80, "2025-08-01");
        String sale = tradedFund("SELL", 100, "2026-06-15");
        assertMoney(180, exitLoadOf(sale));

        // When
        Map<String, Object> gift = credit("GIFT", "2025-09-01");
        gift.put("unitCost", 80);
        gift.put("previousOwnerAcquisitionDate", "2025-05-02");
        moved(gift);

        // Then
        assertMoney(90, exitLoadOf(sale));
        assertMoney(chargeOf(sale), yearsCharges(YEAR));
    }

    /** W-625b: the opening's units, acquired 2025-08-01, give way to the imported buy of 2025-05-02. */
    @Test
    void importTrades_whenABackfillRetiresAFundsOpening_chargesTheLoadOfTheImportedUnits() {
        // Given
        Map<String, Object> opening = credit("OPENING_POSITION", "2025-09-01");
        opening.put("costUnknown", true);
        opening.put("acquisitionDate", "2025-08-01");
        opening.put("acquisitionDateBound", "EXACT");
        opening.put("acquisitionMode", "PURCHASE");
        assertThat(call(HttpMethod.PUT, "/api/v1/me/portfolio/broker-import-starts", generateToken(EMAIL), Map.of("brokerName", "ZERODHA",
                "accountHolderId", ownHolderId(EMAIL), "startsOn", "2016-01-01")).getStatusCode().value()).isEqualTo(200);
        moved(opening);
        String sale = tradedFund("SELL", 100, "2026-06-15");
        assertMoney(180, exitLoadOf(sale));

        // When
        byte[] file = OpeningBackfillIntegrationTest.tradebook(new String[] {FUND, isinFor(FUND), "2025-05-02", "BSE", "MF", "", "buy",
            "false", "100", "80", "BUY1", "BUY1", "2025-05-02T00:00:00"});
        client.post().uri("/api/v1/me/portfolio/transactions/broker-imports").header("Authorization", "Bearer " + generateToken(EMAIL))
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.xlsx", file).with("brokerName", "ZERODHA").with("accountHolderId", ownHolderId(EMAIL)).with("coversFrom", "2025-01-01").with("coversTo", "2025-09-01").parts())
                .exchange().expectStatus().isEqualTo(200).expectBody(String.class)
                .value(answer -> assertThat(answer).contains("Opening backfill: 1 recorded"));

        // Then
        assertMoney(90, exitLoadOf(sale));
        assertMoney(chargeOf(sale), yearsCharges(YEAR));
    }

    /** W-625c: the units moved in were bought 2025-05-02, so the receiver's sale takes them first. */
    @Test
    void record_whenALateCustodyTransferGivesAFundSaleOlderUnits_lowersItsExitLoad() {
        // Given
        tradedFund("BUY", 80, "2025-05-02");
        recorded(upstoxFund("BUY", 80, "2025-08-01"));
        String sale = recorded(upstoxFund("SELL", 100, "2026-06-15"));
        assertMoney(180, exitLoadOf(sale));

        // When
        ResponseEntity<String> moved = call(HttpMethod.POST, "/api/v1/me/portfolio/custody-transfers", generateToken(EMAIL),
                Map.of("fromBroker", "ZERODHA", "toBroker", "UPSTOX", "assetType", "MUTUAL_FUND", "stockCode", FUND, "stockName", FUND,
                        "isin", isinFor(FUND), "quantity", 100, "transferDate", "2025-09-01"));
        assertThat(moved.getStatusCode().value()).as(moved.getBody()).isEqualTo(201);

        // Then
        assertMoney(90, exitLoadOf(sale));
        assertMoney(chargeOf(sale), yearsCharges(YEAR));
    }

    @Test
    void addTransactionV2_whenALateShareBuyGivesASaleOlderShares_keepsTheSalesCharges() {
        // Given
        traded("BUY", 100, 1000, "2026-06-22");
        String sale = traded("SELL", 100, 1200, "2026-07-06");
        String chargeRow = userChargeRepository.findByEmailAndTransactionId(EMAIL, sale).orElseThrow().getId();

        // When
        traded("BUY", 100, 1000, "2026-06-01");

        // Then
        assertThat(userChargeRepository.findByEmailAndTransactionId(EMAIL, sale)).get()
                .extracting(UserChargeEntity::getId).isEqualTo(chargeRow);
        assertMoney(139.82, chargeOf(sale));
    }

    @Test
    void amend_whenTheTradeHasNoRecordedCharges_keepsTheEnteredOne() {
        // Given -- a buy stored before the engine priced trades, 50 entered
        Map<String, Object> body = trade("INFY", "DELIVERY", "BUY", 10, 1000, "2026-06-22");
        body.put("brokerCharges", 50);
        String buy = recorded(body);
        userChargeRepository.deleteAll(charges());

        // When
        assertThat(amend(buy, Map.of("price", 1100)).getStatusCode().value()).isEqualTo(200);

        // Then
        assertThat(charges()).isEmpty();
        assertThat(portfolioRepository.findByEmail(EMAIL)).singleElement().satisfies(lot -> {
            assertMoney(1100, lot.getPrice());
            assertMoney(50, lot.getBrokerCharges());
        });
    }

    @Test
    void amend_whenTheHoldingCannotBeRebuilt_leavesTheChargesAsTheyWere() {
        // Given
        String buy = traded("BUY", 100, 1000, "2026-06-22");
        traded("SELL", 100, 1200, "2026-07-06");

        // When -- the shares sold would not be there
        assertThat(amend(buy, Map.of("kind", "VOID")).getStatusCode().value()).isEqualTo(400);

        // Then
        assertMoney(118.74, chargeOf(buy));
        assertMoney(258.56, yearsCharges(YEAR));
    }

    private String traded(String side, double quantity, double price, String date) {
        return recorded(trade("INFY", "DELIVERY", side, quantity, price, date));
    }

    private String tradedFund(String side, double price, String date) {
        return tradedFund(side, 100, price, date);
    }

    private String tradedFund(String side, double quantity, double price, String date) {
        Map<String, Object> body = trade(FUND, "DELIVERY", side, quantity, price, date);
        body.put("assetType", "MUTUAL_FUND");
        return recorded(body);
    }

    private static Map<String, Object> upstoxFund(String side, double price, String date) {
        Map<String, Object> body = trade(FUND, "DELIVERY", side, 100, price, date);
        body.put("assetType", "MUTUAL_FUND");
        body.put("brokerName", "UPSTOX");
        return body;
    }

    private static Map<String, Object> credit(String reason, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "MUTUAL_FUND");
        body.put("stockCode", FUND);
        body.put("stockName", FUND);
        body.put("isin", isinFor(FUND));
        body.put("direction", "CREDIT");
        body.put("reasonCode", reason);
        body.put("quantity", 100);
        body.put("movementDate", date);
        return body;
    }

    private static Map<String, Object> opening() {
        Map<String, Object> body = credit("OPENING_POSITION", "2025-07-01");
        body.put("costUnknown", true);
        body.put("acquisitionDate", "2025-05-02");
        body.put("acquisitionDateBound", "EXACT");
        body.put("acquisitionMode", "PURCHASE");
        return body;
    }

    /** Records a security movement and answers its id. */
    private String moved(Map<String, Object> body) {
        ResponseEntity<String> answer = call(HttpMethod.POST, MOVEMENTS, generateToken(EMAIL), body);
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(201);
        return json(answer).get("id").asString();
    }

    /** Records a trade and answers its id. */
    private String recorded(Map<String, Object> body) {
        List<String> before = transactionRepository.findByEmail(EMAIL).stream().map(TransactionEntity::getId).toList();
        ResponseEntity<String> answer = tradeV2(body);
        assertThat(answer.getStatusCode().value()).as(answer.getBody()).isEqualTo(200);
        return transactionRepository.findByEmail(EMAIL).stream()
                .filter(trade -> trade.getTransactionType() == TransactionType.valueOf((String) body.get("transactionType")))
                .map(TransactionEntity::getId).filter(id -> !before.contains(id)).findFirst().orElseThrow();
    }

    private ResponseEntity<String> amend(String tradeId, Map<String, Object> changes) {
        Map<String, Object> body = new HashMap<>(Map.of("kind", "AMEND", "reason", "W-618 test correction"));
        body.putAll(changes);
        return call(HttpMethod.POST, "/api/v1/me/portfolio/transactions/" + tradeId + "/amendments", generateToken(EMAIL), body);
    }

    private List<UserChargeEntity> charges() {
        return userChargeRepository.findByEmailOrderByTransactionDateDescIdAsc(EMAIL);
    }

    private double chargeOf(String tradeId) {
        return userChargeRepository.findByEmailAndTransactionId(EMAIL, tradeId).orElseThrow().getTotalCharges();
    }

    private double exitLoadOf(String tradeId) {
        return charges().stream().filter(charge -> charge.getTransactionId().equals(tradeId)).findFirst().orElseThrow()
                .getAmountByCode().get("EXIT_LOAD");
    }

    private double yearsCharges(String financialYear) {
        return profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(EMAIL, ownHolderId(EMAIL), financialYear)
                .orElseThrow().getRealisedProfits().getYearlyChargeSummary().getTotalCharges();
    }
}
