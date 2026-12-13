package com.thiru.wealthlens.integration;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

/** The monthly chit route (MVP): the reference totals, the conditional gap and a refusal. */
class ChitMonthlyIntegrationTest extends AbstractIntegrationTest {

    private static final String ROUTE = "/api/v1/public/finances/chits/monthly";

    private static String body(String difference) {
        return """
                {
                  "grossAmount": 1000000,
                  "instalmentCount": 20,
                  "firstInstalmentDate": "2026-01-01",
                  "defaultMonthlyAmount": 50000,
                  "payout": {"amount": 900000, "monthNumber": 10},
                  "benchmark": 0.08,
                  "valuationDate": "2026-01-01"%s
                }
                """.formatted(difference);
    }

    @Test
    void calculate_whenTheDiscountIsConfirmed_answersTheReferenceTotals() {
        given().contentType(ContentType.JSON).body(body(", \"difference\": {\"auctionDiscount\": 100000}"))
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
                .body("xirr.status", equalTo("MIXED_SIGN_CHANGES"));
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
}
