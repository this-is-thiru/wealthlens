package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Every way shares come in, read back through every reader of a holding's history (W-540q11). It loops over the accepted reasons,
 * so a reason added later fails here until each reader says what it means.
 */
@ExtendWith(OutputCaptureExtension.class)
class HoldingEntriesIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "holding-entries@example.com";
    private static final String PORTFOLIO = "/api/v1/me/portfolio";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<MovementReasonCode> ACCEPTED = Arrays.stream(MovementReasonCode.values())
            .filter(MovementReasonCode::isAccepted).toList();

    @Autowired
    private CorporateActionService corporateActionService;

    @Autowired
    private InstrumentRepository instruments;

    @BeforeEach
    void registerTheTradedIsins() {
        haveAccounts(OWNER, "someone-else@example.com");
        registerIsins("BOUGHT");
        ACCEPTED.forEach(reason -> registerIsins(reason.name()));
    }

    @Test
    void everyReader_whenSharesCameByEachMovement_knowsHowTheyCame() throws IOException {
        // Given — 10 of a stock per reason, stated at ₹100, 4 of each sold a year later
        Map<MovementReasonCode, String> ids = new HashMap<>();
        for (MovementReasonCode reason : ACCEPTED) {
            ids.put(reason, credit(reason));
            trade(reason.name(), "SELL", 4, 110, "2026-01-01");
        }

        // When
        JsonNode entries = get(PORTFOLIO + "/holding-entries?size=200").get("content");
        JsonNode holdings = get(PORTFOLIO + "/stocks");
        JsonNode summary = get(PORTFOLIO + "/analytics/portfolio-summary");
        String xirrMessage = post(PORTFOLIO + "/analytics/xirr", Map.of("currentPrices", ACCEPTED.stream()
                .map(reason -> Map.of("stockCode", reason.name(), "price", 110.0)).toList())).get("message").asString();
        List<String> exported = exportedStockCodes();

        // Then
        assertThat(entries.size()).isEqualTo(ACCEPTED.size() * 2);
        assertThat(summary.get("movementCredits").asLong()).isEqualTo(ACCEPTED.size());
        assertThat(summary.get("buyTrades").asLong()).isZero();
        for (MovementReasonCode reason : ACCEPTED) {
            String id = ids.get(reason);
            JsonNode entry = get(PORTFOLIO + "/holding-entries/" + id);
            assertThat(entry.get("kind").asString()).isEqualTo("MOVEMENT");
            assertThat(entry.get("reasonCode").asString()).isEqualTo(reason.name());
            assertThat(entry.get("cashRecord").asString()).as(reason.name()).isEqualTo(cashRecordOf(reason));
            assertThat(xirrMessage.contains(reason.name())).as(reason.name()).isEqualTo("NOT_RECORDED".equals(cashRecordOf(reason)));
            assertAcquiredBy(holdingOf(holdings, reason.name(), "ZERODHA"), "MOVEMENT", id);
            assertThat(exported).filteredOn(reason.name()::equals).hasSize(2);
            assertMoney(100.0, saleOf(reason.name()).getOriginalBuyPrice());
        }
    }

    @Test
    void entries_whenNarrowed_answerTheSameOnScreenAndInTheWorkbook() throws IOException {
        // Given: an allotment and a buy in January, and a sale of the bought shares in March
        String allotted = credit(MovementReasonCode.IPO_CREDIT);
        trade("BOUGHT", "BUY", 10, 100, "2025-01-10");
        trade("BOUGHT", "SELL", 4, 110, "2025-03-10");

        // When / Then
        assertNarrowedTo("kind=MOVEMENT", List.of("IPO_CREDIT"));
        assertNarrowedTo("stockCode=BOUGHT", List.of("BOUGHT", "BOUGHT"));
        assertNarrowedTo("brokerName=ZERODHA&from=2025-01-01&to=2025-01-31", List.of("IPO_CREDIT", "BOUGHT"));
        assertNarrowedTo("brokerName=UPSTOX", List.of());
        assertNarrowedTo("accountHolderId=" + ownHolderId(OWNER) + "&kind=TRADE", List.of("BOUGHT", "BOUGHT"));
        assertThat(get(PORTFOLIO + "/holding-entries?kind=TRADE&ids=" + allotted).get("content").size()).isZero();
        assertThat(call(OWNER, HttpMethod.GET, PORTFOLIO + "/holding-entries/download?from=2025-01-01", null, String.class)
                .getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void entries_whenStocksDifferByKind_sayWhatEachIsWhereverTheyAreRead() {
        // Given — an allotted share, and a bought one that the register calls an exchange-traded fund
        String allotted = credit(MovementReasonCode.IPO_CREDIT);
        trade("BOUGHT", "BUY", 10, 100, "2025-01-10");
        var bought = instruments.findById("BOUGHT").orElseThrow();
        bought.setKind(InstrumentKind.EXCHANGE_TRADED_FUND);
        instruments.save(bought);

        // When
        JsonNode shares = get(PORTFOLIO + "/holding-entries?stockCode=IPO_CREDIT").get("content");
        JsonNode funds = get(PORTFOLIO + "/holding-entries?stockCode=BOUGHT").get("content");
        JsonNode forAdmin = JSON.readTree(call("owner@example.com", "SUPER_USER", HttpMethod.GET, "/api/v1/admin/portfolio/users/" + OWNER
                + "/holding-entries?stockCode=BOUGHT", null, String.class).getBody()).get("content");

        // Then
        assertThat(shares.at("/0/instrumentKind").asString()).isEqualTo("COMPANY_SHARE");
        assertThat(funds.at("/0/instrumentKind").asString()).isEqualTo("EXCHANGE_TRADED_FUND");
        assertThat(forAdmin.at("/0/instrumentKind").asString()).isEqualTo("EXCHANGE_TRADED_FUND");
        assertThat(get(PORTFOLIO + "/holding-entries/" + allotted).get("instrumentKind").asString()).isEqualTo("COMPANY_SHARE");
        assertThat(get(PORTFOLIO + "/transactions").at("/content/0/instrumentKind").asString()).isEqualTo("EXCHANGE_TRADED_FUND");
    }

    @Test
    void totals_whenNarrowed_addUpEveryMatchingTrade() {
        // Given: 10 at 100 bought in January, 4 at 110 sold in March, 5 at 50 bought in April
        trade("BOUGHT", "BUY", 10, 100, "2025-01-10");
        trade("BOUGHT", "SELL", 4, 110, "2025-03-10");
        trade("BOUGHT", "BUY", 5, 50, "2025-04-01");

        // When
        JsonNode all = get(PORTFOLIO + "/holding-entries/totals");
        JsonNode firstQuarter = get(PORTFOLIO + "/holding-entries/totals?from=2025-01-01&to=2025-03-31");

        // Then: bought 1,000 + 250 = 1,250, sold 440
        assertThat(all.get("entries").asInt()).isEqualTo(3);
        assertMoney(1250.0, all.get("boughtRupees").asDouble());
        assertMoney(440.0, all.get("soldRupees").asDouble());
        assertThat(all.get("quarters").size()).isEqualTo(2);
        assertThat(firstQuarter.get("entries").asInt()).isEqualTo(2);
        assertMoney(1000.0, firstQuarter.get("boughtRupees").asDouble());
        assertThat(firstQuarter.get("lastDate").asString()).isEqualTo("2025-03-10");
    }

    @Test
    void entries_whenSearchedAndNarrowedToASide_answerTheSameOnScreenInTheTotalsAndInTheWorkbook() throws IOException {
        // Given: an allotment, and 10 bought in January that a bonus doubled in March before 4 were sold
        credit(MovementReasonCode.IPO_CREDIT);
        trade("BOUGHT", "BUY", 10, 100, "2025-01-10");
        perform(CorporateActionType.BONUS, "BOUGHT", "1:1", BrokerName.ZERODHA);
        trade("BOUGHT", "SELL", 4, 110, "2025-03-10");

        // When / Then
        assertNarrowedTo("search=ugh", List.of("BOUGHT", "BOUGHT", "BOUGHT"));
        assertNarrowedTo("search=ipo%20cred", List.of("IPO_CREDIT"));
        assertNarrowedTo("side=SELL", List.of("BOUGHT"));
        assertNarrowedTo("side=BUY&fromCorporateAction=false", List.of("BOUGHT"));
        assertNarrowedTo("fromCorporateAction=true", List.of("BOUGHT"));
        assertThat(get(PORTFOLIO + "/holding-entries?fromCorporateAction=true").at("/content/0/corporateActionType").asString())
                .isEqualTo("BONUS");
        JsonNode days = get(PORTFOLIO + "/holding-entries/totals?search=bought").get("days");
        assertThat(days.valueStream().map(day -> day.get("date").asString())).containsExactly("2025-01-10", "2025-03-10");
        assertMoney(1000.0, days.get(0).get("boughtRupees").asDouble());
        assertMoney(440.0, days.get(1).get("soldRupees").asDouble());
    }

    @Test
    void entries_whenRecordedAndRemoved_areLoggedWithoutTheirStockQuantityOrPrice(CapturedOutput output) {
        // Given — a buy, a later sale, then an earlier buy that rebuilds the holding (W-895)
        trade("BOUGHT", "BUY", 791919, 6271.25, "2025-01-10");
        trade("BOUGHT", "SELL", 791918, 6271.25, "2025-01-20");
        trade("BOUGHT", "BUY", 791919, 6271.25, "2025-01-05");

        // When — shares moved to another broker and back, given to another person and taken back, and allotted
        Map<String, Object> shares = Map.of("assetType", "EQUITY", "stockCode", "BOUGHT", "stockName", "Bought Ltd",
                "isin", isinFor("BOUGHT"), "quantity", 791917.0);
        Map<String, Object> move = new HashMap<>(shares);
        move.putAll(Map.of("fromBroker", "ZERODHA", "toBroker", "UPSTOX", "transferDate", "2025-02-01"));
        String moved = post(PORTFOLIO + "/custody-transfers", move).get("id").asString();
        post(PORTFOLIO + "/custody-transfers/" + moved + "/void", Map.of());
        Map<String, Object> gift = new HashMap<>(shares);
        gift.putAll(Map.of("brokerName", "ZERODHA", "direction", "DEBIT", "reasonCode", "GIFT", "movementDate", "2025-02-01",
                "counterpartyHolderId", holderId(OWNER, "Ravi")));
        String given = post(PORTFOLIO + "/movements", gift).get("id").asString();
        post(PORTFOLIO + "/movements/" + given + "/void", Map.of());
        Map<String, Object> credit = new HashMap<>(shares);
        credit.putAll(Map.of("brokerName", "ZERODHA", "direction", "CREDIT", "reasonCode", "IPO_CREDIT", "movementDate", "2025-02-01",
                "unitCost", 6271.25));
        String allotted = post(PORTFOLIO + "/movements", credit).get("id").asString();

        // Then — each is in the log by its kind and id
        assertThat(output.getAll()).contains("Recorded a BUY: transaction ", "Recorded a SELL: transaction ", "Late trade: rebuilding",
                "Recorded holding correction ", "Recorded custody transfer " + moved, "Recorded a GIFT gift: movement " + given,
                "Voided a GIFT gift: movement " + given, "Recorded a IPO_CREDIT movement: " + allotted)
                .doesNotContain("BOUGHT", "Bought Ltd", "791919", "791918", "791917", "6271.25");
    }

    @Test
    void removed_whenATradeAMovementAndATransferWereRemoved_listsTheLatestFirstWithItsReason() {
        // Given: a buy of 10 kept, and removed in turn a buy of 5 with a reason, an allotment with one, and a move without
        trade("BOUGHT", "BUY", 10, 100, "2025-01-10");
        String kept = get(PORTFOLIO + "/holding-entries").at("/content/0/id").asString();
        trade("BOUGHT", "BUY", 5, 100, "2025-01-11");
        String trade = get(PORTFOLIO + "/holding-entries").at("/content/0/id").asString();
        String allotted = credit(MovementReasonCode.IPO_CREDIT);
        String moved = post(PORTFOLIO + "/custody-transfers", Map.of("fromBroker", "ZERODHA", "toBroker", "UPSTOX",
                "assetType", "EQUITY", "stockCode", "BOUGHT", "stockName", "Bought Ltd", "isin", isinFor("BOUGHT"),
                "quantity", 2.0, "transferDate", "2025-02-01")).get("id").asString();
        post(PORTFOLIO + "/custody-transfers/" + moved + "/void", Map.of());
        post(PORTFOLIO + "/transactions/" + trade + "/amendments", Map.of("kind", "VOID", "reason", "entered twice"));
        post(PORTFOLIO + "/movements/" + allotted + "/void", Map.of("reason", "not allotted"));

        // When
        JsonNode removed = get(PORTFOLIO + "/holding-entries/removed").get("content");

        // Then
        assertThat(removed.valueStream().map(row -> row.at("/entry/id").asString())).containsExactly(allotted, trade, moved).doesNotContain(kept);
        assertThat(removed.get(0).get("reason").asString()).isEqualTo("not allotted");
        assertThat(removed.get(1).get("reason").asString()).isEqualTo("entered twice");
        assertThat(removed.get(2).path("reason").isString()).isFalse();
        assertThat(removed.valueStream().map(row -> row.at("/entry/instrumentKind").asString())).containsOnly("COMPANY_SHARE");
        assertThat(removed.valueStream().map(row -> row.at("/entry/accountHolderName").asString())).containsOnly("Self");
        assertThat(get(PORTFOLIO + "/holding-entries").at("/content/0/accountHolderName").asString()).isEqualTo("Self");
        for (String list : List.of("/custody-transfers?includeVoided=true", "/movements", "/transactions/amendments")) {
            JsonNode answer = get(PORTFOLIO + list);
            assertThat((answer.has("content") ? answer.get("content") : answer).get(0).get("accountHolderName").asString()).as(list).isEqualTo("Self");
        }
        assertThat(removed.get(1).get("removedAt").asString()).endsWith("Z");
        assertThat(get(PORTFOLIO + "/holding-entries/removed?kind=TRADE").get("content").size()).isOne();
        assertThat(json(call("someone-else@example.com", HttpMethod.GET, PORTFOLIO + "/holding-entries/removed", null, String.class))
                .get("content").size()).isZero();
    }

    @Test
    void allocation_whenEquitiesDifferByKind_splitsThemAndKeepsTheTypeTotal() {
        // Given — 300 in shares, 100 in an ETF and 100 in an InvIT, all bought before the register was updated
        buyEquities();

        // When
        JsonNode combined = get(PORTFOLIO + "/analytics/asset-allocation");
        JsonNode split = get(PORTFOLIO + "/analytics/asset-allocation?splitByKind=true");

        // Then
        assertThat(combined.size()).isOne();
        assertMoney(500, combined.get(0).get("investedValue").asDouble());
        assertThat(split.size()).isEqualTo(3);
        assertMoney(300, ofKind(split, "COMPANY_SHARE").get("investedValue").asDouble());
        assertThat(ofKind(split, "COMPANY_SHARE").get("percentage").asDouble()).isEqualTo(60.0);
        assertThat(ofKind(split, "EXCHANGE_TRADED_FUND").get("percentage").asDouble()).isEqualTo(20.0);
        assertThat(ofKind(split, "INVIT").get("percentage").asDouble()).isEqualTo(20.0);
    }

    @Test
    void stocks_whenTheRegisterDistinguishesFunds_namesTheKindOnTheHoldingAndItsLots() {
        // Given
        buyEquities();

        // When
        JsonNode stocks = get(PORTFOLIO + "/stocks");
        JsonNode lots = get(PORTFOLIO + "/stocks/FUND");

        // Then
        assertThat(holdingOf(stocks, "FUND", "ZERODHA").get("instrumentKind").asString()).isEqualTo("EXCHANGE_TRADED_FUND");
        assertThat(holdingOf(stocks, "OTHER", "ZERODHA").get("instrumentKind").asString()).isEqualTo("INVIT");
        assertThat(lots.get(0).get("instrumentKind").asString()).isEqualTo("EXCHANGE_TRADED_FUND");
    }

    @Test
    void tradeActivity_whenEquitiesDifferByKind_splitsBothSidesAndKeepsTheTypeTotal() {
        // Given
        buyEquities();
        trade("FUND", "SELL", 1, 110, "2025-03-10");

        // When
        JsonNode activity = get(PORTFOLIO + "/analytics/trade-activity");
        JsonNode grouped = activity.get("byInstrumentKind");

        // Then
        assertThat(activity.get("byAssetType").size()).isOne();
        assertMoney(500, activity.get("byAssetType").get(0).get("boughtRupees").asDouble());
        assertThat(grouped.size()).isEqualTo(3);
        JsonNode fund = ofKind(grouped, "EXCHANGE_TRADED_FUND");
        assertMoney(100, fund.get("boughtRupees").asDouble());
        assertMoney(110, fund.get("soldRupees").asDouble());
    }

    @Test
    void entries_whenInstrumentKindIsGiven_narrowThePageTotalsIdsAndWorkbookTogether() throws IOException {
        // Given
        buyEquities();
        String movement = credit(MovementReasonCode.IPO_CREDIT);
        classify("IPO_CREDIT", InstrumentKind.REIT);
        String filter = "instrumentKind=REIT";

        // When / Then
        assertNarrowedTo(filter, List.of("IPO_CREDIT"));
        assertNarrowedTo(filter + "&kind=TRADE", List.of());
        assertThat(get(PORTFOLIO + "/holding-entries/totals?" + filter).get("entries").asInt()).isOne();
        assertThat(get(PORTFOLIO + "/holding-entries?instrumentKind=INVIT&ids=" + movement).get("content").size()).isZero();
        assertThat(get(PORTFOLIO + "/holding-entries?instrumentKind=COMPANY_SHARE&size=1")
                .get("content").get(0).get("stockCode").asString()).isEqualTo("BOUGHT");
    }

    private void buyEquities() {
        registerIsins("FUND", "OTHER");
        trade("BOUGHT", "BUY", 3, 100, "2025-01-10");
        trade("FUND", "BUY", 1, 100, "2025-01-11");
        trade("OTHER", "BUY", 1, 100, "2025-01-12");
        classify("BOUGHT", InstrumentKind.COMPANY_SHARE);
        classify("FUND", InstrumentKind.EXCHANGE_TRADED_FUND);
        classify("OTHER", InstrumentKind.INVIT);
    }

    private void classify(String code, InstrumentKind kind) {
        InstrumentEntity instrument = instruments.findById(code).orElseThrow();
        instrument.is(kind);
        instruments.save(instrument);
    }

    private static JsonNode ofKind(JsonNode rows, String kind) {
        return rows.valueStream().filter(row -> row.path("instrumentKind").isString()
                && kind.equals(row.get("instrumentKind").asString())).findFirst().orElseThrow();
    }

    private void assertNarrowedTo(String query, List<String> stockCodes) throws IOException {
        List<String> listed = new ArrayList<>();
        get(PORTFOLIO + "/holding-entries?" + query).get("content").forEach(entry -> listed.add(entry.get("stockCode").asString()));
        ResponseEntity<byte[]> file = call(OWNER, HttpMethod.GET, PORTFOLIO + "/holding-entries/download?" + query, null, byte[].class);
        assertThat(file.getStatusCode().value()).isEqualTo(200);
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(file.getBody()))) {
            assertThat(workbook.getSheetAt(0).getLastRowNum()).as("rows below the header for " + query).isEqualTo(stockCodes.size());
        }
        assertThat(listed).as(query).containsExactlyInAnyOrderElementsOf(stockCodes);
    }

    @Test
    void entries_whenTheOwnerReadsOneUsers_areThatUsersNarrowedTheSameWay() {
        // Given — the user's allotment and purchase
        String allotted = credit(MovementReasonCode.IPO_CREDIT);
        trade("BOUGHT", "BUY", 10, 100, "2025-01-10");
        String path = "/api/v1/admin/portfolio/users/" + OWNER + "/holding-entries";

        // When
        JsonNode all = JSON.readTree(call("owner@example.com", "SUPER_USER", HttpMethod.GET, path, null, String.class).getBody());
        JsonNode movements = JSON.readTree(call("owner@example.com", "SUPER_USER", HttpMethod.GET, path + "?kind=MOVEMENT", null,
                String.class).getBody());
        JsonNode stranger = JSON.readTree(call("owner@example.com", "SUPER_USER", HttpMethod.GET,
                "/api/v1/admin/portfolio/users/someone-else@example.com/holding-entries", null, String.class).getBody());

        // Then
        assertThat(all.get("content")).isEqualTo(get(PORTFOLIO + "/holding-entries").get("content"));
        assertThat(all.get("content").size()).isEqualTo(2);
        assertThat(movements.get("content").size()).isOne();
        assertThat(movements.get("content").get(0).get("id").asString()).isEqualTo(allotted);
        assertThat(stranger.get("content").size()).isZero();
        assertThat(call(OWNER, HttpMethod.GET, path, null, String.class).getStatusCode().value()).isEqualTo(403);
    }

    @Test
    void entry_whenItIsAnotherUsers_answers404() {
        // Given
        String id = credit(MovementReasonCode.IPO_CREDIT);

        // When / Then
        assertThat(call("someone-else@example.com", HttpMethod.GET, PORTFOLIO + "/holding-entries/" + id, null, String.class)
                .getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void holdings_whenSharesWereBoughtThenMovedAndABonusFollowed_nameEachRecord() {
        // Given — 10 bought, all moved to Upstox, then a 1:1 bonus there
        trade("BOUGHT", "BUY", 10, 100, "2025-01-01");
        JsonNode bought = get(PORTFOLIO + "/holding-entries").get("content").get(0);
        assertAcquiredBy(holdingOf(get(PORTFOLIO + "/stocks"), "BOUGHT", "ZERODHA"), "TRADE", bought.get("id").asString());
        String transferId = post(PORTFOLIO + "/custody-transfers", Map.of("fromBroker", "ZERODHA", "toBroker", "UPSTOX",
                "assetType", "EQUITY", "stockCode", "BOUGHT", "stockName", "Bought Ltd", "isin", isinFor("BOUGHT"),
                "quantity", 10.0, "transferDate", "2025-02-01")).get("id").asString();
        assertAcquiredBy(holdingOf(get(PORTFOLIO + "/stocks"), "BOUGHT", "UPSTOX"), "TRANSFER", transferId);

        // When
        perform(CorporateActionType.BONUS, "BOUGHT", "1:1", BrokerName.UPSTOX);

        // Then — the transfer and the bonus moved no money; the buy did
        JsonNode entries = get(PORTFOLIO + "/holding-entries").get("content");
        assertThat(entries.size()).isEqualTo(3);
        assertThat(entries.get(0).get("corporateActionType").asString()).isEqualTo("BONUS");
        assertThat(entries.get(0).get("cashRecord").asString()).isEqualTo("NONE");
        assertThat(entries.get(1).get("id").asString()).isEqualTo(transferId);
        assertThat(entries.get(1).get("cashRecord").asString()).isEqualTo("NONE");
        assertThat(entries.get(2).get("cashRecord").asString()).isEqualTo("RECORDED");
        assertThat(holdingOf(get(PORTFOLIO + "/stocks"), "BOUGHT", "UPSTOX").get("acquisitions").size()).isEqualTo(2);
    }

    @Test
    void sale_whenTheAllottedSharesWereSplit_keepsTheIssuePriceOnTheTradePathAndInTheReplay() {
        // Given — 10 allotted at ₹100, split 2:1 to 20 at ₹50
        credit(MovementReasonCode.IPO_CREDIT);
        perform(CorporateActionType.STOCK_SPLIT, "IPO_CREDIT", "2:1", BrokerName.ZERODHA);

        // When
        trade("IPO_CREDIT", "SELL", 4, 60, "2026-01-01");

        // Then — and a rebuild would write the same row
        TradeOutcomeEntity sale = saleOf("IPO_CREDIT");
        assertMoney(100.0, sale.getOriginalBuyPrice());
        assertMoney(50.0, sale.getCorporateActionAdjustedBuyPrice());
        ResponseEntity<String> differences = call(OWNER, "SUPER_USER", HttpMethod.GET,
                "/api/v1/admin/portfolio/users/" + OWNER + "/holding-rebuild/differences", null, String.class);
        JsonNode content = json(differences).get("content");
        assertThat(content.size()).as(content::toString).isZero();
    }

    /** What the plan says of each reason; exhaustive, so a new one does not compile until it is decided. */
    private static String cashRecordOf(MovementReasonCode reason) {
        return switch (reason) {
            case IPO_CREDIT -> "RECORDED";
            case OWN_ACCOUNT_TRANSFER -> "NONE";
            case ESOP_CREDIT, GIFT, FAMILY_TRANSFER, OPENING_POSITION -> "NOT_RECORDED";
        };
    }

    private String credit(MovementReasonCode reason) {
        Map<String, Object> body = new HashMap<>(Map.of("brokerName", "ZERODHA", "assetType", "EQUITY", "stockCode", reason.name(),
                "stockName", reason.name(), "isin", isinFor(reason.name()), "direction", "CREDIT", "reasonCode", reason.name(),
                "quantity", 10.0, "movementDate", "2025-01-01", "unitCost", 100.0));
        switch (reason) {
            case IPO_CREDIT, OWN_ACCOUNT_TRANSFER -> { }
            case ESOP_CREDIT -> body.put("allotmentOrTransferDate", "2025-01-01");
            case GIFT, FAMILY_TRANSFER -> body.put("previousOwnerAcquisitionDate", "2020-01-15");
            case OPENING_POSITION -> body.putAll(Map.of("acquisitionDate", "2024-06-01", "acquisitionDateBound", "ON_OR_BEFORE",
                    "acquisitionMode", "PURCHASE", "openingSource", "HAND"));
        }
        return post(PORTFOLIO + "/movements", body).get("id").asString();
    }

    private void trade(String stockCode, String side, double quantity, double price, String date) {
        ResponseEntity<String> answer = call(OWNER, HttpMethod.POST, PORTFOLIO + "/transaction/v2", Map.of("stockCode", stockCode,
                "stockName", stockCode, "exchangeName", "NSE", "brokerName", "ZERODHA", "assetType", "EQUITY", "segment", "DELIVERY",
                "price", price, "quantity", quantity, "transactionType", side, "transactionDate", date), String.class);
        assertThat(answer.getStatusCode().is2xxSuccessful()).as(answer.getBody()).isTrue();
    }

    private void perform(CorporateActionType type, String stockCode, String ratio, BrokerName broker) {
        LocalDate day = LocalDate.of(2025, 3, 1);
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode(stockCode);
        action.setStockName(stockCode);
        action.setType(type);
        action.setAssetType(AssetType.EQUITY);
        action.setRecordDate(day);
        action.setExDate(day);
        action.setAllotmentDate(day);
        action.setRatio(ratio);
        action.setPriority(1);
        corporateActionService.performPendingCorporateAction(OWNER, corporateActionRepository.save(action), broker);
    }

    private TradeOutcomeEntity saleOf(String stockCode) {
        return tradeOutcomeRepository.findByEmail(OWNER).stream().filter(row -> stockCode.equals(row.getStockCode()))
                .findFirst().orElseThrow();
    }

    private static JsonNode holdingOf(JsonNode holdings, String stockCode, String broker) {
        return holdings.valueStream().filter(holding -> stockCode.equals(holding.get("stockCode").asString())
                && broker.equals(holding.get("brokerName").asString())).findFirst().orElseThrow();
    }

    private static void assertAcquiredBy(JsonNode holding, String kind, String id) {
        assertThat(holding.get("acquisitions").size()).isEqualTo(1);
        assertThat(holding.get("acquisitions").get(0).get("kind").asString()).isEqualTo(kind);
        assertThat(holding.get("acquisitions").get(0).get("id").asString()).isEqualTo(id);
    }

    private List<String> exportedStockCodes() throws IOException {
        ResponseEntity<byte[]> file = call(OWNER, HttpMethod.POST, PORTFOLIO + "/stocks/download",
                Map.of("entityName", "holding-entries", "selectedColumns", List.of("stockCode")), byte[].class);
        assertThat(file.getStatusCode().value()).isEqualTo(200);
        List<String> codes = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(file.getBody()))) {
            for (Row row : workbook.getSheetAt(0)) {
                codes.add(row.getCell(0).getStringCellValue());
            }
        }
        return codes;
    }

    private JsonNode get(String path) {
        return json(call(OWNER, HttpMethod.GET, path, null, String.class));
    }

    private JsonNode post(String path, Object body) {
        return json(call(OWNER, HttpMethod.POST, path, body, String.class));
    }

    private static JsonNode json(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().is2xxSuccessful()).as(response.getBody()).isTrue();
        return JSON.readTree(response.getBody());
    }

    private <T> ResponseEntity<T> call(String email, HttpMethod method, String path, Object body, Class<T> type) {
        return call(email, "USER", method, path, body, type);
    }

    private <T> ResponseEntity<T> call(String email, String role, HttpMethod method, String path, Object body, Class<T> type) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email, role));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(URI.create(serverUrl + path), method, new HttpEntity<>(body, headers), type);
    }
}
