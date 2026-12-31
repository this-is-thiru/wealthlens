package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/**
 * A change tried over two years (W-966): a house let for 3,00,000 a year, 2,10,000 after the 30 % allowed, less its loan's interest. The
 * salary alone is taxed on 23,25,000, 75,000 under the 24,00,000 above which the new regime takes 30 %, not 25 %.
 */
class DraftWhatIfAcrossYearsIntegrationTest extends AbstractTriedSaleIntegrationTest {

    private static final String LET_HOUSE = """
            [{"op": "add", "path": "/entered/houseProperties/-", "value": {"occupancy": "LET",
              "expectedLettingValue": {"amountInRupees": 300000}, "rentReceivable": {"amountInRupees": 300000},
              "unrealisedRent": {"amountInRupees": 0}, "vacantPartOfYear": false, "localTaxesPaid": {"amountInRupees": 0},
              "ownershipShare": {"fraction": 1}, "arrearsReceived": {"amountInRupees": 0}, "acquiredOrConstructedOn": "2026-10-01",
              "loans": [{"use": "ACQUISITION_OR_CONSTRUCTION", "borrowedOn": "2026-10-01", "interestPayable": {"amountInRupees": 100000},
                "preConstructionInterest": {"amountInRupees": 0}, "interestDeductedUnderChapterEight": {"amountInRupees": 0},
                "lenderCertificateHeld": true, "payableOutsideIndiaUntaxed": false}]}}]""";
    private static final String RAISE = """
            [{"op": "replace", "path": "/entered/employments/0/components/0/annualAmount", "value": {"amountInRupees": 2600000}}]""";
    private static final String FULL_YEARS_INTEREST = """
            [{"op": "replace", "path": "/entered/houseProperties/0/loans/0/interestPayable", "value": {"amountInRupees": 150000}}]""";

    private ResponseEntity<String> asked(String caller, String draftId, String body, String ifMatch) {
        return call(HttpMethod.POST, caller, "/drafts/" + draftId + "/what-if-across-years", body, ifMatch);
    }

    private JsonNode tried(String draftId, String body) {
        ResponseEntity<String> answered = asked(OWNER, draftId, body, "\"rev-1\"");
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(answered.getBody());
    }

    @Test
    void whatIf_whenNextYearDiffers_countsTheChangeAloneInEachYearAndKeepsNothing() {
        // Given
        String draftId = draft(true);
        Map<String, String> stored = stored();

        // When — pay rises next year either way; the loan's interest is 1,00,000 this year and 1,50,000 next
        JsonNode view = tried(draftId, "{\"change\": " + LET_HOUSE + ", \"nextYear\": " + RAISE + ", \"changeNextYear\": " + FULL_YEARS_INTEREST + "}");

        // Then — this year 1,10,000 more: 25 % of 75,000 and 30 % of 35,000, 29,250, with 4 % cess 30,420
        assertRupees(view, "/before/thisYear/asItStands/bill", "292500");
        assertRupees(view, "/inThisYear/asItStands", "30420");
        // And — next year on 25,25,000, 3,37,500 with cess 3,51,000; 60,000 more at 30 % with cess is 18,720
        assertRupees(view, "/before/nextYear/asItStands/bill", "351000");
        assertRupees(view, "/inNextYear/asItStands", "18720");
        assertRupees(view, "/overBoth/asItStands", "49140");
        assertRupees(view, "/after/bill", "692640");
        assertThat(view.get("nextYear").asString()).isEqualTo("2027-28");
        assertThat(view.get("nextYearEstimated").asBoolean()).isTrue();
        assertThat(view.get("notIncluded").toString()).contains("are a guess", "except where you entered otherwise", "filed in time");
        assertThat(stored()).isEqualTo(stored);
    }

    @Test
    void whatIf_whenNothingDiffersNextYear_carriesTheChangeOn() {
        // When
        JsonNode view = tried(draft(true), "{\"change\": " + LET_HOUSE + "}");

        // Then
        assertRupees(view, "/inThisYear/asItStands", "30420");
        assertRupees(view, "/inNextYear/asItStands", "30420");
        assertRupees(view, "/overBoth/asItStands", "60840");
    }

    @Test
    void whatIf_whenAPartIsMissingOrChangesMoreThanEntriesOrTheDraftIsAnotherAccounts_expected400() {
        // Given
        String draftId = draft(true);
        String dueDate = "[{\"op\": \"replace\", \"path\": \"/filing/dueDate\", \"value\": \"2028-07-31\"}]";

        // When / Then
        assertThat(refused(asked(OWNER, draftId, "{}", "\"rev-1\"")).get("detail").asString()).contains("change");
        assertThat(refused(asked(OWNER, draftId, "{\"change\": [], \"nextYear\": " + dueDate + "}", "\"rev-1\"")).get("detail").asString())
                .contains("/filing/dueDate is not");
        assertThat(refused(asked(OWNER, draftId, "{\"change\": [], \"nextYear\": " + FULL_YEARS_INTEREST + "}", "\"rev-1\""))
                .get("detail").asString()).contains("out of range");
        assertThat(refused(asked("stranger@example.com", draftId, "{\"change\": []}", "\"rev-1\"")).at("/refusal/reason").asString())
                .isEqualTo("NO_SUCH_DRAFT");
    }

    @Test
    void whatIf_whenTheDraftHasMovedOn_expected409() {
        // Given
        String draftId = draft(true);

        // When / Then
        assertThat(asked(OWNER, draftId, "{\"change\": " + RAISE + "}", "\"rev-0\"").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }
}
