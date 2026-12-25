package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

/** The monthly chit route (MVP): the reference totals, the conditional gap and a refusal. */
class ChitMonthlyIntegrationTest extends AbstractIntegrationTest {

    private static final String ROUTE = "/api/v1/public/finances/chits/monthly";

    private static String body(String extraFields) {
        return body(10, extraFields);
    }

    private static String body(int payoutMonth, String extraFields) {
        return """
                {
                  "grossAmount": 1000000,
                  "instalmentCount": 20,
                  "firstInstalmentDate": "2026-01-01",
                  "defaultMonthlyAmount": 50000,
                  "payout": {"amount": 900000, "monthNumber": %d},
                  "benchmark": 0.08,
                  "valuationDate": "2026-01-01"%s
                }
                """.formatted(payoutMonth, extraFields);
    }

    @Test
    void calculate_whenTheDiscountIsConfirmed_answersTheReferenceTotals() {
        client.post().uri(ROUTE).contentType(MediaType.APPLICATION_JSON).body(body(", \"difference\": {\"auctionDiscount\": 100000}"))
                .exchange().expectStatus().isEqualTo(200).expectBody().jsonPath("$.schedule.length()").isEqualTo(20)
                .jsonPath("$.totals.totalCashPaid").isEqualTo(1000000.00).jsonPath("$.totals.totalCashReceived").isEqualTo(900000.00)
                .jsonPath("$.totals.nominalNet").isEqualTo(-100000.00).jsonPath("$.totals.remainingAfterPayout").isEqualTo(500000.00)
                .jsonPath("$.prizeGap.unexplained").isEqualTo(0.00).jsonPath("$.receipts[0].date").isEqualTo("2026-10-01")
                .jsonPath("$.receipts[0].amount").isEqualTo(900000.00).jsonPath("$.conditional").isEqualTo(false)
                .jsonPath("$.valuationDate").isEqualTo("2026-01-01").jsonPath("$.xnpv").isEqualTo(-92047.99)
                .jsonPath("$.xnpvStatus").isEqualTo("AVAILABLE").jsonPath("$.xirr.status").isEqualTo("MIXED_SIGN_CHANGES")
                .jsonPath("$.mirr").doesNotExist().jsonPath("$.xirr.interpretation").doesNotExist();
    }

    @ParameterizedTest
    @CsvSource({"1, FINANCING_COST", "20, INVESTMENT_RETURN"})
    void calculate_whenXirrIsVerified_labelsTheRate(int payoutMonth, String interpretation) {
        // Given
        String input = body(payoutMonth, ", \"difference\": {\"auctionDiscount\": 100000}");

        // When
        ResponseSpec response = client.post().uri(ROUTE).contentType(MediaType.APPLICATION_JSON).body(input).exchange();

        // Then
        response.expectStatus().isEqualTo(200).expectBody().jsonPath("$.xirr.status").isEqualTo("UNIQUE_RATE")
                .jsonPath("$.xirr.interpretation").isEqualTo(interpretation);
    }

    @Test
    void calculate_whenTheGapIsUnexplained_answersTheSameTotalsAndAConditionalStatus() {
        client.post().uri(ROUTE).contentType(MediaType.APPLICATION_JSON).body(body("")).exchange().expectStatus().isEqualTo(200)
                .expectBody().jsonPath("$.totals.totalCashPaid").isEqualTo(1000000.00)
                .jsonPath("$.totals.nominalNet").isEqualTo(-100000.00).jsonPath("$.prizeGap.unexplained").isEqualTo(100000.00)
                .jsonPath("$.conditional").isEqualTo(true).jsonPath("$.xirr.status").isEqualTo("INCOMPLETE_SETTLEMENT")
                .jsonPath("$.warnings.length()").isEqualTo(1);
    }

    @Test
    void calculate_whenTheBenchmarkIsBelowMinusOneHundred_answers400() {
        client.post().uri(ROUTE).contentType(MediaType.APPLICATION_JSON).body(body("").replace("0.08", "-1")).exchange()
                .expectStatus().isEqualTo(400);
    }

    @Test
    void calculate_whenBothMirrRatesAreSupplied_returnsTheAnnualRateAndAssumptions() {
        // Given
        String input = """
                {
                  "grossAmount": 300,
                  "instalmentCount": 3,
                  "firstInstalmentDate": "2027-01-01",
                  "defaultMonthlyAmount": 100,
                  "payout": {"monthNumber": 2, "amount": 250},
                  "difference": {"auctionDiscount": 50},
                  "benchmark": 0.08,
                  "mirrAssumptions": {"fundingRate": 0.08, "reinvestmentRate": 0.12}
                }
                """;

        // When
        ResponseSpec response = client.post().uri(ROUTE).contentType(MediaType.APPLICATION_JSON).body(input).exchange();

        // Then
        response.expectStatus().isEqualTo(200).expectBody().jsonPath("$.xnpv").isEqualTo(-49.74)
                .jsonPath("$.xirr.status").isEqualTo("MIXED_SIGN_CHANGES").jsonPath("$.mirr.status").isEqualTo("AVAILABLE")
                .jsonPath("$.mirr.fundingRate").isEqualTo(0.08).jsonPath("$.mirr.reinvestmentRate").isEqualTo(0.12)
                .jsonPath("$.mirr.startDate").isEqualTo("2027-01-01").jsonPath("$.mirr.endDate").isEqualTo("2027-03-01")
                .jsonPath("$.mirr.annualRate").value(Double.class, rate -> assertThat(rate).isCloseTo(-0.81503416, within(1e-8)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"fundingRate\": 0.08}",
            "{\"reinvestmentRate\": 0.08}",
            "{\"fundingRate\": -1, \"reinvestmentRate\": 0.08}",
            "{\"fundingRate\": 0.08, \"reinvestmentRate\": -1.01}"
    })
    void calculate_whenMirrAssumptionsAreInvalid_answers400(String assumptions) {
        // Given
        String input = body(", \"difference\": {\"auctionDiscount\": 100000}, \"mirrAssumptions\": " + assumptions);

        // When
        ResponseSpec response = client.post().uri(ROUTE).contentType(MediaType.APPLICATION_JSON).body(input).exchange();

        // Then
        response.expectStatus().isEqualTo(400);
    }
}
