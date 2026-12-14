package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.equalTo;

import io.restassured.http.ContentType;
import io.restassured.response.Response;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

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
        String response = given().contentType(ContentType.JSON).body(body(", \"difference\": {\"auctionDiscount\": 100000}"))
                .post(ROUTE).then().statusCode(200)
                .body("schedule.size()", equalTo(20))
                .body("totals.totalCashPaid", equalTo(1000000.00f))
                .body("totals.totalCashReceived", equalTo(900000.00f))
                .body("totals.nominalNet", equalTo(-100000.00f))
                .body("totals.remainingAfterPayout", equalTo(500000.00f))
                .body("prizeGap.unexplained", equalTo(0.00f))
                .body("receipts[0].date", equalTo("2026-10-01"))
                .body("receipts[0].amount", equalTo(900000.00f))
                .body("conditional", equalTo(false))
                .body("valuationDate", equalTo("2026-01-01"))
                .body("xnpv", equalTo(-92047.99f))
                .body("xnpvStatus", equalTo("AVAILABLE"))
                .body("xirr.status", equalTo("MIXED_SIGN_CHANGES"))
                .extract().asString();
        assertThat(response).doesNotContain("\"mirr\"", "\"interpretation\"");
    }

    @ParameterizedTest
    @CsvSource({"1, FINANCING_COST", "20, INVESTMENT_RETURN"})
    void calculate_whenXirrIsVerified_labelsTheRate(int payoutMonth, String interpretation) {
        // Given
        String input = body(payoutMonth, ", \"difference\": {\"auctionDiscount\": 100000}");

        // When
        Response response = given().contentType(ContentType.JSON).body(input).post(ROUTE);

        // Then
        response.then().statusCode(200)
                .body("xirr.status", equalTo("UNIQUE_RATE"))
                .body("xirr.interpretation", equalTo(interpretation));
    }

    @Test
    void calculate_whenTheGapIsUnexplained_answersTheSameTotalsAndAConditionalStatus() {
        given().contentType(ContentType.JSON).body(body(""))
                .post(ROUTE).then().statusCode(200)
                .body("totals.totalCashPaid", equalTo(1000000.00f))
                .body("totals.nominalNet", equalTo(-100000.00f))
                .body("prizeGap.unexplained", equalTo(100000.00f))
                .body("conditional", equalTo(true))
                .body("xirr.status", equalTo("INCOMPLETE_SETTLEMENT"))
                .body("warnings.size()", equalTo(1));
    }

    @Test
    void calculate_whenTheBenchmarkIsBelowMinusOneHundred_answers400() {
        given().contentType(ContentType.JSON).body(body("").replace("0.08", "-1"))
                .post(ROUTE).then().statusCode(400);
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
        Response response = given().contentType(ContentType.JSON).body(input).post(ROUTE);

        // Then
        response.then().statusCode(200)
                .body("xnpv", equalTo(-49.74f))
                .body("xirr.status", equalTo("MIXED_SIGN_CHANGES"))
                .body("mirr.status", equalTo("AVAILABLE"))
                .body("mirr.fundingRate", equalTo(0.08f))
                .body("mirr.reinvestmentRate", equalTo(0.12f))
                .body("mirr.startDate", equalTo("2027-01-01"))
                .body("mirr.endDate", equalTo("2027-03-01"));
        assertThat(response.jsonPath().getDouble("mirr.annualRate")).isCloseTo(-0.81503416, within(1e-8));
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
        Response response = given().contentType(ContentType.JSON).body(input).post(ROUTE);

        // Then
        response.then().statusCode(400);
    }
}
