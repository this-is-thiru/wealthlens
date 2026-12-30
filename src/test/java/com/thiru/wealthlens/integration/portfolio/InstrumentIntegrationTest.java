package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.instrument.dto.BondFacts;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationRequest.Identifier;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentProposals;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentProposals.OnFile;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentProposals.Unsettled;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.UnsettledReason;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentRepository;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentConfirmationService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentProposalService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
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

    @Autowired
    private InstrumentService instrumentService;

    private ResponseEntity<String> call(HttpMethod method, String path, String role, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(ADMIN, role));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(URI.create(serverUrl + "/api/v1/admin/portfolio/instruments" + path), method,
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
        assertThat(acme.get("kind").asString()).isEqualTo("COMPANY_SHARE");
        assertThat(acme.get("underlying").asString()).isEqualTo("SHARES");
        assertThat(acme.get("confirmedAt").isNull()).isTrue();
        assertThat(acme.get("aliases")).extracting(alias -> alias.get("value").asString())
                .containsExactlyInAnyOrder(isinFor("ACME"), "500001");
    }

    /** BETA and ZED still to be confirmed, ALPHA confirmed, and a deposit, which has no kind to confirm. */
    private JsonNode listed(String query) {
        registerIsins("ZED");
        new JdbcTemplate(postgresDataSource).update("INSERT INTO portfolio.instruments (stock_code, name, asset_type, kind, confirmed_at)"
                + " VALUES ('ALPHA', 'Alpha Power', 'EQUITY', 'COMPANY_SHARE', TIMESTAMP '2026-01-01 00:00:00'),"
                + " ('BETA', 'Beta Power', 'EQUITY', 'COMPANY_SHARE', NULL), ('A-DEPOSIT', NULL, 'FD', NULL, NULL)");
        return JSON.readTree(call(HttpMethod.GET, query, "SUPER_USER", null).getBody());
    }

    private static List<String> codesOf(JsonNode page) {
        return page.get("content").valueStream().map(instrument -> instrument.get("stockCode").asString()).toList();
    }

    @Test
    void instruments_whenSomeAreUnconfirmed_listsThoseFirst() {
        // When / Then
        assertThat(codesOf(listed(""))).containsExactly("BETA", "ZED", "A-DEPOSIT", "ALPHA");
    }

    @Test
    void instruments_whenOnlyTheUnconfirmedAreAsked_countsThemWithoutTheDeposit() {
        // When
        JsonNode page = listed("?unconfirmedOnly=true&size=1");

        // Then
        assertThat(codesOf(page)).containsExactly("BETA");
        assertThat(page.at("/page/totalElements").asInt()).isEqualTo(2);
    }

    @Test
    void instruments_whenPartOfANameIsSearched_findsItWhateverItsCase() {
        // When / Then
        assertThat(codesOf(listed("?search=%20pOWER%20"))).containsExactly("BETA", "ALPHA");
    }

    @Test
    void instruments_whenAnIdentifierIsSearched_findsTheInstrumentItNames() {
        // When / Then
        assertThat(codesOf(listed("?search=" + isinFor("ZED").toLowerCase(Locale.ROOT)))).containsExactly("ZED");
    }

    private ResponseEntity<String> choices(String search) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken("picks-a-stock@example.com", "USER"));
        return exchange(URI.create(serverUrl + "/api/v1/me/portfolio/instruments?search=" + search), HttpMethod.GET,
                new HttpEntity<>(headers), String.class);
    }

    @Test
    void choices_whenAUserSearchesByName_givesTheCodeKindAndIsinOfThoseWithAnIsin() {
        // Given — Alpha Power and Beta Power by name, Alpha alone with an ISIN; and a deposit another user typed
        listed("");
        instrumentAliasService.register(List.of(new InstrumentAliasRequest(InstrumentAliasKind.ISIN, null, isinFor("ALPHA"), "ALPHA", null, null),
                new InstrumentAliasRequest(InstrumentAliasKind.SCRIP_CODE, BrokerName.UPSTOX, "500001", "ALPHA", null, null)));

        // When
        JsonNode page = JSON.readTree(choices("%20pOWER").getBody());

        // Then
        assertThat(codesOf(page)).containsExactly("ALPHA");
        JsonNode alpha = page.at("/content/0");
        assertThat(alpha.get("name").asString()).isEqualTo("Alpha Power");
        assertThat(alpha.get("kind").asString()).isEqualTo("COMPANY_SHARE");
        assertThat(alpha.get("isins")).extracting(isin -> isin.get("isin").asString()).containsExactly(isinFor("ALPHA"));
        assertThat(codesOf(JSON.readTree(choices("deposit").getBody()))).isEmpty();
    }

    @Test
    void choices_whenNothingIsSearchedFor_isRefused() {
        // When / Then
        assertThat(choices("%20").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void instruments_whenCodesAreNamed_listsThoseOnFileAndNoOther() {
        // When — "ALPH" is part of a code, and GONE is not on file
        List<String> codes = codesOf(listed("?stockCodes=ALPHA,ZED,ALPH,GONE"));

        // Then
        assertThat(codes).containsExactly("ZED", "ALPHA");
    }

    private static InstrumentConfirmationRequest confirmation(String stockCode, String name, InstrumentKind kind, Identifier... identifiers) {
        return new InstrumentConfirmationRequest(stockCode, name, kind, null, null, List.of(identifiers), null, null);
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

    /** A fund says what it holds (W-784): the list's word where it has one, else the owner's; a share's kind already says it. */
    @Test
    void confirm_whenAFundDoesNotSayWhatItHoldsOrAShareDoes_refuses() {
        // Given — AMFI's heading for a fund of funds does not say what it holds
        registerIsins("ACME");
        registerIsins(AssetType.MUTUAL_FUND, "VAGUE");
        List<InstrumentConfirmationRequest> proposed = instrumentProposalService.propose(List.of(
                list("Scheme Code;ISIN Div Payout/ ISIN Growth;ISIN Div Reinvestment;Scheme Name;Plan;Option\n"
                        + "Open Ended Schemes(Other Scheme - FoF Domestic)\n1;%s;-;Vague Fund;;\n", "VAGUE"))).proposals();
        assertThat(proposed).singleElement().satisfies(fund -> assertThat(fund.underlying()).isNull());

        // When / Then
        assertThatThrownBy(() -> instrumentConfirmationService.confirm(proposed)).isInstanceOf(BadRequestException.class)
                .hasMessage("VAGUE is a MUTUAL_FUND, so say what it holds as underlying. Nothing was confirmed");
        assertThatThrownBy(() -> instrumentConfirmationService.confirm(List.of(holding("ACME", InstrumentKind.COMPANY_SHARE, Underlying.GOLD))))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("ACME is a COMPANY_SHARE, whose kind says what it holds; leave underlying out. Nothing was confirmed");
        assertThat(instrumentConfirmationService.confirm(List.of(holding("VAGUE", InstrumentKind.MUTUAL_FUND, Underlying.MIXED)))).singleElement()
                .satisfies(fund -> assertThat(fund.underlying()).isEqualTo(Underlying.MIXED));
    }

    @Test
    void propose_whenAFundWasConfirmedBeforeItsHoldingWasAsked_proposesIt() {
        // Given
        registerIsins(AssetType.MUTUAL_FUND, "FUND");
        new JdbcTemplate(postgresDataSource).update("UPDATE portfolio.instruments SET name = 'Acme Fund', category = 'Debt Scheme - Gilt Fund',"
                + " confirmed_at = TIMESTAMP '2026-01-01 00:00:00' WHERE stock_code = 'FUND'");

        // When / Then
        assertThat(instrumentProposalService.propose(List.of(list("Scheme Code;ISIN Div Payout/ ISIN Growth;ISIN Div Reinvestment;Scheme Name;"
                + "Plan;Option\nOpen Ended Schemes(Debt Scheme - Gilt Fund)\n1;%s;-;Acme Fund;;\n", "FUND"))).proposals()).containsExactly(
                        new InstrumentConfirmationRequest("FUND", "Acme Fund", InstrumentKind.MUTUAL_FUND, "Debt Scheme - Gilt Fund",
                                Underlying.DEBT, List.of(), null, null));
    }

    private static InstrumentConfirmationRequest holding(String stockCode, InstrumentKind kind, Underlying underlying) {
        return new InstrumentConfirmationRequest(stockCode, stockCode, kind, null, underlying, List.of(), null, null);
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
                "INSERT INTO portfolio.instruments (stock_code, asset_type, kind)"
                        + " VALUES ('ACME', 'EQUITY', 'COMPANY_SHARE'), ('OTHER', 'EQUITY', 'COMPANY_SHARE')");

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
        registerIsins(AssetType.BOND, "NCD");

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
        // W-887: a trade that names another day is told the one on file
        assertThat(RefusalFacts.of(() -> instrumentService.maturityOf("NCD", Optional.of(LocalDate.of(2032, 2, 28))))).isEqualTo(
                new InstrumentRefusal(InstrumentRefusal.Reason.MATURITY_DIFFERS, "NCD", Optional.empty(), Optional.empty(),
                        Optional.of(LocalDate.of(2032, 2, 21))));
    }

    private static String bond(String facts) {
        return "{\"instruments\": [{\"stockCode\": \"NCD\", \"name\": \"Acme NCD\", \"kind\": \"BOND\", \"identifiers\": [], " + facts + "}]}";
    }

    @Test
    void confirm_whenABondsFactsAreGivenForAShareOrOneIsMissing_refuses() {
        // Given
        registerIsins("ACME");

        // When / Then
        assertThatThrownBy(() -> instrumentConfirmationService.confirm(List.of(new InstrumentConfirmationRequest("ACME", "Acme",
                InstrumentKind.COMPANY_SHARE, null, null, List.of(), null, LocalDate.of(2032, 2, 28))))).isInstanceOf(BadRequestException.class)
                .hasMessage("ACME is a COMPANY_SHARE, which has no bond's facts; nothing was confirmed");
        assertThatThrownBy(() -> instrumentConfirmationService.confirm(List.of(new InstrumentConfirmationRequest("ACME", "Acme",
                InstrumentKind.GOLD_BOND, null, null, List.of(), new BondFacts(true, false), null)))).isInstanceOf(BadRequestException.class);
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
     * exchange-traded fund to both NSE and AMFI, with AMFI's name and NSE's category; FUND is AMFI's alone; BSE gives no kind,
     * so ONLYBSE and GBOND keep their own; CLASH trades as a fund; GONE is in no list; a held trade's ISIN is NEW to NSE, another's nowhere.
     */
    @Test
    void propose_whenTheListsNameInstrumentsOnFile_answersWhatToConfirmAndASecondRunAnswersNothing() {
        // Given
        registerIsins("SHARE", "ONLYBSE", "GONE");
        registerIsins(AssetType.MUTUAL_FUND, "FUND", "CLASH");
        registerIsins(AssetType.GOLD_BOND, "GBOND");
        registerIsins("SILVER");
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        jdbc.update("UPDATE portfolio.instruments SET name = 'My gold bond' WHERE stock_code = 'GBOND'");
        jdbc.update("UPDATE portfolio.instruments SET kind = 'EXCHANGE_TRADED_FUND' WHERE stock_code = 'SILVER'");
        held(jdbc, "p1", isinFor("NEWCO"));
        held(jdbc, "p2", isinFor("NOWHERE"));
        List<MultipartFile> lists = List.of(
                list("SYMBOL,NAME OF COMPANY, SERIES, ISIN NUMBER\nSHR,Share Limited,EQ,%s\nCLS,Clash Limited,EQ,%s\nNEW,New Limited,EQ,%s\n", "SHARE", "CLASH",
                        "NEWCO"),
                list("Symbol,SecurityName,ISINNumber,ETF Underlying,Underlying Key\nSLV,ACMESLV,%s,COMMODITY,SILVER\n", "SILVER"),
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
                        "Index Funds - Equity Funds", Underlying.SHARES, List.of(), null, null),
                new InstrumentConfirmationRequest("GBOND", "My gold bond", InstrumentKind.GOLD_BOND, null, null, List.of(bse("800001")), null, null),
                new InstrumentConfirmationRequest("ONLYBSE", "ONLY", InstrumentKind.COMPANY_SHARE, null, null, List.of(bse("500002")), null, null),
                new InstrumentConfirmationRequest("SHARE", "Share Limited", InstrumentKind.COMPANY_SHARE, null, null, List.of(nse("SHR"), bse("500001")), null, null),
                new InstrumentConfirmationRequest("SILVER", "Acme Silver ETF", InstrumentKind.EXCHANGE_TRADED_FUND, "COMMODITY", Underlying.SILVER,
                        List.of(nse("SLV")), null, null),
                new InstrumentConfirmationRequest("NEW", "New Limited", InstrumentKind.COMPANY_SHARE, null, null,
                        List.of(new Identifier(InstrumentAliasKind.ISIN, null, isinFor("NEWCO"), null, null), nse("NEW")), null, null));
        assertThat(first.unsettled()).containsExactly(
                new Unsettled("CLASH", "Its kind is given as each of [COMPANY_SHARE, MUTUAL_FUND]", UnsettledReason.KINDS_DIFFER,
                        List.of(InstrumentKind.COMPANY_SHARE, InstrumentKind.MUTUAL_FUND), Optional.empty()),
                Unsettled.of("GONE", UnsettledReason.NOT_LISTED, "None of its ISINs is in the lists sent"),
                Unsettled.of(isinFor("NOWHERE"), UnsettledReason.HELD_ISIN_NOT_LISTED,
                        "A held trade names this ISIN, and neither NSE's nor AMFI's lists sent do"));

        assertThat(first.onFile()).containsOnlyKeys("FUND", "GBOND", "ONLYBSE", "SHARE", "SILVER")
                .containsEntry("GBOND", new OnFile(Optional.of("My gold bond"), Optional.of(InstrumentKind.GOLD_BOND), Optional.empty(),
                        Optional.of(Underlying.GOLD)))
                .containsEntry("ONLYBSE", new OnFile(Optional.empty(), Optional.of(InstrumentKind.COMPANY_SHARE), Optional.empty(),
                        Optional.of(Underlying.SHARES)));

        // When — the owner confirms them all, and sends the lists again
        instrumentConfirmationService.confirm(first.proposals());
        InstrumentProposals second = instrumentProposalService.propose(lists);

        // Then
        assertThat(second.proposals()).isEmpty();
        assertThat(second.onFile()).isEmpty();
        assertThat(second.unchanged()).isEqualTo(6);
    }

    @Test
    void propose_whenAHeldIsinIsListedUnderACodeOnFile_namesTheStockThatHasIt() {
        // Given — SHARE is on file with an ISIN of its own; NSE gives that code to the held trade's ISIN too
        registerIsins("SHARE");
        held(new JdbcTemplate(postgresDataSource), "p1", isinFor("NEWCO"));

        // When
        InstrumentProposals answer = instrumentProposalService.propose(List.of(
                list("SYMBOL,NAME OF COMPANY, SERIES, ISIN NUMBER\nSHARE,New Limited,EQ,%s\n", "NEWCO")));

        // Then
        assertThat(answer.unsettled()).contains(new Unsettled(isinFor("NEWCO"), "A held trade names this ISIN; the lists call it SHARE, which is on"
                + " file with another", UnsettledReason.STOCK_CODE_TAKEN, List.of(), Optional.of("SHARE")));
        assertThat(answer.proposals()).isEmpty();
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

    /** The database refuses what the services would: a trade of no instrument, or of another type than its instrument's (W-650g). */
    @Test
    void links_whenARecordIsOfNoInstrumentOrOfAnotherType_refuseTheRow() {
        // Given
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);
        putOnFile("ACME", AssetType.EQUITY);

        // When / Then — a property's sale is under its own name, which is no instrument
        assertThatThrownBy(() -> trade(jdbc, "t1", "NOWHERE", "Nowhere", "EQUITY", "2024-01-02")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> trade(jdbc, "t2", "ACME", "Acme", "MUTUAL_FUND", "2024-01-02"))
                .isInstanceOf(DataIntegrityViolationException.class);
        trade(jdbc, "t3", "ACME", "Acme", "EQUITY", "2024-01-02");
        assertThatThrownBy(() -> outcome(jdbc, "o1", "NOWHERE", "EQUITY")).isInstanceOf(DataIntegrityViolationException.class);
        outcome(jdbc, "o2", "a plot", "LAND_OR_BUILDING");
    }

    private static void outcome(JdbcTemplate jdbc, String id, String stockCode, String assetType) {
        jdbc.update("INSERT INTO portfolio.trade_outcomes (id, email, account_holder_id, stock_code, asset_type, sell_date)"
                + " VALUES (?, 'e', 'h', ?, ?, DATE '2024-01-02')", id, stockCode, assetType);
    }

    @Test
    void requireType_whenTheInstrumentIsOfAnotherTypeOrNotOnFile_refusesButTakesADeposit() {
        // Given
        registerIsins("ACME");

        // When
        instrumentService.requireType("ACME", AssetType.EQUITY);
        instrumentService.requireType("MY-DEPOSIT", AssetType.FD);

        // Then
        assertThat(instrumentRepository.findById("ACME").orElseThrow().getAssetType()).isEqualTo(AssetType.EQUITY);
        assertThat(instrumentRepository.findById("MY-DEPOSIT").orElseThrow().getAssetType()).isEqualTo(AssetType.FD);
        assertThatThrownBy(() -> instrumentService.requireType("ACME", AssetType.MUTUAL_FUND)).isInstanceOf(BadRequestException.class)
                .hasMessage("ACME is on file as EQUITY, so it cannot be recorded as MUTUAL_FUND");
        assertThatThrownBy(() -> instrumentService.requireType("NOWHERE", AssetType.EQUITY)).isInstanceOf(BadRequestException.class)
                .hasMessageStartingWith("NOWHERE is not on file");
        assertThat(RefusalFacts.of(() -> instrumentService.requireType("ACME", AssetType.MUTUAL_FUND))).isEqualTo(new InstrumentRefusal(
                InstrumentRefusal.Reason.ASSET_TYPE_DIFFERS, "ACME", Optional.empty(), Optional.of(AssetType.EQUITY), Optional.empty()));
        assertThat(RefusalFacts.of(() -> instrumentService.requireType("NOWHERE", AssetType.EQUITY))).isEqualTo(new InstrumentRefusal(
                InstrumentRefusal.Reason.STOCK_NOT_ON_FILE, "NOWHERE", Optional.empty(), Optional.empty(), Optional.empty()));
    }

    @Test
    void instrumentsTable_whenAnIdentifierNamesNoInstrumentOrTheKindIsMissingOrOfAnotherType_refusesTheRow() {
        // Given
        JdbcTemplate jdbc = new JdbcTemplate(postgresDataSource);

        // When / Then
        assertThatThrownBy(() -> jdbc.update("INSERT INTO portfolio.instrument_aliases (id, kind, value, stock_code)"
                + " VALUES ('a1', 'ISIN', 'INE000A01011', 'NOWHERE')")).isInstanceOf(DataIntegrityViolationException.class);
        for (String wrong : List.of("'MUTUAL_FUND', 'REIT', NULL", "'EQUITY', NULL, NULL", "NULL, NULL, NULL", "'EQUITY', 'COMPANY_SHARE', 'GOLD'",
                "'FD', NULL, 'GOLD'")) {
            assertThatThrownBy(() -> jdbc.update("INSERT INTO portfolio.instruments (stock_code, asset_type, kind, fund_underlying)"
                    + " VALUES ('ACME', " + wrong + ")")).as(wrong).isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    private static void trade(JdbcTemplate jdbc, String id, String stockCode, String name, String assetType, String date) {
        jdbc.update("INSERT INTO portfolio.transactions (id, email, account_holder_id, stock_code, stock_name, asset_type, isin,"
                + " transaction_date) VALUES (?, 'e', 'h', ?, ?, ?, ?, ?::date)", id, stockCode, name, assetType, isinFor(stockCode), date);
    }
}
