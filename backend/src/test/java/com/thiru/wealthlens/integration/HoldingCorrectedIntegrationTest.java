package com.thiru.wealthlens.integration;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.service.CorporateActionService;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfileRepository;
import io.restassured.RestAssured;
import java.net.URI;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A holding correction marks the drafts of the holder it changed (W-540d4): a rebuild (W-540d2a) rewrites the holder's sale
 * rows and profit-and-loss years, so a tax draft computed from the old figures must say so until it is computed again. The
 * correction is the *late split* of W-540d3a: 10 bought at ₹1,000 and 6 sold at ₹520, then a 2:1 split recorded after the
 * sale and performed, which corrects FY 2025-26's gain from 6×520 − 6×1,000 = −2,880 to 6×520 − 6×500 = +120. No rate cards,
 * so the figures carry no charge.
 */
class HoldingCorrectedIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "holding-corrected@example.com";
    private static final String TAX = "/api/v1/me/tax";
    private static final String TRADE = "/api/v1/me/portfolio/transaction/v2";
    private static final String REGIME = "{\"regime\": \"NEW_TAX_REGIME\"}";
    private static final String ENTRIES = """
            [{"op": "replace", "path": "/filing/dueDate", "value": "2026-07-31"},
             {"op": "replace", "path": "/filing/taxAtSource", "value": {"amountInRupees": 0}}]""";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private CorporateActionService corporateActionService;

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY", "TCS");
    }

    @Test
    void perform_whenALateSplitIsCorrected_marksOnlyTheHoldersYearDraftAndComputingClearsIt() {
        // Given: a profile on the holder with a draft for 2025-26 and one for 2026-27, and another holder's profile and draft
        String ownHolder = ownHolderId(EMAIL);
        String ownProfile = profile(ownHolder, "ABCDE1234F");
        String draft2025 = draft(ownProfile, 2025);
        String draft2026 = draft(ownProfile, 2026);
        String otherDraft2025 = draft(profile(holderId(EMAIL, "Ravi"), "PQRSX6789Z"), 2025);

        // 10 bought at ₹1,000 on 1 Jan, 6 sold at ₹520 on 1 Mar: FY 2025-26 gain 6×520 − 6×1,000 = −2,880
        trade("BUY", 10, 1000, "2026-01-01");
        trade("SELL", 6, 520, "2026-03-01");

        // When: the split (record date 1 Feb) is recorded after the sale and performed, correcting the key's FY 2025-26 gain
        corporateActionService.performPendingCorporateAction(EMAIL, split("2:1", LocalDate.of(2026, 2, 1)),
                BrokerName.ZERODHA);

        // Then: the 2025-26 draft is marked, naming the holder and the one correction; the other two are not
        JsonNode marked = view(draft2025).get("holdingsChanged");
        assertThat(marked).as("the 2025-26 draft is marked").isNotNull();
        assertThat(marked.get("accountHolderId").asString()).isEqualTo(ownHolder);
        assertThat(marked.get("correctionIds").size()).isEqualTo(1);
        assertThat(marked.get("since").asString()).endsWith("Z");
        assertThat(view(draft2026).get("holdingsChanged")).as("the 2026-27 draft is not the correction's year").isNull();
        assertThat(view(otherDraft2025).get("holdingsChanged")).as("another holder's draft").isNull();

        // And computing the 2025-26 draft clears it
        patch(draft2025);
        assertThat(call(HttpMethod.POST, TAX + "/drafts/" + draft2025 + "/compute", "USER", REGIME, null)
                .getStatusCode().value()).as("compute").isEqualTo(200);
        assertThat(view(draft2025).get("holdingsChanged")).isNull();
    }

    @Test
    void perform_whenTheKeyHasNoSale_marksNoDraft() {
        // Given: a profile and a draft, and a buy with no sale
        String draft2025 = draft(profile(ownHolderId(EMAIL), "ABCDE1234F"), 2025);
        trade("BUY", 10, 1000, "2026-01-01");

        // When: the split's apply reproduces the replay, so the rebuild changes no gain and publishes nothing
        corporateActionService.performPendingCorporateAction(EMAIL, split("2:1", LocalDate.of(2026, 2, 1)),
                BrokerName.ZERODHA);

        // Then
        assertThat(view(draft2025).get("holdingsChanged")).isNull();
    }

    /** Held 361 days, then 370, so the sale turns long-term; 100 × (1,200 − 1,000) = 20,000 either way (W-619). */
    @Test
    void amend_whenABuyDateChangesTheTermAndNotTheProfit_marksTheSaleYearsDraft() {
        // Given
        String ownProfile = profile(ownHolderId(EMAIL), "ABCDE1234F");
        String draft2025 = draft(ownProfile, 2025);
        String draft2026 = draft(ownProfile, 2026);
        trade("BUY", 100, 1000, "2025-07-10");
        trade("SELL", 100, 1200, "2026-07-06");

        // When
        amendTheBuyOf("2025-07-10", "transactionDate", "2025-07-01");

        // Then
        assertThat(tradeOutcomeRepository.findByEmail(EMAIL)).singleElement().satisfies(row -> {
            assertThat(row.getBuyDate()).isEqualTo(LocalDate.of(2025, 7, 1));
            assertMoney(20_000, row.getNetProfit());
        });
        assertThat(view(draft2026).get("holdingsChanged")).as("the sale's year").isNotNull();
        assertThat(view(draft2025).get("holdingsChanged")).as("the buy's year").isNull();
    }

    @Test
    void amend_whenOnlyOneSalesLotChanges_marksOnlyThatSalesYear() {
        // Given -- the first sale takes the July lot, the second the August one
        String ownProfile = profile(ownHolderId(EMAIL), "ABCDE1234F");
        String draft2025 = draft(ownProfile, 2025);
        String draft2026 = draft(ownProfile, 2026);
        trade("BUY", 10, 1000, "2025-07-10");
        trade("BUY", 10, 1000, "2025-08-01");
        trade("SELL", 10, 1200, "2026-03-02");
        trade("SELL", 10, 1200, "2026-06-10");

        // When
        amendTheBuyOf("2025-08-01", "transactionDate", "2025-08-05");

        // Then
        assertThat(view(draft2025).get("holdingsChanged")).as("the first sale is as it was").isNull();
        assertThat(view(draft2026).get("holdingsChanged")).as("the second sale's lot moved").isNotNull();
    }

    @Test
    void amend_whenTheCorrectedSharesAreUnsold_marksNoDraft() {
        // Given
        String ownProfile = profile(ownHolderId(EMAIL), "ABCDE1234F");
        String draft2025 = draft(ownProfile, 2025);
        String draft2026 = draft(ownProfile, 2026);
        trade("BUY", 10, 1000, "2025-07-10");

        // When
        amendTheBuyOf("2025-07-10", "price", 1100);

        // Then
        assertThat(view(draft2025).get("holdingsChanged")).isNull();
        assertThat(view(draft2026).get("holdingsChanged")).isNull();
    }

    @Test
    void compute_whenFiledDraftHasHoldingsChanged_keepsFlagWhileReadyDraftClearsIt() {
        // Given: a filed (ACTED_ON) draft and a READY draft for 2025-26 on the same profile
        String ownProfile = profile(ownHolderId(EMAIL), "ABCDE1234F");
        String filedDraft = draft(ownProfile, 2025);
        String readyDraft = draft(ownProfile, 2025);
        patch(filedDraft);
        patch(readyDraft);
        setStatus(filedDraft, "READY");
        setStatus(filedDraft, "ACTED_ON");
        setStatus(readyDraft, "READY");

        // 10 bought at ₹1,000 on 1 Jan, 6 sold at ₹520 on 1 Mar; then a late 2:1 split changes FY 2025-26's gain
        trade("BUY", 10, 1000, "2026-01-01");
        trade("SELL", 6, 520, "2026-03-01");
        corporateActionService.performPendingCorporateAction(EMAIL, split("2:1", LocalDate.of(2026, 2, 1)),
                BrokerName.ZERODHA);

        assertThat(view(filedDraft).get("holdingsChanged")).as("filed draft marked").isNotNull();
        assertThat(view(readyDraft).get("holdingsChanged")).as("ready draft marked").isNotNull();

        // When: both drafts are computed again
        assertThat(call(HttpMethod.POST, TAX + "/drafts/" + filedDraft + "/compute", "USER", REGIME, null)
                .getStatusCode().value()).as("compute filed").isEqualTo(200);
        assertThat(call(HttpMethod.POST, TAX + "/drafts/" + readyDraft + "/compute", "USER", REGIME, null)
                .getStatusCode().value()).as("compute ready").isEqualTo(200);

        // Then: the filed draft keeps holdingsChanged (W-586e e4 C1); the READY draft clears it
        JsonNode filedView = view(filedDraft);
        assertThat(filedView.get("status").asString()).isEqualTo("ACTED_ON");
        assertThat(filedView.get("holdingsChanged")).as("filed draft keeps holdingsChanged").isNotNull();
        assertThat(view(readyDraft).get("holdingsChanged")).as("ready draft clears holdingsChanged").isNull();
    }

    private void amendTheBuyOf(String date, String field, Object value) {
        String buy = transactionRepository.findByEmail(EMAIL).stream()
                .filter(trade -> trade.getTransactionType() == TransactionType.BUY
                        && trade.getTransactionDate().equals(LocalDate.parse(date)))
                .findFirst().orElseThrow().getId();
        ResponseEntity<String> amended = call(HttpMethod.POST, "/api/v1/me/portfolio/transactions/" + buy + "/amendments", "USER",
                Map.of("kind", "AMEND", "reason", "W-619 test correction", field, value), null);
        assertThat(amended.getStatusCode().value()).as(amended.getBody()).isEqualTo(200);
    }

    private void setStatus(String draftId, String status) {
        ResponseEntity<String> changed = call(HttpMethod.POST, TAX + "/drafts/" + draftId + "/status", "USER",
                "{\"status\": \"" + status + "\"}", null);
        assertThat(changed.getStatusCode().value()).as(changed.getBody()).isEqualTo(200);
    }

    /** Registers a profile naming {@code holderId}, returning its id. */
    private String profile(String holderId, String pan) {
        ResponseEntity<String> created = call(HttpMethod.POST, TAX + "/profiles", "USER", """
                {"name": "Self", "pan": "%s", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "accountHolderId": "%s"}""".formatted(pan, holderId), null);
        assertThat(created.getStatusCode().value()).as(created.getBody()).isEqualTo(200);
        return taxpayerProfileRepository.findByEmailAndAccountHolderId(EMAIL, holderId).getFirst().getId();
    }

    /** Creates a draft for the year, returning its id. */
    private String draft(String profileId, int taxYearStart) {
        ResponseEntity<String> created = call(HttpMethod.POST,
                TAX + "/profiles/" + profileId + "/workspaces/" + taxYearStart + "/drafts", "USER", "{\"label\": \"Mine\"}",
                null);
        assertThat(created.getStatusCode().value()).as(created.getBody()).isEqualTo(200);
        return JSON.readTree(created.getBody()).get("id").asString();
    }

    private JsonNode view(String draftId) {
        ResponseEntity<String> view = call(HttpMethod.GET, TAX + "/drafts/" + draftId, "USER", null, null);
        assertThat(view.getStatusCode().value()).as(view.getBody()).isEqualTo(200);
        return JSON.readTree(view.getBody());
    }

    private void patch(String draftId) {
        ResponseEntity<String> patched = call(HttpMethod.PATCH, TAX + "/drafts/" + draftId, "USER", ENTRIES, "\"rev-0\"");
        assertThat(patched.getStatusCode().value()).as(patched.getBody()).isEqualTo(200);
    }

    private CorporateActionEntity split(String ratio, LocalDate recordDate) {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("INFY");
        split.setStockName("INFY");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(recordDate);
        split.setExDate(recordDate);
        split.setRatio(ratio);
        split.setPriority(1);
        return corporateActionRepository.save(split);
    }

    private void trade(String side, double quantity, double price, String date) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("segment", "DELIVERY");
        body.put("accountHolderId", ownHolderId(EMAIL));
        body.put("transactionType", side);
        body.put("price", price);
        body.put("quantity", quantity);
        body.put("transactionDate", date);
        ResponseEntity<String> traded = call(HttpMethod.POST, TRADE, "USER", body, null);
        assertThat(traded.getStatusCode().value()).as(traded.getBody()).isEqualTo(200);
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String role, Object body, String ifMatch) {
        RestTemplate client = new RestTemplate(new JdkClientHttpRequestFactory());
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(EMAIL, role));
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            headers.set(HttpHeaders.IF_MATCH, ifMatch);
        }
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + path), method,
                new HttpEntity<>(body, headers), String.class);
    }
}
