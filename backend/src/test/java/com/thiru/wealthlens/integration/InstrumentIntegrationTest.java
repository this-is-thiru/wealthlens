package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.dto.BondFacts;
import com.thiru.wealthlens.portfolio.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentConfirmationRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentConfirmationRequest.Identifier;
import com.thiru.wealthlens.portfolio.dto.InstrumentProposals;
import com.thiru.wealthlens.portfolio.dto.InstrumentProposals.Unsettled;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.repository.InstrumentRepository;
import com.thiru.wealthlens.portfolio.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.service.InstrumentConfirmationService;
import com.thiru.wealthlens.portfolio.service.InstrumentProposalService;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import io.restassured.RestAssured;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The instruments over the real routes and database (W-650b, D-1631): a code enters unconfirmed and the owner says what it is. */
class InstrumentIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "instruments-admin@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private InstrumentAliasService instrumentAliasService;

    @Autowired
    private InstrumentConfirmationService instrumentConfirmationService;

    @Autowired
    private InstrumentProposalService instrumentProposalService;

    @Autowired
    private InstrumentRepository instrumentRepository;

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

    private static InstrumentConfirmationRequest confirmation(String stockCode, String name, InstrumentKind kind, Identifier... identifiers) {
        return new InstrumentConfirmationRequest(stockCode, name, kind, null, List.of(identifiers), null, null);
    }

    @Test
    void confirm_whenTheKindIsAReit_storesItAsEquityAndConfirmed() {
        // Given
        registerIsins("ACME");

        // When
        ResponseEntity<String> confirmed = call(HttpMethod.POST, "/confirmations", "SUPER_USER", """
                {"instruments": [{"stockCode": "ACME", "name": "Acme Office Trust", "kind": "REIT",
                  "identifiers": [{"kind": "NSE_SYMBOL", "value": "ACMEREIT"}, {"kind": "BSE_NUMBER", "value": "500001"}]}]}""");

        // Then
        assertThat(confirmed.getStatusCode()).as(confirmed.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode acme = JSON.readTree(confirmed.getBody()).get(0);
        assertThat(acme.get("name").asString()).isEqualTo("Acme Office Trust");
        assertThat(acme.get("assetType").asString()).isEqualTo("EQUITY");
        assertThat(acme.get("kind").asString()).isEqualTo("REIT");
        assertThat(acme.get("confirmedAt").isNull()).isFalse();
        assertThat(acme.get("aliases")).extracting(alias -> alias.get("value").asString())
                .containsExactlyInAnyOrder(isinFor("ACME"), "ACMEREIT", "500001");
    }

    @Test
    void confirm_whenTheCallerIsNotTheOwner_isForbidden() {
        // When / Then
        assertThat(call(HttpMethod.POST, "/confirmations", "USER", """
                {"instruments": [{"stockCode": "ACME", "name": "Acme", "kind": "REIT", "identifiers": []}]}""").getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void confirm_whenOneOfTwoIsOfAnotherAssetTypeThanItsTrades_confirmsNeither() {
        // Given — trades of ACME are kept as EQUITY
        new JdbcTemplate(postgresDataSource).update(
                "INSERT INTO portfolio.instruments (stock_code, asset_type) VALUES ('ACME', 'EQUITY'), ('OTHER', 'EQUITY')");

        // When / Then
        assertThatThrownBy(() -> instrumentConfirmationService.confirm(List.of(confirmation("OTHER", "Other", InstrumentKind.COMPANY_SHARE),
                confirmation("ACME", "Acme", InstrumentKind.MUTUAL_FUND)))).isInstanceOf(BadRequestException.class)
                .hasMessage("ACME's trades are recorded as EQUITY, but a MUTUAL_FUND is MUTUAL_FUND; correct the trades first."
                        + " Nothing was confirmed");
        assertThat(instrumentRepository.findAll()).allSatisfy(instrument -> assertThat(instrument.getConfirmedAt()).isNull());
    }

    @Test
    void confirm_whenTheCodeIsNew_entersItWithItsIsinAndRefusesItWithout() {
        // When / Then
        assertThatThrownBy(() -> instrumentConfirmationService.confirm(List.of(confirmation("ACME", "Acme", InstrumentKind.BOND))))
                .isInstanceOf(BadRequestException.class).hasMessage("ACME is not on file, so it needs its ISIN; nothing was confirmed");
        assertThat(instrumentConfirmationService.confirm(List.of(confirmation("ACME", "Acme", InstrumentKind.BOND,
                new Identifier(InstrumentAliasKind.ISIN, null, isinFor("ACME"), null, null))))).singleElement()
                .satisfies(acme -> assertThat(acme.kind()).isEqualTo(InstrumentKind.BOND));
    }

    /** A bond's facts are the instrument's (W-650f): stated once, kept by a later confirmation that leaves them out, corrected by one that does not. */
    @Test
    void confirm_whenABondsFactsAreStated_keepsThemUntilStatedAgain() {
        // Given
        registerIsins("NCD");

        // When
        call(HttpMethod.POST, "/confirmations", "SUPER_USER", bond("\"bondFacts\": {\"listed\": true, \"marketLinked\": false}, \"maturesOn\": \"2032-02-28\""));
        JsonNode left = JSON.readTree(call(HttpMethod.POST, "/confirmations", "SUPER_USER", bond("\"category\": null")).getBody()).get(0);
        JsonNode corrected = JSON.readTree(call(HttpMethod.POST, "/confirmations", "SUPER_USER", bond("\"maturesOn\": \"2032-02-21\"")).getBody())
                .get(0);

        // Then
        assertThat(left.at("/bondFacts/listed").asBoolean()).isTrue();
        assertThat(left.at("/bondFacts/marketLinked").asBoolean()).isFalse();
        assertThat(left.get("maturesOn").asString()).isEqualTo("2032-02-28");
        assertThat(corrected.at("/bondFacts/listed").asBoolean()).isTrue();
        assertThat(corrected.get("maturesOn").asString()).isEqualTo("2032-02-21");
    }

    @Test
    void confirm_whenABondWasReallyAGoldBond_dropsTheListingAndKeepsTheDay() {
        // Given
        registerIsins("NCD");
        instrumentConfirmationService.confirm(List.of(new InstrumentConfirmationRequest("NCD", "Acme", InstrumentKind.BOND, null, List.of(),
                new BondFacts(true, false), LocalDate.of(2032, 2, 28))));
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET asset_type = NULL, kind = NULL, confirmed_at = NULL");

        // When / Then
        assertThat(instrumentConfirmationService.confirm(List.of(confirmation("NCD", "Acme", InstrumentKind.GOLD_BOND)))).singleElement()
                .satisfies(gold -> assertThat(gold.bondFacts() + "|" + gold.maturesOn()).isEqualTo("null|2032-02-28"));
    }

    private static String bond(String facts) {
        return "{\"instruments\": [{\"stockCode\": \"NCD\", \"name\": \"Acme NCD\", \"kind\": \"BOND\", \"identifiers\": [], " + facts + "}]}";
    }

    @Test
    void confirm_whenABondsFactsAreGivenForAShareOrOneIsMissing_refuses() {
        // Given
        registerIsins("ACME", "NCD");

        // When / Then
        assertThatThrownBy(() -> instrumentConfirmationService.confirm(List.of(new InstrumentConfirmationRequest("ACME", "Acme",
                InstrumentKind.COMPANY_SHARE, null, List.of(), null, LocalDate.of(2032, 2, 28))))).isInstanceOf(BadRequestException.class)
                .hasMessage("ACME is a COMPANY_SHARE, which has no bond's facts; nothing was confirmed");
        assertThatThrownBy(() -> instrumentConfirmationService.confirm(List.of(new InstrumentConfirmationRequest("ACME", "Acme",
                InstrumentKind.GOLD_BOND, null, List.of(), new BondFacts(true, false), null)))).isInstanceOf(BadRequestException.class);
        assertThat(instrumentRepository.findAll()).allSatisfy(instrument -> assertThat(instrument.getConfirmedAt()).isNull());
    }

    /** ACME's ISIN changed on 2024-06-01: the old one's last day and the new one's first are stated in one confirmation (W-521). */
    @Test
    void confirm_whenAnIsinChanged_datesTheOneOnFileAndAddsTheNext() {
        // Given
        registerIsins("ACME");
        Identifier closed = new Identifier(InstrumentAliasKind.ISIN, null, isinFor("ACME"), null, LocalDate.of(2024, 5, 31));
        Identifier next = new Identifier(InstrumentAliasKind.ISIN, null, isinFor("ACMENEW"), LocalDate.of(2024, 6, 1), null);
        Identifier undated = new Identifier(InstrumentAliasKind.ISIN, null, isinFor("ACME"), null, null);

        // When — the second, naming the old ISIN with no days, leaves its days
        instrumentConfirmationService.confirm(List.of(confirmation("ACME", "Acme", InstrumentKind.COMPANY_SHARE, closed, next)));
        instrumentConfirmationService.confirm(List.of(confirmation("ACME", "Acme", InstrumentKind.COMPANY_SHARE, undated)));

        // Then
        assertThat(instrumentAliasService.isinOn("ACME", LocalDate.of(2024, 5, 31))).contains(isinFor("ACME"));
        assertThat(instrumentAliasService.isinOn("ACME", LocalDate.of(2024, 6, 1))).contains(isinFor("ACMENEW"));
        assertThatThrownBy(() -> instrumentConfirmationService.confirm(List.of(confirmation("ACME", "Acme", InstrumentKind.COMPANY_SHARE,
                new Identifier(InstrumentAliasKind.ISIN, null, isinFor("ACME"), null, LocalDate.of(2024, 6, 1))))))
                .isInstanceOf(BadRequestException.class).hasMessageContaining(isinFor("ACME")).hasMessageContaining(isinFor("ACMENEW"));
    }

    @Test
    void confirm_whenACodeIsListedTwice_refuses() {
        // Given
        registerIsins("ACME");
        InstrumentConfirmationRequest once = confirmation("ACME", "Acme", InstrumentKind.BOND);

        // When / Then
        assertThatThrownBy(() -> instrumentConfirmationService.confirm(List.of(once, once))).isInstanceOf(BadRequestException.class)
                .hasMessage("A stock code is listed twice; nothing was confirmed");
    }

    /**
     * By hand: SHARE is on NSE's and BSE's lists, so it is a company's share with NSE's name, symbol and BSE's number; SILVER is an
     * exchange-traded fund to both NSE and AMFI, with AMFI's name and NSE's category; FUND is AMFI's alone; ONLYBSE has no kind there, but a
     * gold bond's type gave GBOND its own; CLASH trades as a fund; GONE is in no list; a held trade's ISIN is NEW to NSE, another's nowhere.
     */
    @Test
    void propose_whenTheListsNameInstrumentsOnFile_answersWhatToConfirmAndASecondRunAnswersNothing() {
        // Given
        registerIsins("SHARE", "SILVER", "FUND", "ONLYBSE", "GBOND", "CLASH", "GONE");
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        jdbc.update("UPDATE portfolio.instruments SET name = 'My gold bond', asset_type = 'GOLD_BOND', kind = 'GOLD_BOND' WHERE stock_code = 'GBOND'");
        jdbc.update("UPDATE portfolio.instruments SET asset_type = 'MUTUAL_FUND' WHERE stock_code = 'CLASH'");
        held(jdbc, "p1", isinFor("NEWCO"));
        held(jdbc, "p2", isinFor("NOWHERE"));
        List<MultipartFile> lists = List.of(
                list("SYMBOL,NAME OF COMPANY, SERIES, ISIN NUMBER\nSHR,Share Limited,EQ,%s\nCLS,Clash Limited,EQ,%s\nNEW,New Limited,EQ,%s\n", "SHARE", "CLASH",
                        "NEWCO"),
                list("Symbol,SecurityName,ISINNumber,ETF Underlying\nSLV,ACMESLV,%s,COMMODITY\n", "SILVER"),
                list("Src,FinInstrmId,ISIN,FinInstrmNm\nBSE,500001,%s,SHARE LTD\nBSE,500002,%s,ONLY\nBSE,800001,%s,SOVEREIGN GO\n", "SHARE",
                        "ONLYBSE", "GBOND"),
                list("Scheme Code;ISIN Div Payout/ ISIN Growth;ISIN Div Reinvestment;Scheme Name;Plan;Option\n"
                        + "Open Ended Schemes(Other Scheme - Other  ETFs)\n1;%s;-;Acme Silver ETF;;\n"
                        + "Open Ended Schemes(Index Funds - Equity Funds)\n2;%s;-;Acme Index Fund;Direct Plan;Growth\n", "SILVER", "FUND"));

        // When
        InstrumentProposals first = instrumentProposalService.propose(lists);

        // Then
        assertThat(first.proposals()).containsExactly(
                new InstrumentConfirmationRequest("FUND", "Acme Index Fund - Direct Plan - Growth", InstrumentKind.MUTUAL_FUND,
                        "Index Funds - Equity Funds", List.of(), null, null),
                new InstrumentConfirmationRequest("GBOND", "My gold bond", InstrumentKind.GOLD_BOND, null, List.of(bse("800001")), null, null),
                new InstrumentConfirmationRequest("SHARE", "Share Limited", InstrumentKind.COMPANY_SHARE, null, List.of(nse("SHR"), bse("500001")), null, null),
                new InstrumentConfirmationRequest("SILVER", "Acme Silver ETF", InstrumentKind.EXCHANGE_TRADED_FUND, "COMMODITY", List.of(nse("SLV")), null, null),
                new InstrumentConfirmationRequest("NEW", "New Limited", InstrumentKind.COMPANY_SHARE, null,
                        List.of(new Identifier(InstrumentAliasKind.ISIN, null, isinFor("NEWCO"), null, null), nse("NEW")), null, null));
        assertThat(first.unsettled()).containsExactly(
                new Unsettled("CLASH", "Its trades are recorded as MUTUAL_FUND, but the lists say COMPANY_SHARE"),
                new Unsettled("GONE", "None of its ISINs is in the lists sent"),
                new Unsettled("ONLYBSE", "Only a list that does not say its kind names it"),
                new Unsettled(isinFor("NOWHERE"), "A held trade names this ISIN, and neither NSE's nor AMFI's lists sent do"));

        // When — the owner confirms them all, and sends the lists again
        instrumentConfirmationService.confirm(first.proposals());
        InstrumentProposals second = instrumentProposalService.propose(lists);

        // Then
        assertThat(second.proposals()).isEmpty();
        assertThat(second.unchanged()).isEqualTo(5);
    }

    /** A trade held since its ISIN is not on file. */
    private static void held(JdbcTemplate jdbc, String id, String isin) {
        jdbc.update("INSERT INTO portfolio.pending_trades (id, email, status, reason_code, reason, source, trade_flow, stock_code, instrument_kind,"
                + " broker_name, account_holder_id, transaction_type, quantity, price, transaction_date) VALUES (?, 'e', 'PENDING',"
                + " 'WAITING_BEHIND', 'r', 'BROKER_IMPORT', 'V2', ?, 'ISIN', 'ZERODHA', 'h', 'BUY', 1, 1, DATE '2025-05-02')", id, isin);
    }

    private static MultipartFile list(String text, String... stockCodes) {
        Object[] isins = Arrays.stream(stockCodes).map(AbstractIntegrationTest::isinFor).toArray();
        return new MockMultipartFile("files", "list.csv", "text/csv", text.formatted(isins).getBytes(StandardCharsets.UTF_8));
    }

    private static Identifier nse(String symbol) {
        return new Identifier(InstrumentAliasKind.NSE_SYMBOL, null, symbol, null, null);
    }

    private static Identifier bse(String number) {
        return new Identifier(InstrumentAliasKind.BSE_NUMBER, null, number, null, null);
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
     * V78's, over the three tables it then drops: NCD's facts and day are its own; LATER is a trust registered since V75.
     */
    @Test
    void fills_whenRecordsNameCodes_takeTheMostUsedTypeTheLatestNameAndTheRegisteredFacts() throws IOException {
        // Given
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        jdbc.execute("CREATE TABLE portfolio.instrument_bond_facts (stock_code TEXT, listed BOOLEAN, market_linked BOOLEAN);"
                + " CREATE TABLE portfolio.instrument_maturities (stock_code TEXT, matures_on DATE);"
                + " CREATE TABLE portfolio.instrument_business_trusts (stock_code TEXT, kind TEXT);"
                + " INSERT INTO portfolio.instrument_bond_facts VALUES ('NCD', TRUE, FALSE);"
                + " INSERT INTO portfolio.instrument_maturities VALUES ('NCD', DATE '2032-02-28');"
                + " INSERT INTO portfolio.instrument_business_trusts VALUES ('TRUST', 'REIT')");
        trade(jdbc, "t1", "ACME", "Acme Old", "EQUITY", "2023-01-02");
        trade(jdbc, "t2", "ACME", "Acme New", "EQUITY", "2025-01-02");
        trade(jdbc, "t3", "ACME", "Acme Fund", "MUTUAL_FUND", "2024-01-02");
        trade(jdbc, "t4", "FUND", "A Fund", "MUTUAL_FUND", "2024-01-02");
        trade(jdbc, "t5", "TRUST", "A Trust", "EQUITY", "2024-01-02");
        jdbc.update("INSERT INTO portfolio.instrument_valuations (id, stock_code, valued_on, basis) VALUES ('v1', 'ONLYISIN',"
                + " DATE '2018-01-31', 'NOT_LISTED')");
        jdbc.update("INSERT INTO portfolio.trade_outcomes (id, email, account_holder_id, stock_code, asset_type, sell_date)"
                + " VALUES ('o1', 'e', 'h', 'a plot', 'LAND_OR_BUILDING', DATE '2024-01-02')");
        String script = new ClassPathResource("db/migration/portfolio/V75__instruments.sql").getContentAsString(StandardCharsets.UTF_8);

        // When
        jdbc.execute(script.substring(script.indexOf("WITH records AS"), script.indexOf("-- An identifier names an instrument")));
        jdbc.update("INSERT INTO portfolio.instrument_business_trusts VALUES ('LATER', 'INVIT')");
        String facts = new ClassPathResource("db/migration/portfolio/V78__instrument_facts.sql").getContentAsString(StandardCharsets.UTF_8);
        jdbc.execute(facts.substring(facts.indexOf("INSERT INTO portfolio.instruments")));

        // Then
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT stock_code, name, asset_type, kind, confirmed_at, listed, market_linked, matures_on FROM portfolio.instruments ORDER BY stock_code");
        assertThat(rows).extracting(row -> row.get("stock_code") + "|" + row.get("name") + "|" + row.get("asset_type") + "|" + row.get("kind")
                + "|" + row.get("confirmed_at")).containsExactly("ACME|Acme New|EQUITY|null|null", "FUND|A Fund|MUTUAL_FUND|MUTUAL_FUND|null",
                        "LATER|null|EQUITY|INVIT|null", "NCD|null|null|null|null",
                        "ONLYISIN|null|null|null|null", "TRUST|A Trust|EQUITY|REIT|null");
        assertThat(rows).filteredOn(row -> row.get("stock_code").equals("NCD")).singleElement().satisfies(ncd -> assertThat(
                ncd.get("listed") + "|" + ncd.get("market_linked") + "|" + ncd.get("matures_on")).isEqualTo("true|false|2032-02-28"));
    }

    private static void trade(JdbcTemplate jdbc, String id, String stockCode, String name, String assetType, String date) {
        jdbc.update("INSERT INTO portfolio.transactions (id, email, account_holder_id, stock_code, stock_name, asset_type, isin,"
                + " transaction_date) VALUES (?, 'e', 'h', ?, ?, ?, ?, ?::date)", id, stockCode, name, assetType, isinFor(stockCode), date);
    }
}
