package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.charges.service.ChargeSeederService;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import com.thiru.wealthlens.tax.planning.workspace.FilingDraftRepository;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Sales tried on a TY 2026-27 draft of a person with a salary of 24,00,000, on the shipped rate cards and rules, all on 31 December 2026. */
abstract class AbstractTriedSaleIntegrationTest extends AbstractIntegrationTest {

    /** The day every sale here is tried on. */
    @TestConfiguration
    static class FixedDay {

        @Bean
        @Primary
        Clock fixedDay() {
            return Clock.fixed(Instant.parse("2026-12-31T06:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    protected static final String OWNER = "sale-trier@example.com";
    protected static final LocalDate TODAY = LocalDate.of(2026, 12, 31);
    protected static final LocalDate BOUGHT = LocalDate.of(2026, 2, 2);
    protected static final String SHARE = "TRIED";
    protected static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private PortfolioService portfolioService;

    @Autowired
    private ChargeSeederService chargeSeederService;

    @Autowired
    private TaxpayerProfileRepository taxpayerProfileRepository;

    @Autowired
    private FilingDraftRepository filingDraftRepository;

    @BeforeEach
    void seedTheCards() {
        haveAccounts(OWNER);
        chargeSeederService.seed("sale-what-if");
        registerIsins(SHARE);
    }

    protected ResponseEntity<String> call(HttpMethod method, String caller, String path, String body, String ifMatch) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller));
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            headers.set(HttpHeaders.IF_MATCH, ifMatch);
        }
        return exchange(URI.create(serverUrl + "/api/v1/me/tax" + path), method, new HttpEntity<>(body, headers), String.class);
    }

    protected String draft(boolean takesTrades) {
        call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "accountHolderId": %s}""".formatted(takesTrades ? "\"" + ownHolderId(OWNER) + "\"" : "null"), null);
        call(HttpMethod.POST, OWNER, "/profiles/" + taxpayerProfileRepository.findAll().getFirst().getId() + "/workspaces/2026/drafts",
                "{\"label\": \"Mine\"}", null);
        String draftId = filingDraftRepository.findAll().getFirst().getId();
        patch(draftId, "\"rev-0\"", """
                [{"op": "add", "path": "/entered/employments/-", "value": {
                  "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 2400000}}],
                  "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
                  "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
                 {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"},
                 {"op": "replace", "path": "/filing/taxAtSource", "value": {"amountInRupees": 292500}}]""");
        return draftId;
    }

    protected void patch(String draftId, String ifMatch, String body) {
        ResponseEntity<String> saved = call(HttpMethod.PATCH, OWNER, "/drafts/" + draftId, body, ifMatch);
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
    }

    protected String trade(String code, TransactionType type, double quantity, double price, LocalDate on) {
        return tradeFor(ownHolderId(OWNER), code, type, quantity, price, on);
    }

    protected String tradeFor(String holder, String code, TransactionType type, double quantity, double price, LocalDate on) {
        AssetRequest request = new AssetRequest();
        request.setStockCode(code);
        request.setStockName(code);
        request.setExchangeName("NSE");
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAssetType(AssetType.EQUITY);
        request.setTransactionType(type);
        request.setQuantity(quantity);
        request.setPrice(price);
        request.setTransactionDate(on);
        request.setAccountHolderId(holder);
        return portfolioService.addTransactionV2(UserMail.from(OWNER), request);
    }

    protected static void assertRupees(JsonNode view, String pointer, String expected) {
        assertThat(view.at(pointer + "/amountInRupees").decimalValue()).as(pointer).isEqualByComparingTo(new BigDecimal(expected));
    }

    protected static JsonNode refused(ResponseEntity<String> answered) {
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        return JSON.readTree(answered.getBody());
    }

    /** Every table's rows but the log of requests themselves, so a try that leaves anything behind anywhere is seen. */
    protected Map<String, String> stored() {
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        Map<String, String> sums = new TreeMap<>();
        jdbc.queryForList("SELECT table_schema || '.' || table_name FROM information_schema.tables"
                + " WHERE table_schema IN ('identity', 'portfolio', 'tax') AND table_type = 'BASE TABLE'"
                + " AND table_name <> 'privacy_processing_log'", String.class)
                .forEach(table -> sums.put(table, jdbc.queryForObject("SELECT count(*) || ':' || coalesce(md5(string_agg(t::text, '|'"
                        + " ORDER BY t::text)), '') FROM " + table + " t", String.class)));
        return sums;
    }

    protected static Map<String, Object> saleFor(String draft) {
        return Map.of("draftId", draft, "sale", Map.of("stockCode", SHARE, "brokerName", "ZERODHA", "exchangeName", "NSE",
                "quantity", 1000, "price", new BigDecimal("1263.20")));
    }

    protected JsonNode compareSales(String first, String second) {
        ResponseEntity<String> result = call(HttpMethod.POST, OWNER, "/families/plan", JSON.writeValueAsString(Map.of(
                "drafts", List.of(first, second), "everyAdultAgrees", true,
                "sales", List.of(saleFor(first), saleFor(second)))), null);
        assertThat(result.getStatusCode()).as(result.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(result.getBody()).get("sales");
    }
}
