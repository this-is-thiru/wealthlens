package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.integration.portfolio.OpeningBackfillIntegrationTest.tradebook;
import static com.thiru.wealthlens.testsupport.MoneyAssert.assertCanonical;
import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.importing.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.profitloss.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FinancialReport;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.testsupport.UploadForm;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * W-586f (D-1466): proves a long backfill is order-independent (C3), overlap-safe (C4), and preserves early entered charges
 * across a late rebuild and subsequent sale (C5).
 */
class BackfillOrderIntegrationTest extends AbstractIntegrationTest {

    private static final String IMPORTS = "/api/v1/me/portfolio/transactions/broker-imports";
    private static final String TRADE_V2 = "/api/v1/me/portfolio/transaction/v2";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private BrokerImportStartService starts;

    @BeforeEach
    void setUp() {
        registerIsins("INFY", "TCS", "WIPRO");
    }

    /**
     * C3 — Order independence.
     *
     * <p>Hand-derived 3-key, 60-trade history across 2021 – 2023 with a 2:1 INFY split on 2022-06-01:
     * <ul>
     *   <li>INFY (20 trades): 2021 buy 6×10 − sell 15 = 45; 2:1 split → 90; 2022 post-split buy 5×10 − sell 15 = 125;
     *       2023 buy 5×10 − sell 20 = 155 units.</li>
     *   <li>TCS (20 trades): 2021 buy 5×10 − sell 20 = 30; 2022 buy 5×10 − sell 20 = 60; 2023 buy 4×10 − sell 20 = 80 units.</li>
     *   <li>WIPRO (20 trades): 2021 buy 5×20 − sell 20 = 80; 2022 buy 5×20 − sell 40 = 140; 2023 buy 5×20 − sell 40 = 200 units.</li>
     * </ul>
     * Uploaded three ways (one file; two files newer-first; three year files shuffled): lots, sale rows and P&L match by fact.
     */
    @Test
    void importTrades_whenSameSixtyTradeHistoryUploadedInThreeOrders_producesIdenticalLotsSaleRowsAndPnl() {
        // Given: the 60 trades partitioned by year and an INFY 2:1 split on 2022-06-01
        List<String[]> year2021 = rows2021();
        List<String[]> year2022 = rows2022();
        List<String[]> year2023 = rows2023();
        assertThat(year2021.size() + year2022.size() + year2023.size()).isEqualTo(60);

        saveInfySplit(LocalDate.of(2022, 6, 1));

        String singleUser = "order-single@example.com";
        String newerFirstUser = "order-newer@example.com";
        String shuffledUser = "order-shuffled@example.com";

        String singleHolder = holderWithStart(singleUser);
        String newerHolder = holderWithStart(newerFirstUser);
        String shuffledHolder = holderWithStart(shuffledUser);

        // When: (1) one combined file
        List<String[]> all = new ArrayList<>();
        all.addAll(year2021);
        all.addAll(year2022);
        all.addAll(year2023);
        importZerodha(singleUser, singleHolder, all);

        // (2) two files, newer first (2022-07..2023, then 2021..2022-05)
        List<String[]> newer = new ArrayList<>();
        newer.addAll(year2022);
        newer.addAll(year2023);
        importZerodha(newerFirstUser, newerHolder, newer);
        importZerodha(newerFirstUser, newerHolder, year2021);

        // (3) three year files, shuffled (2022, then 2023, then 2021)
        importZerodha(shuffledUser, shuffledHolder, year2022);
        importZerodha(shuffledUser, shuffledHolder, year2023);
        importZerodha(shuffledUser, shuffledHolder, year2021);

        // Then: hand-derived holdings match for all three users
        assertHoldings(singleUser, 155.0, 80.0, 200.0);
        assertHoldings(newerFirstUser, 155.0, 80.0, 200.0);
        assertHoldings(shuffledUser, 155.0, 80.0, 200.0);

        // And lots, sale rows, and P&L match by fact across all three upload orders
        assertSameFacts(singleUser, newerFirstUser);
        assertSameFacts(singleUser, shuffledUser);
    }

    /**
     * C4 — Overlap.
     *
     * <p>Hand-derived figures: 5 distinct INFY trades (buy 10 @ 1000, buy 10 @ 1100, buy 10 @ 1200, sell 5 @ 1300, buy 8 @ 1250)
     * → 5 transactions stored, holding = 10 + 10 + 10 − 5 + 8 = 33 units.
     * Uploaded as two overlapping files sharing Jan – Mar 2017 vs one combined file: identical facts.
     */
    @Test
    void importTrades_whenTwoFilesOverlapJanToMar2017_storesEachTradeOnceAndMatchesCombinedFile() {
        String[] t1 = csvRow("INFY", "2016-05-10", "buy", 10, 1000, "ov1");
        String[] t2 = csvRow("INFY", "2016-11-10", "buy", 10, 1100, "ov2");
        String[] t3 = csvRow("INFY", "2017-01-15", "buy", 10, 1200, "ov3");
        String[] t4 = csvRow("INFY", "2017-03-10", "sell", 5, 1300, "ov4");
        String[] t5 = csvRow("INFY", "2017-03-25", "buy", 8, 1250, "ov5");

        String overlapUser = "overlap-two@example.com";
        String combinedUser = "overlap-one@example.com";
        String overlapHolder = holderWithStart(overlapUser);
        String combinedHolder = holderWithStart(combinedUser);

        // When: calendar-2016+Q1-2017 file and FY 2016-17 file (sharing t3 and t4) vs one combined file
        importZerodha(overlapUser, overlapHolder, List.of(t1, t2, t3, t4));
        importZerodha(overlapUser, overlapHolder, List.of(t3, t4, t5));
        importZerodha(combinedUser, combinedHolder, List.of(t1, t2, t3, t4, t5));

        // Then: each trade stored once (5 rows), holding 33, identical facts
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM portfolio.transactions WHERE email = ? AND stock_code = 'INFY'",
                Integer.class, overlapUser)).isEqualTo(5);
        assertThat(jdbc.queryForObject(
                "SELECT SUM(quantity) FROM portfolio.assets WHERE email = ? AND stock_code = 'INFY'",
                Double.class, overlapUser)).isEqualTo(33.0);
        assertSameFacts(combinedUser, overlapUser);
    }

    /**
     * C5 — Early charges.
     *
     * <p>Hand-derived figures with no rate card seeded:
     * buy 10 INFY @ ₹100 with ₹20 charges → lot cost ₹1,020. A later backdated row rebuilds the key, and the lot still costs
     * ₹1,020. Selling all 10 @ ₹110 with ₹0 charges shows gain = 1,100 − 1,020 = ₹80.
     */
    @Test
    void rebuild_whenNoRateCardExistsForEarlyBuyWithCharges_preservesLotCostAndSaleGain() {
        String email = "early-charges@example.com";
        String holder = holderId(email, "Holder");

        // Given: buy 10 @ ₹100 on 2016-06-01 with ₹20 charges (no rate card seeded)
        tradeV2(email, holder, "BUY", 10, 100.0, 20.0, "2016-06-01");
        AssetEntity initialLot = portfolioRepository.findByEmail(email).stream()
                .filter(lot -> LocalDate.of(2016, 6, 1).equals(lot.getTransactionDate()))
                .findFirst().orElseThrow();
        assertCanonical("initial lot cost", 1020.0, initialLot.getPrice() * initialLot.getQuantity() + initialLot.getBrokerCharges());

        // When: a later buy on 2016-07-01, then a backdated buy on 2016-06-15 triggers a key rebuild
        tradeV2(email, holder, "BUY", 5, 120.0, 0.0, "2016-07-01");
        tradeV2(email, holder, "BUY", 5, 115.0, 0.0, "2016-06-15");

        // Then: the 2016-06-01 lot still costs ₹1,020 after the rebuild
        AssetEntity rebuiltLot = portfolioRepository.findByEmail(email).stream()
                .filter(lot -> LocalDate.of(2016, 6, 1).equals(lot.getTransactionDate()))
                .findFirst().orElseThrow();
        assertCanonical("rebuilt lot broker charges", 20.0, rebuiltLot.getBrokerCharges());
        assertCanonical("rebuilt lot cost", 1020.0,
                rebuiltLot.getPrice() * rebuiltLot.getQuantity() + rebuiltLot.getBrokerCharges());

        // And selling all 10 @ ₹110 with ₹0 charges realizes a gain of ₹80 (1,100 − 1,020)
        tradeV2(email, holder, "SELL", 10, 110.0, 0.0, "2016-08-01");
        List<TradeOutcomeEntity> outcomes = tradeOutcomeRepository.findByEmail(email);
        assertThat(outcomes).hasSize(1);
        assertCanonical("sale gain", 80.0, outcomes.getFirst().getNetProfit());
    }

    private void assertHoldings(String email, double infy, double tcs, double wipro) {
        assertThat(holdingQty(email, "INFY")).isEqualTo(infy);
        assertThat(holdingQty(email, "TCS")).isEqualTo(tcs);
        assertThat(holdingQty(email, "WIPRO")).isEqualTo(wipro);
    }

    private double holdingQty(String email, String stock) {
        Double sum = jdbc.queryForObject(
                "SELECT SUM(quantity) FROM portfolio.assets WHERE email = ? AND stock_code = ?",
                Double.class, email, stock);
        return sum == null ? 0.0 : sum;
    }

    private void assertSameFacts(String expectedEmail, String actualEmail) {
        List<AssetEntity> expectedLots = sortedLots(expectedEmail);
        List<AssetEntity> actualLots = sortedLots(actualEmail);
        assertThat(actualLots).hasSameSizeAs(expectedLots);
        for (int i = 0; i < expectedLots.size(); i++) {
            AssetEntity exp = expectedLots.get(i);
            AssetEntity act = actualLots.get(i);
            assertThat(act.getStockCode()).isEqualTo(exp.getStockCode());
            assertThat(act.getTransactionDate()).isEqualTo(exp.getTransactionDate());
            assertThat(act.getQuantity()).isEqualTo(exp.getQuantity());
            assertThat(act.getCostEvidence()).isEqualTo(exp.getCostEvidence());
            assertMoney("lot price " + i, exp.getPrice(), act.getPrice());
            assertMoney("lot charges " + i, exp.getBrokerCharges(), act.getBrokerCharges());
        }

        List<TradeOutcomeEntity> expectedSales = sortedOutcomes(expectedEmail);
        List<TradeOutcomeEntity> actualSales = sortedOutcomes(actualEmail);
        assertThat(actualSales).hasSameSizeAs(expectedSales);
        for (int i = 0; i < expectedSales.size(); i++) {
            TradeOutcomeEntity exp = expectedSales.get(i);
            TradeOutcomeEntity act = actualSales.get(i);
            assertThat(act.getStockCode()).isEqualTo(exp.getStockCode());
            assertThat(act.getBuyDate()).isEqualTo(exp.getBuyDate());
            assertThat(act.getSellDate()).isEqualTo(exp.getSellDate());
            assertThat(act.getSellQuantity()).isEqualTo(exp.getSellQuantity());
            assertMoney("sale gain " + i, exp.getNetProfit(), act.getNetProfit());
        }

        List<ProfitAndLossEntity> expectedPnl = sortedPnl(expectedEmail);
        List<ProfitAndLossEntity> actualPnl = sortedPnl(actualEmail);
        assertThat(actualPnl).hasSameSizeAs(expectedPnl);
        for (int i = 0; i < expectedPnl.size(); i++) {
            ProfitAndLossEntity exp = expectedPnl.get(i);
            ProfitAndLossEntity act = actualPnl.get(i);
            assertThat(act.getFinancialYear()).isEqualTo(exp.getFinancialYear());
            FinancialReport expReport = equityDeliveryReport(exp);
            FinancialReport actReport = equityDeliveryReport(act);
            assertMoney("P&L purchase " + exp.getFinancialYear(), expReport.getPurchaseAmount(), actReport.getPurchaseAmount());
            assertMoney("P&L sell " + exp.getFinancialYear(), expReport.getSellAmount(), actReport.getSellAmount());
            assertMoney("P&L profit " + exp.getFinancialYear(), expReport.getProfit(), actReport.getProfit());
        }
    }

    private static FinancialReport equityDeliveryReport(ProfitAndLossEntity pnl) {
        return pnl.getRealisedProfits().getGainsByAssetAndSegment()
                .getOrDefault(AssetType.EQUITY, Map.of())
                .getOrDefault(TradeSegment.DELIVERY, FinancialReport.empty());
    }

    private List<AssetEntity> sortedLots(String email) {
        return portfolioRepository.findByEmail(email).stream()
                .sorted(Comparator.comparing(AssetEntity::getStockCode)
                        .thenComparing(AssetEntity::getTransactionDate)
                        .thenComparingDouble(AssetEntity::getPrice)
                        .thenComparingDouble(AssetEntity::getQuantity))
                .toList();
    }

    private List<TradeOutcomeEntity> sortedOutcomes(String email) {
        return tradeOutcomeRepository.findByEmail(email).stream()
                .sorted(Comparator.comparing(TradeOutcomeEntity::getStockCode)
                        .thenComparing(TradeOutcomeEntity::getSellDate)
                        .thenComparing(TradeOutcomeEntity::getBuyDate)
                        .thenComparingDouble(TradeOutcomeEntity::getSellQuantity)
                        .thenComparingDouble(TradeOutcomeEntity::getNetProfit))
                .toList();
    }

    private List<ProfitAndLossEntity> sortedPnl(String email) {
        return profitAndLossRepository.findAllByEmail(email).stream()
                .sorted(Comparator.comparing(ProfitAndLossEntity::getFinancialYear))
                .toList();
    }

    private void saveInfySplit(LocalDate recordDate) {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("INFY");
        split.setStockName("INFY");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(recordDate);
        split.setExDate(recordDate);
        split.setRatio("2:1");
        split.setPriority(1);
        corporateActionRepository.save(split);
    }

    private String holderWithStart(String email) {
        String holder = holderId(email, "Holder");
        starts.setStart(UserMail.from(email), new BrokerImportStartRequest(BrokerName.ZERODHA, holder, LocalDate.of(2015, 1, 1)));
        return holder;
    }

    private void importZerodha(String email, String holder, List<String[]> rows) {
        byte[] csv = tradebook(rows.toArray(String[][]::new));
        client.post().uri(uri -> uri.path(IMPORTS).queryParam("brokerName", "ZERODHA").queryParam("accountHolderId", holder).build())
                .header("Authorization", "Bearer " + generateToken(email, "USER")).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.csv", csv).parts()).exchange().expectStatus().isEqualTo(200);
    }

    private void tradeV2(String email, String holder, String side, double qty, double price,
                         double brokerCharges, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "INFY");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", holder);
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", qty);
        body.put("brokerCharges", brokerCharges);
        body.put("transactionDate", date);
        client.post().uri(TRADE_V2).header("Authorization", "Bearer " + generateToken(email, "USER"))
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange().expectStatus().isEqualTo(200);
    }

    private static List<String[]> rows2021() {
        List<String[]> rows = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            rows.add(csvRow("INFY", LocalDate.of(2021, 4 + i, 10).toString(), "buy", 10, 1000 + i * 20, "i21b" + i));
        }
        rows.add(csvRow("INFY", "2021-11-10", "sell", 15, 1200, "i21s1"));
        for (int i = 0; i < 5; i++) {
            rows.add(csvRow("TCS", LocalDate.of(2021, 4 + i, 12).toString(), "buy", 10, 3000 + i * 20, "t21b" + i));
        }
        rows.add(csvRow("TCS", "2021-10-12", "sell", 10, 3300, "t21s1"));
        rows.add(csvRow("TCS", "2021-11-12", "sell", 10, 3400, "t21s2"));
        for (int i = 0; i < 5; i++) {
            rows.add(csvRow("WIPRO", LocalDate.of(2021, 4 + i, 15).toString(), "buy", 20, 500 + i * 10, "w21b" + i));
        }
        rows.add(csvRow("WIPRO", "2021-11-15", "sell", 20, 600, "w21s1"));
        return rows;
    }

    private static List<String[]> rows2022() {
        List<String[]> rows = new ArrayList<>();
        // INFY trades in 2022 are after the 2022-06-01 2:1 split; the first buy ensures newer-first order is not short
        for (int i = 0; i < 5; i++) {
            rows.add(csvRow("INFY", LocalDate.of(2022, 7 + i, 5).toString(), "buy", 10, 600 + i * 10, "i22b" + i));
        }
        rows.add(csvRow("INFY", "2022-11-20", "sell", 15, 700, "i22s1"));
        for (int i = 0; i < 5; i++) {
            rows.add(csvRow("TCS", LocalDate.of(2022, 4 + i, 12).toString(), "buy", 10, 3200 + i * 20, "t22b" + i));
        }
        rows.add(csvRow("TCS", "2022-10-12", "sell", 10, 3500, "t22s1"));
        rows.add(csvRow("TCS", "2022-11-12", "sell", 10, 3600, "t22s2"));
        for (int i = 0; i < 5; i++) {
            rows.add(csvRow("WIPRO", LocalDate.of(2022, 4 + i, 15).toString(), "buy", 20, 520 + i * 10, "w22b" + i));
        }
        rows.add(csvRow("WIPRO", "2022-10-15", "sell", 20, 620, "w22s1"));
        rows.add(csvRow("WIPRO", "2022-11-15", "sell", 20, 640, "w22s2"));
        return rows;
    }

    private static List<String[]> rows2023() {
        List<String[]> rows = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            rows.add(csvRow("INFY", LocalDate.of(2023, 4 + i, 10).toString(), "buy", 10, 650 + i * 10, "i23b" + i));
        }
        rows.add(csvRow("INFY", "2023-10-10", "sell", 10, 750, "i23s1"));
        rows.add(csvRow("INFY", "2023-11-10", "sell", 10, 780, "i23s2"));
        for (int i = 0; i < 4; i++) {
            rows.add(csvRow("TCS", LocalDate.of(2023, 4 + i, 12).toString(), "buy", 10, 3400 + i * 20, "t23b" + i));
        }
        rows.add(csvRow("TCS", "2023-10-12", "sell", 10, 3700, "t23s1"));
        rows.add(csvRow("TCS", "2023-11-12", "sell", 10, 3800, "t23s2"));
        for (int i = 0; i < 5; i++) {
            rows.add(csvRow("WIPRO", LocalDate.of(2023, 4 + i, 15).toString(), "buy", 20, 550 + i * 10, "w23b" + i));
        }
        rows.add(csvRow("WIPRO", "2023-10-15", "sell", 20, 660, "w23s1"));
        rows.add(csvRow("WIPRO", "2023-11-15", "sell", 20, 680, "w23s2"));
        return rows;
    }

    private static String[] csvRow(String stock, String date, String side, double quantity, double price, String id) {
        return new String[] {stock, isinFor(stock), date, "NSE", "EQ", "EQ", side, "false", String.valueOf(quantity),
            String.valueOf(price), id, id, date + "T10:15:30"};
    }
}
