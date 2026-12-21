package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;

import com.thiru.wealthlens.portfolio.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.service.InstrumentValuationService;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import io.restassured.http.ContentType;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Proves W-590 seeding maps ISINs by their active days, skips repeats, leaves hand rows untouched, and counts unregistered ISINs. */
class InstrumentValuationSeedIntegrationTest extends AbstractIntegrationTest {

    private static final String SEED_PATH = "/api/v1/admin/portfolio/instrument-valuations/seed";
    private static final String VALUATIONS_PATH = "/api/v1/admin/portfolio/instrument-valuations";
    private static final String ALIASES_PATH = "/api/v1/admin/portfolio/instrument-aliases";
    private static final String ADMIN = "valuation-seed-admin@example.com";

    @Autowired
    private InstrumentValuationService instrumentValuationService;

    @Test
    void seed_whenRunTwiceWithHandRowAndDatedIsins_seedsActiveIsinsLeavesHandRowSkipsSecondRunAndFiltersByDays() {
        // Given — INFY active on 2018-01-31; ABB active with a pre-existing hand row; AEGISCHEM active only after 2018-01-31;
        // 20MICRONS active only before 2018-01-31
        String admin = generateToken(ADMIN, "SUPER_USER");
        given().header("Authorization", "Bearer " + admin).contentType(ContentType.JSON)
                .body(Map.of("aliases", List.of(
                        Map.of("kind", "ISIN", "value", "INE009A01021", "stockCode", "INFY",
                                "validFrom", "2010-01-01", "validTo", "2025-12-31"),
                        Map.of("kind", "ISIN", "value", "INE117A01022", "stockCode", "ABB"),
                        Map.of("kind", "ISIN", "value", "INE208C01025", "stockCode", "AEGISCHEM",
                                "validFrom", "2019-01-01"),
                        Map.of("kind", "ISIN", "value", "INE144J01027", "stockCode", "20MICRONS",
                                "validTo", "2017-12-31"))))
                .post(ALIASES_PATH).then().statusCode(200);

        given().header("Authorization", "Bearer " + admin).contentType(ContentType.JSON)
                .body(Map.of("valuations", List.of(
                        Map.of("stockCode", "ABB", "valuedOn", "2018-01-31", "basis", "QUOTED_HIGH",
                                "valuePerUnitRupees", 1400))))
                .post(VALUATIONS_PATH).then().statusCode(200);

        // When — first seed
        given().header("Authorization", "Bearer " + admin)
                .post(SEED_PATH).then()
                .statusCode(200)
                .body("created", is(2))
                .body("skipped", is(0))
                .body("handEntered", contains("ABB"))
                .body("unregistered", greaterThan(3000));

        // Then — INFY has both NSE 1166.6 and BSE 1166.00; ABB kept only its hand row; dated-out ISINs were not seeded
        Map<String, List<InstrumentValuation>> stored = instrumentValuationService.forStocks(
                Set.of("INFY", "ABB", "AEGISCHEM", "20MICRONS"));
        assertThat(stored.get("INFY")).hasSize(2);
        InstrumentValuation nse = stored.get("INFY").stream()
                .filter(v -> v.exchange().equals(java.util.Optional.of("NSE"))).findFirst().orElseThrow();
        InstrumentValuation bse = stored.get("INFY").stream()
                .filter(v -> v.exchange().equals(java.util.Optional.of("BSE"))).findFirst().orElseThrow();
        MoneyAssert.assertMoney(1166.6, nse.valuePerUnitRupees().doubleValue());
        MoneyAssert.assertMoney(1166.0, bse.valuePerUnitRupees().doubleValue());
        assertThat(nse.quotedOn()).contains(LocalDate.of(2018, 1, 31));
        assertThat(bse.quotedOn()).contains(LocalDate.of(2018, 1, 31));
        assertThat(stored.get("ABB")).singleElement().satisfies(v -> {
            assertThat(v.exchange()).isEmpty();
            MoneyAssert.assertMoney(1400.0, v.valuePerUnitRupees().doubleValue());
        });
        assertThat(stored).doesNotContainKeys("AEGISCHEM", "20MICRONS");

        // When / Then — W-590 figure 5: second seed creates 0 and skips 2
        given().header("Authorization", "Bearer " + admin)
                .post(SEED_PATH).then()
                .statusCode(200)
                .body("created", is(0))
                .body("skipped", is(2))
                .body("handEntered", contains("ABB"))
                .body("unregistered", greaterThan(3000));
    }

    @Test
    void seed_whenCallerIsNotAnAdministrator_refusesTheRequest() {
        // Given
        String user = generateToken("valuation-seed-user@example.com");

        // When / Then
        given().header("Authorization", "Bearer " + user)
                .post(SEED_PATH).then()
                .statusCode(403);
    }
}
