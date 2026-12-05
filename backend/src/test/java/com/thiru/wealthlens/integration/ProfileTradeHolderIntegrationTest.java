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
                 "holdsPortfolio": %s, "accountHolder": %s}""".formatted(name, pan, holdsPortfolio, accountHolder));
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
        row.setAccountHolder(holder);
        tradeOutcomeRepository.save(row);
    }

    private BigDecimal realisedGain(String profileId) {
        ResponseEntity<String> view = call(HttpMethod.GET, "/profiles/" + profileId + "/capital-gains/2026", null);
        assertThat(view.getStatusCode()).as(view.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode realised = JsonMapper.builder().build().readTree(view.getBody()).at("/realised");
        return StreamSupport.stream(realised.spliterator(), false).map(bucket -> bucket.at("/gain/amountInRupees").decimalValue())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void capitalGains_whenOneLoginTradesForTwoHolders_taxesEachProfileOnItsOwnHoldersTradesOnly() {
        // Given — A Ravi's, B Asha's, C naming no holder, D Ravi's but OUTSOURCED; each a 50,000 gain
        String ravi = idOf(profile("Ravi", "ABCDE1234F", true, "\"Ravi\""));
        String asha = idOf(profile("Asha", "PQRST5678K", false, "\"Asha\""));
        sale("a", AccountType.SELF, "Ravi");
        sale("b", AccountType.SELF, "Asha");
        sale("c", AccountType.SELF, null);
        sale("d", AccountType.OUTSOURCED, "Ravi");

        // When / Then — Ravi: A + C = 1,00,000 (before W-485 all four, 2,00,000); Asha: B = 50,000 (before, refused)
        assertThat(realisedGain(ravi)).isEqualByComparingTo("100000");
        assertThat(realisedGain(asha)).isEqualByComparingTo("50000");
    }

    @Test
    void createProfile_whenAnotherProfileNamesTheSameHolder_refusesWithoutNamingIt() {
        // Given
        idOf(profile("Ravi", "ABCDE1234F", true, "\"Ravi\""));

        // When
        ResponseEntity<String> second = profile("Ravi again", "PQRST5678K", false, "\" Ravi \"");

        // Then
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(second.getBody()).contains("Another profile of this account already names this account holder")
                .doesNotContain("Ravi again");
    }

    @Test
    void createProfile_whenTheHolderIsBlank_refuses() {
        // When
        ResponseEntity<String> blank = profile("Ravi", "ABCDE1234F", true, "\"  \"");

        // Then
        assertThat(blank.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(blank.getBody()).contains("An account holder, where given, is the name the portfolio's trades are held under");
    }

    @Test
    void readProfile_whenAHolderIsNamed_answersItTrimmed() {
        // When
        String id = idOf(profile("Asha", "PQRST5678K", false, "\" Asha \""));

        // Then
        assertThat(call(HttpMethod.GET, "/profiles/" + id, null).getBody()).contains("\"accountHolder\":\"Asha\"");
    }
}
