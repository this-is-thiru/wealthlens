package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.brokercharges.entity.ChargeInstrumentEntity;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.LastlyPerformedCorporateAction;
import com.thiru.wealthlens.corporate.entity.model.DemergerDetail;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.entity.InstrumentFundSharesEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.repository.InstrumentFundSharesRepository;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * W-356a (D-1174): a name or symbol change is recorded once and applied for every user, moving every row of the old code to
 * the new one whatever its date. Expected values are worked by hand in each test's Given; BARBEQUE → UFBL is D-849's rename.
 */
class StockRenameIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "rename-owner@example.com";
    private static final String OTHER = "rename-other@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private InstrumentAliasRepository instrumentAliasRepository;

    @Autowired
    private InstrumentFundSharesRepository instrumentFundSharesRepository;

    private ResponseEntity<String> call(HttpMethod method, String path, String email, String role, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(email, role));
        RestTemplate client = new RestTemplate(new org.springframework.http.client.JdkClientHttpRequestFactory());
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + path), method, new HttpEntity<>(body, headers),
                String.class);
    }

    private ResponseEntity<String> trade(String email, String stockCode, String type, double quantity, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode);
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("price", 100.0);
        body.put("quantity", quantity);
        body.put("transactionType", type);
        body.put("accountType", "SELF");
        body.put("accountHolder", "Self");
        body.put("transactionDate", date);
        return call(HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", email, "USER", body);
    }

    private void buy(String email, double quantity, String date) {
        ResponseEntity<String> response = trade(email, "BARBEQUE", "BUY", quantity, date);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
    }

    private ResponseEntity<String> recordRename(Map<String, Object> overrides) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "BARBEQUE");
        body.put("stockName", "Barbeque Nation Hospitality");
        body.put("toStockCode", "UFBL");
        body.put("toStockName", "United Foodbrands");
        body.put("type", "NAME_OR_SYMBOL_CHANGE");
        body.put("assetType", "EQUITY");
        body.put("recordDate", "2024-02-15");
        body.put("exDate", "2024-02-15");
        body.putAll(overrides);
        return call(HttpMethod.POST, "/api/v1/admin/corporate-actions", OWNER, "SUPER_USER", body);
    }

    private String renameId() {
        return corporateActionRepository.findByType(CorporateActionType.NAME_OR_SYMBOL_CHANGE).getFirst().getId();
    }

    private ResponseEntity<String> perform(String id) {
        return call(HttpMethod.PUT, "/api/v1/admin/corporate-actions/" + id + "/perform", OWNER, "SUPER_USER", null);
    }

    private static double quantity(List<AssetEntity> lots) {
        return lots.stream().mapToDouble(AssetEntity::getQuantity).sum();
    }

    private static String detail(ResponseEntity<String> response) {
        return JSON.readTree(response.getBody()).get("detail").asString();
    }

    private void addFundShares(String stockCode, String taxYear) {
        InstrumentFundSharesEntity shares = new InstrumentFundSharesEntity();
        shares.setStockCode(stockCode);
        shares.setTaxYear(taxYear);
        shares.setListedEquityBasisPoints(10_000);
        instrumentFundSharesRepository.save(shares);
    }

    private void addGuard(String stockCode, LocalDate actionDate) {
        lastlyPerformedCorporateActionRepo.save(LastlyPerformedCorporateAction.builder().email(OWNER).stockCode(stockCode)
                .assetType(AssetType.EQUITY).actionType(CorporateActionType.STOCK_SPLIT).actionDate(actionDate)
                .brokerName(BrokerName.ZERODHA).build());
    }

    private CorporateActionEntity earlierSplit() {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("BARBEQUE");
        split.setStockName("Barbeque Nation Hospitality");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRatio("2:1");
        split.setRecordDate(LocalDate.of(2023, 6, 1));
        split.setExDate(LocalDate.of(2023, 6, 1));
        return corporateActionRepository.save(split);
    }

    private CorporateActionEntity demergerAllotting(String stockCode) {
        DemergerDetail.DemergerStock allotted = new DemergerDetail.DemergerStock();
        allotted.setStockCode(stockCode);
        allotted.setStockName(stockCode);
        DemergerDetail detail = new DemergerDetail();
        detail.setDemergerRatio("1:1");
        detail.setDemergerPriceRatio("90:10");
        detail.setMainStockCode("PARENT");
        detail.setMainStockName("PARENT");
        detail.setDemergerStocks(List.of(allotted));
        CorporateActionEntity demerger = new CorporateActionEntity();
        demerger.setStockCode("PARENT");
        demerger.setStockName("PARENT");
        demerger.setType(CorporateActionType.DEMERGER);
        demerger.setAssetType(AssetType.EQUITY);
        demerger.setDemergerDetail(detail);
        demerger.setRecordDate(LocalDate.of(2023, 9, 1));
        demerger.setExDate(LocalDate.of(2023, 9, 1));
        return corporateActionRepository.save(demerger);
    }

    private void addTemporaryTrade() {
        AssetRequest request = new AssetRequest();
        request.setStockCode("BARBEQUE");
        request.setStockName("Barbeque Nation Hospitality");
        TransactionEntity temporary = new TransactionEntity();
        temporary.setEmail(OWNER);
        temporary.setStockCode("BARBEQUE");
        temporary.setStockName("Barbeque Nation Hospitality");
        temporary.setBrokerName(BrokerName.ZERODHA);
        temporary.setAssetType(AssetType.EQUITY);
        temporary.setTransactionType(TransactionType.BUY);
        temporary.setQuantity(4.0);
        temporary.setTransactionDate(LocalDate.of(2024, 3, 5));
        temporary.setAssetRequest(request);
        transactionRepository.save(temporary);
    }

    @Test
    void perform_whenARenameIsRecorded_movesEveryRowOfTheOldCodeAndASecondRunChangesNothing() {
        // Given -- the owner buys 10 (2024-01-10), sells 3 (2024-01-20), buys 5 (2024-03-01, after the record date 2024-02-15);
        // the other user buys 7 (2024-02-01); a temporary trade, an alias, fund shares, a charge profile, an earlier split with
        // its guard and a demerger allotting BARBEQUE all name the old code
        buy(OWNER, 10, "2024-01-10");
        assertThat(trade(OWNER, "BARBEQUE", "SELL", 3, "2024-01-20").getStatusCode().value()).isEqualTo(200);
        buy(OWNER, 5, "2024-03-01");
        buy(OTHER, 7, "2024-02-01");
        addTemporaryTrade();
        instrumentAliasRepository.save(new InstrumentAliasEntity(null, InstrumentAliasKind.ISIN, null, "INE000TEST01", "BARBEQUE", null));
        addFundShares("BARBEQUE", "2025-26");
        ChargeInstrumentEntity profile = new ChargeInstrumentEntity();
        profile.setStockCode("BARBEQUE");
        profile.setStartDate(LocalDate.of(2025, 4, 1));
        chargeInstrumentRepository.save(profile);
        CorporateActionEntity split = earlierSplit();
        addGuard("BARBEQUE", LocalDate.of(2023, 6, 1));
        CorporateActionEntity demerger = demergerAllotting("BARBEQUE");
        long chargesBefore = userChargeRepository.count();
        assertThat(recordRename(Map.of()).getStatusCode().value()).isEqualTo(200);

        // When
        ResponseEntity<String> first = perform(renameId());
        ResponseEntity<String> second = perform(renameId());

        // Then -- lots: owner 7 + 5, other 7 = 19 units in three lots, each carrying the rename once
        assertThat(first.getStatusCode().value()).as(first.getBody()).isEqualTo(200);
        assertThat(second.getStatusCode().value()).as(second.getBody()).isEqualTo(200);
        assertThat(portfolioRepository.findByStockCode("BARBEQUE")).isEmpty();
        List<AssetEntity> lots = portfolioRepository.findByStockCode("UFBL");
        assertThat(lots).hasSize(3).allSatisfy(lot -> {
            assertThat(lot.getStockName()).isEqualTo("United Foodbrands");
            assertThat(lot.getCorporateActions()).filteredOn(action -> action.getType() == CorporateActionType.NAME_OR_SYMBOL_CHANGE)
                    .hasSize(1);
        });
        assertThat(quantity(lots)).isEqualTo(19.0);
        // transactions: three buys, one sale, the temporary trade and the request it is redriven through
        assertThat(transactionRepository.findByStockCode("BARBEQUE")).isEmpty();
        List<TransactionEntity> transactions = transactionRepository.findByStockCode("UFBL");
        assertThat(transactions).hasSize(5);
        assertThat(transactions).filteredOn(transaction -> transaction.getAssetRequest() != null)
                .allSatisfy(transaction -> assertThat(transaction.getAssetRequest().getStockCode()).isEqualTo("UFBL"));
        assertThat(tradeOutcomeRepository.findAll()).isNotEmpty().allSatisfy(outcome -> assertThat(outcome.getStockCode()).isEqualTo("UFBL"));
        assertThat(userChargeRepository.findAll()).hasSize((int) chargesBefore)
                .allSatisfy(charge -> assertThat(charge.getStockCode()).isEqualTo("UFBL"));
        assertThat(instrumentAliasRepository.findAll()).singleElement().satisfies(alias -> assertThat(alias.getStockCode()).isEqualTo("UFBL"));
        assertThat(instrumentFundSharesRepository.findByStockCode("UFBL")).hasSize(1);
        assertThat(chargeInstrumentRepository.findByStockCode("UFBL")).hasSize(1);
        assertThat(corporateActionRepository.findById(split.getId()).orElseThrow().getStockCode()).isEqualTo("UFBL");
        assertThat(corporateActionRepository.findById(demerger.getId()).orElseThrow().getDemergerDetail().getDemergerStocks())
                .singleElement().satisfies(stock -> assertThat(stock.getStockCode()).isEqualTo("UFBL"));
        assertThat(lastlyPerformedCorporateActionRepo.findAll()).singleElement()
                .satisfies(guard -> assertThat(guard.getStockCode()).isEqualTo("UFBL"));
        // the rename's own row keeps the old code as the fact
        CorporateActionEntity rename = corporateActionRepository.findById(renameId()).orElseThrow();
        assertThat(rename.getStockCode()).isEqualTo("BARBEQUE");
        assertThat(rename.getToStockCode()).isEqualTo("UFBL");
    }

    @Test
    void sellV2_afterARename_sellsTheLotsBoughtUnderTheOldCodeFirstInFirstOut() {
        // Given -- 10 bought 2024-01-10 and 5 bought 2024-03-01 (after the record date), renamed
        buy(OWNER, 10, "2024-01-10");
        buy(OWNER, 5, "2024-03-01");
        recordRename(Map.of());
        perform(renameId());

        // When -- 12 sold under the new code: 10 from the first lot, 2 from the second
        ResponseEntity<String> sale = trade(OWNER, "UFBL", "SELL", 12, "2024-04-01");

        // Then -- 15 - 12 = 3 left, all in the second lot
        assertThat(sale.getStatusCode().value()).as(sale.getBody()).isEqualTo(200);
        assertThat(quantity(portfolioRepository.findByStockCode("UFBL"))).isEqualTo(3.0);
    }

    @Test
    void addCorporateAction_whenARenameNamesNoNewCode_answers400() {
        // When
        Map<String, Object> noNewCode = new HashMap<>();
        noNewCode.put("toStockCode", null);
        ResponseEntity<String> response = recordRename(noNewCode);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(response)).isEqualTo("A name or symbol change names the stock's new code, but none was given");
        assertThat(corporateActionRepository.findAll()).isEmpty();
    }

    @Test
    void perform_whenAStoredRenameHasNoNewName_answers400AndMovesNothing() {
        // Given -- stored before the entry check existed: no new name
        buy(OWNER, 10, "2024-01-10");
        CorporateActionEntity rename = new CorporateActionEntity();
        rename.setStockCode("BARBEQUE");
        rename.setToStockCode("UFBL");
        rename.setType(CorporateActionType.NAME_OR_SYMBOL_CHANGE);
        rename.setRecordDate(LocalDate.of(2024, 2, 15));
        rename.setExDate(LocalDate.of(2024, 2, 15));
        String id = corporateActionRepository.save(rename).getId();

        // When
        ResponseEntity<String> response = perform(id);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(response)).isEqualTo("A name or symbol change names the stock's new name, but none was given");
        assertThat(portfolioRepository.findByStockCode("BARBEQUE")).hasSize(1);
    }

    @Test
    void perform_whenBothCodesHaveFundSharesForOneYear_answers400AndMovesNothing() {
        // Given
        buy(OWNER, 10, "2024-01-10");
        addFundShares("BARBEQUE", "2025-26");
        addFundShares("UFBL", "2025-26");
        recordRename(Map.of());

        // When
        ResponseEntity<String> response = perform(renameId());

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(response)).isEqualTo("BARBEQUE cannot become UFBL: both have fund shares for [2025-26], and one would be lost;"
                + " remove one before renaming");
        assertThat(portfolioRepository.findByStockCode("BARBEQUE")).hasSize(1);
        assertThat(instrumentFundSharesRepository.findByStockCode("BARBEQUE")).hasSize(1);
    }

    @Test
    void perform_whenTheNewCodeHasAGuardForTheSameAction_keepsTheLaterDateInOneRow() {
        // Given -- the owner's split guard on BARBEQUE is 2023-06-01, on UFBL 2022-01-01
        addGuard("BARBEQUE", LocalDate.of(2023, 6, 1));
        addGuard("UFBL", LocalDate.of(2022, 1, 1));
        recordRename(Map.of());

        // When
        ResponseEntity<String> response = perform(renameId());

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        assertThat(lastlyPerformedCorporateActionRepo.findAll()).singleElement().satisfies(guard -> {
            assertThat(guard.getStockCode()).isEqualTo("UFBL");
            assertThat(guard.getActionDate()).isEqualTo(LocalDate.of(2023, 6, 1));
        });
    }

    @Test
    void perform_whenNoActionHasTheId_answers400() {
        // When
        ResponseEntity<String> response = perform("missing");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(response)).isEqualTo("No corporate action found with id: missing");
    }

    private ResponseEntity<String> tradeV1(String stockCode, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", stockCode);
        body.put("stockName", stockCode);
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("price", 100.0);
        body.put("quantity", 1.0);
        body.put("transactionType", "BUY");
        body.put("accountType", "SELF");
        body.put("accountHolder", "Self");
        body.put("transactionDate", date);
        return call(HttpMethod.POST, "/api/v1/me/portfolio/transaction", OWNER, "USER", body);
    }

    @Test
    void addTransactionV2_whenTheCodeWasRenamed_answers400NamingTheNewCodeWhateverTheDate() {
        // Given -- BARBEQUE → UFBL recorded (ex-date 2024-02-15), not yet applied
        recordRename(Map.of());
        String refusal = "BARBEQUE was renamed UFBL (ex-date 2024-02-15); enter the trade under UFBL";

        // When -- one buy after the ex-date, one before it (Q1a), one under the new code
        ResponseEntity<String> after = trade(OWNER, "BARBEQUE", "BUY", 1, "2024-04-01");
        ResponseEntity<String> before = trade(OWNER, "BARBEQUE", "BUY", 1, "2023-12-01");
        ResponseEntity<String> current = trade(OWNER, "UFBL", "BUY", 1, "2024-04-01");

        // Then
        assertThat(after.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(after)).isEqualTo(refusal);
        assertThat(before.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(before)).isEqualTo(refusal);
        assertThat(current.getStatusCode().value()).as(current.getBody()).isEqualTo(200);
        assertThat(transactionRepository.findByStockCode("BARBEQUE")).isEmpty();
    }

    @Test
    void addTransaction_whenTheCodeWasRenamed_answers400NamingTheNewCode() {
        // Given
        recordRename(Map.of());

        // When -- V1 shares the check (C4a)
        ResponseEntity<String> response = tradeV1("BARBEQUE", "2024-04-01");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(response)).isEqualTo("BARBEQUE was renamed UFBL (ex-date 2024-02-15); enter the trade under UFBL");
    }

    @Test
    void addTransactionV2_whenTheCodeWasRenamedTwice_namesTheLatestCode() {
        // Given -- BARBEQUE → UFBL (2024-02-15), then UFBL → UFL (2025-01-10)
        recordRename(Map.of());
        recordRename(Map.of("stockCode", "UFBL", "stockName", "United Foodbrands", "toStockCode", "UFL", "toStockName", "UFL Ltd",
                "recordDate", "2025-01-10", "exDate", "2025-01-10"));

        // When
        ResponseEntity<String> response = trade(OWNER, "BARBEQUE", "BUY", 1, "2025-03-01");

        // Then (Q2a)
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(response)).isEqualTo("BARBEQUE was renamed UFBL (ex-date 2024-02-15), then UFL (ex-date 2025-01-10); enter the"
                + " trade under UFL");
    }

    @Test
    void addTransactionV2_whenTheRecordedRenamesFormALoop_answers400NamingIt() {
        // Given
        recordRename(Map.of());
        recordRename(Map.of("stockCode", "UFBL", "stockName", "United Foodbrands", "toStockCode", "BARBEQUE",
                "toStockName", "Barbeque Nation Hospitality", "recordDate", "2025-01-10", "exDate", "2025-01-10"));

        // When
        ResponseEntity<String> response = trade(OWNER, "BARBEQUE", "BUY", 1, "2025-03-01");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(response)).isEqualTo("The recorded renames of BARBEQUE form a loop (BARBEQUE → UFBL → BARBEQUE); correct them"
                + " before entering a trade");
    }

    @Test
    void addTransactionV2_whenOnlyTheNameChanged_takesTheTrade() {
        // Given -- the code stays BARBEQUE
        recordRename(Map.of("toStockCode", "BARBEQUE", "toStockName", "Barbeque Nation Ltd"));

        // When
        ResponseEntity<String> response = trade(OWNER, "BARBEQUE", "BUY", 1, "2024-04-01");

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
    }

    @Test
    void addTransactionV2_whenAStoredRenameNamesNoNewCode_answers400() {
        // Given -- stored before the entry check existed
        CorporateActionEntity rename = new CorporateActionEntity();
        rename.setStockCode("BARBEQUE");
        rename.setType(CorporateActionType.NAME_OR_SYMBOL_CHANGE);
        rename.setRecordDate(LocalDate.of(2024, 2, 15));
        rename.setExDate(LocalDate.of(2024, 2, 15));
        corporateActionRepository.save(rename);

        // When
        ResponseEntity<String> response = trade(OWNER, "BARBEQUE", "BUY", 1, "2024-04-01");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(detail(response)).isEqualTo("A recorded rename of BARBEQUE names no new code; correct it before entering a trade");
    }
}
