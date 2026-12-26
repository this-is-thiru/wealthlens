package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation.Basis;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService;
import com.thiru.wealthlens.testsupport.MoneyAssert;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Proves the 2018-01-31 seed maps ISINs by their active days, skips repeats, leaves hand rows untouched, counts unregistered
 * ISINs (W-590), and gives a fund unit its NAV only when it was not listed (W-608).
 */
class InstrumentValuationSeedIntegrationTest extends AbstractIntegrationTest {

    private static final String SEED_PATH = "/api/v1/admin/portfolio/instrument-valuations/seed";
    private static final String VALUATIONS_PATH = "/api/v1/admin/portfolio/instrument-valuations";
    private static final String ADMIN = "valuation-seed-admin@example.com";

    @Autowired
    private InstrumentValuationService instrumentValuationService;

    @Test
    void seed_whenRunTwiceWithHandRowAndDatedIsins_seedsActiveIsinsLeavesHandRowSkipsSecondRunAndFiltersByDays() {
        // Given — INFY active on 2018-01-31; ABB active with a pre-existing hand row; AEGISCHEM active only after 2018-01-31;
        // 20MICRONS active only before 2018-01-31
        String admin = generateToken(ADMIN, "SUPER_USER");
        putOnFile(List.of(
                        Map.of("kind", "ISIN", "value", "INE009A01021", "stockCode", "INFY",
                                "validFrom", "2010-01-01", "validTo", "2025-12-31"),
                        Map.of("kind", "ISIN", "value", "INE117A01022", "stockCode", "ABB"),
                        Map.of("kind", "ISIN", "value", "INE208C01025", "stockCode", "AEGISCHEM",
                                "validFrom", "2019-01-01"),
                        Map.of("kind", "ISIN", "value", "INE144J01027", "stockCode", "20MICRONS",
                                "validTo", "2017-12-31")));

        client.post().uri(VALUATIONS_PATH).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("valuations", List.of( Map.of("stockCode", "ABB", "valuedOn", "2018-01-31", "basis", "QUOTED_HIGH", "valuePerUnitRupees", 1400))))
                .exchange().expectStatus().isEqualTo(200);

        // When — first seed
        client.post().uri(SEED_PATH).header("Authorization", "Bearer " + admin).exchange().expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.created").isEqualTo(2).jsonPath("$.skipped").isEqualTo(0)
                .jsonPath("$.handEntered").isEqualTo(List.of("ABB"))
                .jsonPath("$.unregistered").value(Integer.class, count -> assertThat(count).isGreaterThan(3000));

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
        client.post().uri(SEED_PATH).header("Authorization", "Bearer " + admin).exchange().expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.created").isEqualTo(0).jsonPath("$.skipped").isEqualTo(2)
                .jsonPath("$.handEntered").isEqualTo(List.of("ABB"))
                .jsonPath("$.unregistered").value(Integer.class, count -> assertThat(count).isGreaterThan(3000));
    }

    @Test
    void seed_whenFundIsinsAreRegistered_seedsTheUnlistedNavOnlyAndLeavesADifferingHandRow() {
        // Given — an unlisted fund (AMFI NAV 46.7762); an ETF quoted on NSE that day at a high of 114, AMFI NAV 113.2617;
        // an unlisted fund (AMFI NAV 13.4574) whose value was entered by hand as 13
        String admin = generateToken(ADMIN, "SUPER_USER");
        putOnFile("ABSLMIP", AssetType.MUTUAL_FUND);
        putOnFile("ABSLMIPB", AssetType.MUTUAL_FUND);
        putOnFile(List.of(
                        Map.of("kind", "ISIN", "value", "INF209K01XB7", "stockCode", "ABSLMIP"),
                        Map.of("kind", "ISIN", "value", "INF109K012R6", "stockCode", "NIFTYIWIN"),
                        Map.of("kind", "ISIN", "value", "INF209K01R21", "stockCode", "ABSLMIPB")));
        client.post().uri(VALUATIONS_PATH).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("valuations", List.of( Map.of("stockCode", "ABSLMIPB", "valuedOn", "2018-01-31", "basis", "NAV", "valuePerUnitRupees", 13))))
                .exchange().expectStatus().isEqualTo(200);

        // When
        String seeded = client.post().uri(SEED_PATH).header("Authorization", "Bearer " + admin).exchange()
                .expectStatus().isEqualTo(200).expectBody(String.class).returnResult().getResponseBody();
        assertThat(JsonPath.<Integer>read(seeded, "$.skipped")).isZero();
        assertThat(JsonPath.<List<String>>read(seeded, "$.handEntered")).containsExactly("ABSLMIPB");
        int created = JsonPath.read(seeded, "$.created");

        // Then — W-608 figure 3: the ETF has its exchange highs and no NAV row; the hand row stands
        Map<String, List<InstrumentValuation>> stored = instrumentValuationService.forStocks(
                Set.of("ABSLMIP", "NIFTYIWIN", "ABSLMIPB"));
        assertThat(stored.get("ABSLMIP")).singleElement().satisfies(nav -> {
            assertThat(nav.basis()).isEqualTo(Basis.NAV);
            assertThat(nav.exchange()).isEmpty();
            assertThat(nav.quotedOn()).contains(LocalDate.of(2018, 1, 31));
            MoneyAssert.assertMoney(46.7762, nav.valuePerUnitRupees().doubleValue());
        });
        assertThat(stored.get("NIFTYIWIN")).isNotEmpty().allSatisfy(quote -> {
            assertThat(quote.basis()).isEqualTo(Basis.QUOTED_HIGH);
            assertThat(quote.exchange()).isPresent();
        });
        assertThat(stored.get("ABSLMIPB")).singleElement().satisfies(hand ->
                MoneyAssert.assertMoney(13.0, hand.valuePerUnitRupees().doubleValue()));
        assertThat(created).isEqualTo(1 + stored.get("NIFTYIWIN").size());

        // When / Then — W-608 figure 4: a second seed creates 0 and skips every row of the first
        client.post().uri(SEED_PATH).header("Authorization", "Bearer " + admin).exchange().expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.created").isEqualTo(0).jsonPath("$.skipped").isEqualTo(created)
                .jsonPath("$.handEntered").isEqualTo(List.of("ABSLMIPB"));
    }

    @Test
    void seed_whenCallerIsNotAnAdministrator_refusesTheRequest() {
        // Given
        String user = generateToken("valuation-seed-user@example.com");

        // When / Then
        client.post().uri(SEED_PATH).header("Authorization", "Bearer " + user).exchange().expectStatus().isEqualTo(403);
    }
}
