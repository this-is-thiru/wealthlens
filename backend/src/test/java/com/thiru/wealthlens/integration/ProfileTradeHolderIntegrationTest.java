package com.thiru.wealthlens.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.dto.enums.AccountType;
import io.restassured.RestAssured;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W-485 (D-1272): a profile is taxed on its own account holder's {@code SELF} trades, and the portfolio holder also on trades
 * naming no holder; an {@code OUTSOURCED} trade is nobody's.
 */
class ProfileTradeHolderIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER = "family@example.com";

    @Autowired
    private TradeOutcomeRepository tradeOutcomeRepository;

    private ResponseEntity<String> call(HttpMethod method, String path, String body) {
        RestTemplate client = new RestTemplate();
        client.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(OWNER));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return client.exchange(URI.create("http://localhost:" + RestAssured.port + "/api/v1/me/tax" + path), method,
                new HttpEntity<>(body, headers), String.class);
    }

    private ResponseEntity<String> profile(String name, String pan, boolean holdsPortfolio, String accountHolder) {
        return call(HttpMethod.POST, "/profiles", """
                {"name": "%s", "pan": "%s", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01", "residentialStatus": "RESIDENT",
                 "holdsPortfolio": %s, "accountHolderId": %s}""".formatted(name, pan, holdsPortfolio, accountHolder));
    }

    private static String idOf(ResponseEntity<String> created) {
        assertThat(created.getStatusCode()).as(created.getBody()).isEqualTo(HttpStatus.OK);
        return JsonMapper.builder().build().readTree(created.getBody()).at("/id").asString();
    }

    /** A listed share bought 1-4-2024 for 50,000 and sold on NSE on 1-9-2026 for 1,00,000: a 50,000 gain. */
    private void sale(String id, AccountType type, String holder) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId(id);
        row.setEmail(OWNER);
        row.setStockCode("INFY");
        row.setAssetType(AssetType.EQUITY);
        row.setBuyDate(LocalDate.of(2024, 4, 1));
        row.setSellDate(LocalDate.of(2026, 9, 1));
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
        row.setAccountType(type);
        row.setAccountHolder(holder == null ? "Self" : holder);
        row.setAccountHolderId(holder == null ? ownHolderId(OWNER) : holderId(OWNER, holder));
        tradeOutcomeRepository.save(row);
    }

    private BigDecimal realisedGain(String profileId) {
        ResponseEntity<String> view = call(HttpMethod.GET, "/profiles/" + profileId + "/capital-gains/2026", null);
        assertThat(view.getStatusCode()).as(view.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode realised = JsonMapper.builder().build().readTree(view.getBody()).at("/realised");
        return StreamSupport.stream(realised.spliterator(), false).map(bucket -> bucket.at("/gain/amountInRupees").decimalValue())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String quoted(String id) {
        return "\"" + id + "\"";
    }

    @Test
    void capitalGains_whenOneLoginTradesForSeveralHolders_taxesEachProfileOnItsOwnHoldersTradesOnly() {
        // Given — A Ravi's, B Asha's, C the login's own holder's, D Ravi's but OUTSOURCED; each a 50,000 gain
        String self = idOf(profile("Self", "ABCDE1234F", true, quoted(ownHolderId(OWNER))));
        String ravi = idOf(profile("Ravi", "PQRST5678K", false, quoted(holderId(OWNER, "Ravi"))));
        String asha = idOf(profile("Asha", "LMNOP4321Q", false, quoted(holderId(OWNER, "Asha"))));
        sale("a", AccountType.SELF, "Ravi");
        sale("b", AccountType.SELF, "Asha");
        sale("c", AccountType.SELF, null);
        sale("d", AccountType.OUTSOURCED, "Ravi");

        // When / Then — each profile takes its own holder's SELF sale only: 50,000 apiece; D is nobody's
        assertThat(realisedGain(self)).isEqualByComparingTo("50000");
        assertThat(realisedGain(ravi)).isEqualByComparingTo("50000");
        assertThat(realisedGain(asha)).isEqualByComparingTo("50000");
    }

    @Test
    void createProfile_whenAnotherProfileNamesTheSameHolder_refusesWithoutNamingIt() {
        // Given
        String raviId = holderId(OWNER, "Ravi");
        idOf(profile("Ravi", "ABCDE1234F", false, quoted(raviId)));

        // When
        ResponseEntity<String> second = profile("Ravi again", "PQRST5678K", false, quoted(raviId));

        // Then
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(second.getBody()).contains("Another profile of this account already names this account holder")
                .doesNotContain("Ravi again");
    }

    @Test
    void createProfile_whenTheHolderIdIsBlank_refuses() {
        // When
        ResponseEntity<String> blank = profile("Ravi", "ABCDE1234F", true, "\"  \"");

        // Then
        assertThat(blank.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(blank.getBody()).contains("An account holder, where given, is one of GET /api/v1/me/portfolio/account-holders");
    }

    @Test
    void createProfile_whenTheHolderIsAnotherLogins_refusesAndStoresNothing() {
        // Given — a holder registered by another login
        String theirs = holderId("someone-else@example.com", "Ravi");

        // When
        ResponseEntity<String> refused = profile("Ravi", "ABCDE1234F", false, quoted(theirs));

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
                 "residentialStatus": "RESIDENT", "holdsPortfolio": false, "accountHolder": "Asha"}""");

        // Then
        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refused.getBody()).contains("accountHolder");
    }

    @Test
    void readProfile_whenAHolderIsNamed_answersItsId() {
        // Given
        String ashaId = holderId(OWNER, "Asha");

        // When
        String id = idOf(profile("Asha", "PQRST5678K", false, quoted(ashaId)));

        // Then
        assertThat(call(HttpMethod.GET, "/profiles/" + id, null).getBody()).contains("\"accountHolderId\":\"" + ashaId + "\"");
    }
}
