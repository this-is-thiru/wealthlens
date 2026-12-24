package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentConfirmationRequest;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.service.InstrumentService;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import io.restassured.RestAssured;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The instruments over the real routes and database (W-650b, D-1631): a code enters unconfirmed and the owner says what it is. */
class InstrumentIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "instruments-admin@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private InstrumentAliasService instrumentAliasService;

    @Autowired
    private InstrumentService instrumentService;

    private ResponseEntity<String> call(HttpMethod method, String path, String role, String body) {
        RestTemplate client = new RestTemplate();
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(ADMIN, role));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + "/api/v1/admin/portfolio/instruments" + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    @Test
    void instruments_whenAnIsinIsRegistered_listTheCodeUnconfirmedWithItsIdentifiers() {
        // Given
        registerIsins("ACME");
        instrumentAliasService.register(List.of(new InstrumentAliasRequest(InstrumentAliasKind.SCRIP_CODE, BrokerName.UPSTOX, "500001",
                "ACME", null, null)));

        // When
        JsonNode page = JSON.readTree(call(HttpMethod.GET, "", "SUPER_USER", null).getBody());

        // Then
        assertThat(page.get("content")).hasSize(1);
        JsonNode acme = page.at("/content/0");
        assertThat(acme.get("stockCode").asString()).isEqualTo("ACME");
        assertThat(acme.get("assetType").isNull()).isTrue();
        assertThat(acme.get("confirmedAt").isNull()).isTrue();
        assertThat(acme.get("aliases")).extracting(alias -> alias.get("value").asString())
                .containsExactlyInAnyOrder(isinFor("ACME"), "500001");
    }

    @Test
    void confirm_whenTheKindIsAReit_storesItAsEquityAndConfirmed() {
        // Given
        registerIsins("ACME");

        // When
        ResponseEntity<String> confirmed = call(HttpMethod.PUT, "/ACME/confirmation", "SUPER_USER", """
                {"name": "Acme Office Trust", "kind": "REIT"}""");

        // Then
        assertThat(confirmed.getStatusCode()).as(confirmed.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode acme = JSON.readTree(confirmed.getBody());
        assertThat(acme.get("name").asString()).isEqualTo("Acme Office Trust");
        assertThat(acme.get("assetType").asString()).isEqualTo("EQUITY");
        assertThat(acme.get("kind").asString()).isEqualTo("REIT");
        assertThat(acme.get("confirmedAt").isNull()).isFalse();
    }

    @Test
    void confirm_whenTheCallerIsNotTheOwner_isForbidden() {
        // Given
        registerIsins("ACME");

        // When / Then
        assertThat(call(HttpMethod.PUT, "/ACME/confirmation", "USER", """
                {"name": "Acme", "kind": "REIT"}""").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void confirm_whenTheKindIsOfAnotherAssetTypeThanItsTrades_refusesNamingBoth() {
        // Given — trades of it are kept as EQUITY
        new JdbcTemplate(postgresDataSource).update("INSERT INTO portfolio.instruments (stock_code, asset_type) VALUES ('ACME', 'EQUITY')");

        // When / Then
        assertThatThrownBy(() -> instrumentService.confirm("ACME", new InstrumentConfirmationRequest("Acme", InstrumentKind.MUTUAL_FUND)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("ACME's trades are recorded as EQUITY, but a MUTUAL_FUND is MUTUAL_FUND; correct the trades first");
    }

    @Test
    void confirm_whenTheCodeIsNotOnFile_refuses() {
        // When / Then
        assertThatThrownBy(() -> instrumentService.confirm("NOWHERE", new InstrumentConfirmationRequest("Nowhere", InstrumentKind.BOND)))
                .isInstanceOf(BadRequestException.class).hasMessageStartingWith("NOWHERE is not an instrument on file");
    }

    @Test
    void instrumentsTable_whenAnIdentifierNamesNoInstrumentOrAKindIsOfAnotherType_refusesTheRow() {
        // Given
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);

        // When / Then
        assertThatThrownBy(() -> jdbc.update("INSERT INTO portfolio.instrument_aliases (id, kind, value, stock_code)"
                + " VALUES ('a1', 'ISIN', 'INE000A01011', 'NOWHERE')")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO portfolio.instruments (stock_code, asset_type, kind)"
                + " VALUES ('ACME', 'MUTUAL_FUND', 'REIT')")).isInstanceOf(DataIntegrityViolationException.class);
    }

    /**
     * V75's fill, by hand: ACME has two EQUITY trades and one MUTUAL_FUND, so EQUITY, named as its latest trade names it, its kind left to
     * the owner; FUND's type settles its kind; TRUST is a registered REIT; ONLYISIN has no record, so nothing but its code; land is none.
     */
    @Test
    void v75Fill_whenRecordsNameCodes_takesTheMostUsedTypeAndTheLatestName() throws IOException {
        // Given
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        trade(jdbc, "t1", "ACME", "Acme Old", "EQUITY", "2023-01-02");
        trade(jdbc, "t2", "ACME", "Acme New", "EQUITY", "2025-01-02");
        trade(jdbc, "t3", "ACME", "Acme Fund", "MUTUAL_FUND", "2024-01-02");
        trade(jdbc, "t4", "FUND", "A Fund", "MUTUAL_FUND", "2024-01-02");
        trade(jdbc, "t5", "TRUST", "A Trust", "EQUITY", "2024-01-02");
        jdbc.update("INSERT INTO portfolio.instrument_business_trusts (id, stock_code, kind) VALUES ('b1', 'TRUST', 'REIT')");
        jdbc.update("INSERT INTO portfolio.instrument_valuations (id, stock_code, valued_on, basis) VALUES ('v1', 'ONLYISIN',"
                + " DATE '2018-01-31', 'NOT_LISTED')");
        jdbc.update("INSERT INTO portfolio.trade_outcomes (id, email, account_holder_id, stock_code, asset_type, sell_date)"
                + " VALUES ('o1', 'e', 'h', 'a plot', 'LAND_OR_BUILDING', DATE '2024-01-02')");
        String script = new ClassPathResource("db/migration/portfolio/V75__instruments.sql").getContentAsString(StandardCharsets.UTF_8);

        // When
        jdbc.execute(script.substring(script.indexOf("WITH records AS"), script.indexOf("-- An identifier names an instrument")));

        // Then
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT stock_code, name, asset_type, kind, confirmed_at FROM portfolio.instruments ORDER BY stock_code");
        assertThat(rows).extracting(row -> row.get("stock_code") + "|" + row.get("name") + "|" + row.get("asset_type") + "|" + row.get("kind")
                + "|" + row.get("confirmed_at")).containsExactly("ACME|Acme New|EQUITY|null|null", "FUND|A Fund|MUTUAL_FUND|MUTUAL_FUND|null",
                        "ONLYISIN|null|null|null|null", "TRUST|A Trust|EQUITY|REIT|null");
    }

    private static void trade(JdbcTemplate jdbc, String id, String stockCode, String name, String assetType, String date) {
        jdbc.update("INSERT INTO portfolio.transactions (id, email, account_holder_id, stock_code, stock_name, asset_type, isin,"
                + " transaction_date) VALUES (?, 'e', 'h', ?, ?, ?, ?, ?::date)", id, stockCode, name, assetType, isinFor(stockCode), date);
    }
}
