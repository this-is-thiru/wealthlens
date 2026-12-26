package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import java.math.BigDecimal;
import java.net.URI;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** W-485 (D-1272), W-505b: a profile is taxed on every trade of the account holder it names. */
class ProfileTradeHolderIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "family@example.com";

    @Autowired
    private TradeOutcomeRepository tradeOutcomeRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private ResponseEntity<String> call(HttpMethod method, String path, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OWNER));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(URI.create(serverUrl + "/api/v1/me/tax" + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    private ResponseEntity<String> profile(String name, String pan, String accountHolder) {
        return call(HttpMethod.POST, "/profiles", """
                {"name": "%s", "pan": "%s", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01", "residentialStatus": "RESIDENT",
                 "accountHolderId": %s}""".formatted(name, pan, accountHolder));
    }

    private static String idOf(ResponseEntity<String> created) {
        assertThat(created.getStatusCode()).as(created.getBody()).isEqualTo(HttpStatus.OK);
        return JsonMapper.builder().build().readTree(created.getBody()).at("/id").asString();
    }

    /** A listed share bought 1-4-2024 for 50,000 and sold on NSE on 1-9-2026 for 1,00,000: a 50,000 gain. */
    private void sale(String id, String holder) {
        sale(id, holder, LocalDate.of(2024, 4, 1), LocalDate.of(2026, 9, 1));
    }

    private void sale(String id, String holder, LocalDate bought, LocalDate sold) {
        sale(id, "INFY", holder, bought, sold);
    }

    private void sale(String id, String stockCode, String holder, LocalDate bought, LocalDate sold) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId(id);
        row.setEmail(OWNER);
        row.setStockCode(stockCode);
        row.setStockName(stockCode + " Ltd");
        row.setAssetType(AssetType.EQUITY);
        row.setBuyDate(bought);
        row.setSellDate(sold);
        row.setBuyQuantity(1.0);
        row.setSellQuantity(1.0);
        row.setCorporateActionAdjustedBuyPrice(50000);
        row.setSellPrice(100000);
        row.setBuyChargeBreakup(Map.of("STT", 1.0));
        row.setSellChargeBreakup(Map.of("STT", 1.0));
        row.setBuyBrokerCharges(1.0);
        row.setSellBrokerCharges(1.0);
        row.setSellExchangeName("NSE");
        row.setAcquisitionMode(AcquisitionMode.PURCHASE);
        row.setAccountHolderId(holder == null ? ownHolderId(OWNER) : holderId(OWNER, holder));
        saveTradeOutcome(row);
    }

    private BigDecimal realisedGain(String profileId) {
        ResponseEntity<String> view = call(HttpMethod.GET, "/profiles/" + profileId + "/capital-gains/2026", null);
        assertThat(view.getStatusCode()).as(view.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode realised = JsonMapper.builder().build().readTree(view.getBody()).at("/realised");
        return StreamSupport.stream(realised.spliterator(), false).map(bucket -> bucket.at("/gain/amountInRupees").decimalValue())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void capitalGains_whenTheYearIsTheFirstWithSales_showsTheGainAndItsTerm() {
        // Given — TY 2023-24 (W-637): held 1-6-2022 to 10-7-2023, thirteen months, more than a listed share's twelve
        String self = idOf(profile("Self", "ABCDE1234F", quoted(ownHolderId(OWNER))));
        sale("t-2023", null, LocalDate.of(2022, 6, 1), LocalDate.of(2023, 7, 10));

        // When
        ResponseEntity<String> view = call(HttpMethod.GET, "/profiles/" + self + "/capital-gains/2023", null);

        // Then
        assertThat(view.getStatusCode()).as(view.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode realised = JsonMapper.builder().build().readTree(view.getBody()).at("/realised");
        assertThat(realised).hasSize(1);
        assertThat(realised.at("/0/gain/amountInRupees").decimalValue()).isEqualByComparingTo("50000");
        assertThat(realised.at("/0/term").asString()).isEqualTo("LONG_TERM");
    }

    @Test
    void capitalGains_whenTheYearIsHeldForGainsOnly_showsTheGainAndItsTerm() {
        // Given — TY 2024-25 (W-636): held 1-6-2023 to 10-7-2024, thirteen months, more than a listed share's twelve
        String self = idOf(profile("Self", "ABCDE1234F", quoted(ownHolderId(OWNER))));
        sale("t-2024", null, LocalDate.of(2023, 6, 1), LocalDate.of(2024, 7, 10));

        // When
        ResponseEntity<String> view = call(HttpMethod.GET, "/profiles/" + self + "/capital-gains/2024", null);

        // Then
        assertThat(view.getStatusCode()).as(view.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode realised = JsonMapper.builder().build().readTree(view.getBody()).at("/realised");
        assertThat(realised).hasSize(1);
        assertThat(realised.at("/0/gain/amountInRupees").decimalValue()).isEqualByComparingTo("50000");
        assertThat(realised.at("/0/term").asString()).isEqualTo("LONG_TERM");
        assertThat(realised.at("/0/termRow").asString()).isEqualTo("CG-TERM-LISTED-SECURITY");
        // 50,000 is under the year's untaxed 1,25,000, at the 10% of a sale before 23-7-2024 (W-639)
        JsonNode tax = JsonMapper.builder().build().readTree(view.getBody()).at("/tax");
        assertThat(tax.at("/tax/amountInRupees").decimalValue()).isEqualByComparingTo("0");
        assertThat(tax.at("/lines/0/rate").asString()).isEqualTo("10%");
        assertThat(tax.at("/lines/0/exempt/amountInRupees").decimalValue()).isEqualByComparingTo("50000");
    }

    /**
     * W-762: three sales alike in all the law asks about, so one bucket for a tax, are three rows by name. Each gains 50,000; at the 10% of
     * a sale before 23-7-2024, 1,50,000 less the untaxed 1,25,000 is 25,000, so 2,500, as when they were one row.
     */
    @Test
    void capitalGains_whenSalesDifferOnlyInTheirStock_showsEachByNameAndTheSameTax() {
        // Given
        String self = idOf(profile("Self", "ABCDE1234F", quoted(ownHolderId(OWNER))));
        LocalDate bought = LocalDate.of(2023, 6, 1);
        LocalDate sold = LocalDate.of(2024, 7, 10);
        sale("t-1", "INFY", null, bought, sold);
        sale("t-2", "INFY", null, bought, sold);
        sale("t-3", "TCS", null, bought, sold);

        // When
        ResponseEntity<String> view = call(HttpMethod.GET, "/profiles/" + self + "/capital-gains/2024", null);

        // Then
        assertThat(view.getStatusCode()).as(view.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode answer = JsonMapper.builder().build().readTree(view.getBody());
        assertThat(answer.at("/realised").valueStream().map(sale -> sale.get("stockCode").asString())).containsExactly("INFY", "INFY", "TCS");
        JsonNode tcs = answer.at("/realised/2");
        assertThat(tcs.get("stockName").asString()).isEqualTo("TCS Ltd");
        assertThat(tcs.get("quantity").asDouble()).isEqualTo(1.0);
        assertThat(tcs.at("/saleValue/amountInRupees").decimalValue()).isEqualByComparingTo("100000");
        assertThat(tcs.at("/cost/amountInRupees").decimalValue()).isEqualByComparingTo("50000");
        assertThat(tcs.at("/gain/amountInRupees").decimalValue()).isEqualByComparingTo("50000");
        assertThat(answer.at("/tax/tax/amountInRupees").decimalValue()).isEqualByComparingTo("2500");
    }

    @Test
    void createProfile_whenTheBodySaysItHoldsThePortfolio_answers400() {
        // Given — the field profiles named their trades by before W-505b
        String body = """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01", "residentialStatus": "RESIDENT",
                 "holdsPortfolio": true}""";

        // When
        ResponseEntity<String> refused = call(HttpMethod.POST, "/profiles", body);

        // Then
        assertThat(refused.getStatusCode()).as(refused.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("A profile names the holder whose trades are its own by accountHolderId");
    }

    private static String quoted(String id) {
        return "\"" + id + "\"";
    }

    @Test
    void capitalGains_whenOneLoginTradesForSeveralHolders_taxesEachProfileOnItsOwnHoldersTradesOnly() {
        // Given — A Ravi's, B Asha's, C the login's own holder's, D Ravi's (once entered as OUTSOURCED); each a 50,000 gain
        String self = idOf(profile("Self", "ABCDE1234F", quoted(ownHolderId(OWNER))));
        String ravi = idOf(profile("Ravi", "PQRST5678K", quoted(holderId(OWNER, "Ravi"))));
        String asha = idOf(profile("Asha", "LMNOP4321Q", quoted(holderId(OWNER, "Asha"))));
        sale("a", "Ravi");
        sale("b", "Asha");
        sale("c", null);
        sale("d", "Ravi");

        // When / Then — each profile takes every sale of its holder (W-505b): Ravi A + D = 1,00,000, the others 50,000
        assertThat(realisedGain(self)).isEqualByComparingTo("50000");
        assertThat(realisedGain(ravi)).isEqualByComparingTo("100000");
        assertThat(realisedGain(asha)).isEqualByComparingTo("50000");
    }

    @Test
    void createProfile_whenAnotherProfileNamesTheSameHolder_refusesWithoutNamingIt() {
        // Given
        String raviId = holderId(OWNER, "Ravi");
        idOf(profile("Ravi", "ABCDE1234F", quoted(raviId)));

        // When
        ResponseEntity<String> second = profile("Ravi again", "PQRST5678K", quoted(raviId));

        // Then
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(second.getBody()).contains("Another profile of this account already names this account holder")
                .doesNotContain("Ravi again");
    }

    @Test
    void save_whenTwoActiveProfilesOfOneAccountNameOneHolder_isRefusedByTheDatabase() {
        // Given (W-481): a profile naming the login's own holder, as a save racing another would leave it
        String holder = ownHolderId(OWNER);
        insertProfile("race-1", "ABCDE1234F", holder, null);

        // When / Then
        assertThatThrownBy(() -> insertProfile("race-2", "PQRST5678K", holder, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("tax_profiles_account_holder_idx");
    }

    @Test
    void save_whenTheOtherProfileIsHeldForErasure_isAccepted() {
        // Given (W-481): a profile held for erasure reads as absent, so its holder is free, as its PAN is
        String holder = ownHolderId(OWNER);
        insertProfile("held-1", "ABCDE1234F", holder, Timestamp.valueOf("2026-12-01 00:00:00"));

        // When
        insertProfile("held-2", "PQRST5678K", holder, null);

        // Then
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tax.tax_profiles WHERE account_holder_id = ?", Integer.class,
                holder)).isEqualTo(2);
    }

    private void insertProfile(String id, String pan, String holder, Timestamp erasureRequestedAt) {
        jdbc.update("INSERT INTO tax.tax_profiles (id, email, pan, name, kind, residential_status, date_of_birth,"
                + " account_holder_id, erasure_requested_at) VALUES (?, ?, ?, 'Ravi', 'INDIVIDUAL', 'RESIDENT', DATE '1985-06-01', ?, ?)",
                id, OWNER, pan, holder, erasureRequestedAt);
    }

    @Test
    void createProfile_whenTheHolderIdIsBlank_refuses() {
        // When
        ResponseEntity<String> blank = profile("Ravi", "ABCDE1234F", "\"  \"");

        // Then
        assertThat(blank.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(blank.getBody()).contains("An account holder, where given, is one of GET /api/v1/me/portfolio/account-holders");
    }

    @Test
    void createProfile_whenTheHolderIsAnotherLogins_refusesAndStoresNothing() {
        // Given — a holder registered by another login
        String theirs = holderId("someone-else@example.com", "Ravi");

        // When
        ResponseEntity<String> refused = profile("Ravi", "ABCDE1234F", quoted(theirs));

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("No account holder of this account has that id");
        assertThat(call(HttpMethod.GET, "/profiles", null).getBody()).doesNotContain("ABCDE1234F");
    }

    @Test
    void createProfile_whenTheBodyNamesAHolderByName_refusesTheField() {
        // When — the name a profile named its holder by before W-502a
        ResponseEntity<String> refused = call(HttpMethod.POST, "/profiles", """
                {"name": "Asha", "pan": "PQRST5678K", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT", "accountHolder": "Asha"}""");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("accountHolder");
    }

    @Test
    void readProfile_whenAHolderIsNamed_answersItsId() {
        // Given
        String ashaId = holderId(OWNER, "Asha");

        // When
        String id = idOf(profile("Asha", "PQRST5678K", quoted(ashaId)));

        // Then
        assertThat(call(HttpMethod.GET, "/profiles/" + id, null).getBody()).contains("\"accountHolderId\":\"" + ashaId + "\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/capital-gains/2026", "/held-assets"})
    void view_whenTradesWaitForAnAnswer_isRefusedWithTheReasonAndHowMany(String page) {
        // Given — two sales found short of shares, and one row that waits for no answer of the user's
        String self = idOf(profile("Self", "ABCDE1234F", quoted(ownHolderId(OWNER))));
        waiting("p-1", PendingReasonCode.EXCEEDS_HOLDING);
        waiting("p-2", PendingReasonCode.EXCEEDS_HOLDING);
        waiting("p-3", PendingReasonCode.AWAITING_CORPORATE_ACTION);

        // When
        ResponseEntity<String> refused = call(HttpMethod.GET, "/profiles/" + self + page, null);

        // Then
        assertThat(refused.getStatusCode()).as(refused.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
        JsonNode problem = JsonMapper.builder().build().readTree(refused.getBody());
        assertThat(problem.at("/refusal/reason").asString()).isEqualTo("TRADES_WAITING");
        assertThat(problem.at("/refusal/waitingTrades").asInt()).isEqualTo(2);
        assertThat(problem.get("detail").asString()).startsWith("2 trades are held for your answer");
    }

    private void waiting(String id, PendingReasonCode reason) {
        TransactionEntity trade = new TransactionEntity();
        trade.setId(id);
        trade.setEmail(OWNER);
        trade.setStockCode("INFY");
        trade.setAssetType(AssetType.EQUITY);
        trade.setQuantity(1.0);
        PendingTradeEntity row = savePendingTemporary(trade);
        row.setReasonCode(reason);
        pendingTradeRepository.save(row);
    }
}
