package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/** Family choices (W-969), each with a salary of 24,00,000, billed 2,92,500 alone. */
class FamilyPlanIntegrationTest extends AbstractTriedSaleIntegrationTest {

    private record Draft(String profileId, String draftId) {
    }

    private String person(String name, String pan, String holder) {
        return draftFor(name, pan, holder, 2026).draftId();
    }

    private Draft draftFor(String name, String pan, String holder, int year) {
        ResponseEntity<String> profile = call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "%s", "pan": "%s", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01", "residentialStatus": "RESIDENT",
                 "accountHolderId": "%s"}""".formatted(name, pan, holder), null);
        assertThat(profile.getStatusCode().is2xxSuccessful()).as(profile.getBody()).isTrue();
        String profileId = JSON.readTree(profile.getBody()).get("id").asString();
        ResponseEntity<String> made = call(HttpMethod.POST, OWNER, "/profiles/" + profileId
                + "/workspaces/" + year + "/drafts", "{\"label\": \"Mine\"}", null);
        String id = JSON.readTree(made.getBody()).get("id").asString();
        patch(id, "\"rev-0\"", """
                [{"op": "add", "path": "/entered/employments/-", "value": {
                  "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 2400000}}],
                  "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
                  "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
                 {"op": "replace", "path": "/filing/dueDate", "value": "%d-07-31"}]""".formatted(year + 1));
        return new Draft(profileId, id);
    }

    private JsonNode plan(String... drafts) {
        ResponseEntity<String> result = call(HttpMethod.POST, OWNER, "/families/plan",
                JSON.writeValueAsString(Map.of("drafts", drafts, "everyAdultAgrees", true)), null);
        assertThat(result.getStatusCode()).as(result.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(result.getBody());
    }

    private void rentAndInterest(String draft) {
        patch(draft, "\"rev-1\"", """
                [{"op":"replace","path":"/entered/employments/0/components","value":[
                  {"code":{"value":"BASIC"},"annualAmount":{"amountInRupees":1200000}},
                  {"code":{"value":"HRA"},"annualAmount":{"amountInRupees":600000}},
                  {"code":{"value":"SPECIAL_ALLOWANCE"},"annualAmount":{"amountInRupees":600000}}]},
                 {"op":"add","path":"/entered/tenancies/-","value":{
                  "occupied":{"from":"2026-04-01","to":"2027-03-31"},"location":"DELHI",
                  "ownedByAssessee":false,"rentPaid":{"amountInRupees":720000}}},
                 {"op":"add","path":"/entered/houseProperties/-","value":{"occupancy":"OWN_RESIDENCE",
                  "expectedLettingValue":{"amountInRupees":300000},"rentReceivable":{"amountInRupees":0},
                  "unrealisedRent":{"amountInRupees":0},"vacantPartOfYear":false,"localTaxesPaid":{"amountInRupees":0},
                  "ownershipShare":{"fraction":1},"arrearsReceived":{"amountInRupees":0},"acquiredOrConstructedOn":"2026-10-01",
                  "loans":[{"use":"ACQUISITION_OR_CONSTRUCTION","borrowedOn":"2026-10-01","interestPayable":{"amountInRupees":200000},
                   "preConstructionInterest":{"amountInRupees":0},"interestDeductedUnderChapterEight":{"amountInRupees":0},
                   "lenderCertificateHeld":true,"payableOutsideIndiaUntaxed":false}]}}]""");
    }

    @Test
    void plan_whenOnlyRaviBenefitsFromScheduleXv_pricesTheWholeFamilyWithEachPayer() {
        // Given — Ravi's 24,00,000 less HRA 6,00,000, standard 50,000 and interest 2,00,000 leaves 15,50,000.
        String asha = person("Asha", "ABCDE1234F", ownHolderId(OWNER));
        String ravi = person("Ravi", "ABCDE1235F", holderId(OWNER, "Ravi"));
        rentAndInterest(ravi);
        Map<String, String> before = stored();

        // When
        JsonNode view = plan(asha, ravi);

        // Then — 2,77,500 with cess is 2,88,600. The payment saves 1,50,000 × 30% × 1.04.
        assertRupees(view, "/billCheapest", "581100");
        assertRupees(view, "/billAsItStands", "585000");
        JsonNode payment = view.at("/payments/0");
        assertThat(payment.get("payment").asString()).isEqualTo("SCHEDULE_XV");
        assertThat(payment.at("/best/draftId").asString()).isEqualTo(ravi);
        assertRupees(payment, "/amount", "150000");
        assertRupees(payment, "/choices/0/after/cheapest/bill", "241800");
        assertRupees(payment, "/choices/0/billCheapest", "534300");
        assertRupees(payment, "/choices/0/savedCheapest", "46800");
        assertRupees(payment, "/choices/0/savedAsItStands", "0");
        assertRupees(payment, "/choices/0/billAsItStands", "585000");
        assertRupees(payment, "/choices/1/after/cheapest/bill", "292500");
        assertRupees(payment, "/choices/1/billCheapest", "581100");
        assertRupees(payment, "/choices/1/savedCheapest", "0");
        assertThat(stored()).isEqualTo(before);
    }

    @Test
    void plan_whenRoomsDiffer_triesTheSmallerSumForBothPeople() {
        // Given — Asha has already used 50,000 of 1,50,000.
        String asha = person("Asha", "ABCDE1234F", ownHolderId(OWNER));
        String ravi = person("Ravi", "ABCDE1235F", holderId(OWNER, "Ravi"));
        rentAndInterest(ravi);
        patch(asha, "\"rev-1\"", """
                [{"op":"add","path":"/entered/qualifyingPayments/-",
                  "value":{"code":{"value":"TUITION_FEES"},"amount":{"amountInRupees":50000}}}]""");

        // When
        JsonNode payment = plan(asha, ravi).at("/payments/0");

        // Then — Ravi can use the whole 1,50,000 but is compared on 1,00,000 × 30% × 1.04.
        assertRupees(payment, "/amount", "100000");
        assertRupees(payment, "/choices/0/savedCheapest", "31200");
    }

    @Test
    void plan_whenBothYearsAreTheSame_distinguishesNoSavingFromEqualSavings() {
        // Given
        String asha = person("Asha", "ABCDE1234F", ownHolderId(OWNER));
        String ravi = person("Ravi", "ABCDE1235F", holderId(OWNER, "Ravi"));

        // When / Then
        JsonNode neither = plan(asha, ravi).at("/payments/0");
        assertThat(neither.get("best").isNull()).isTrue();
        assertThat(neither.get("says").asString()).contains("saves nobody");

        // When / Then
        rentAndInterest(asha);
        rentAndInterest(ravi);
        JsonNode both = plan(asha, ravi).at("/payments/0");
        assertThat(both.get("best").isNull()).isTrue();
        assertThat(both.get("says").asString()).contains("no difference");
    }

    private void parent(Draft draft, String name, String birth, String death) {
        ResponseEntity<String> result = call(HttpMethod.POST, OWNER, "/profiles/" + draft.profileId() + "/family-members", """
                {"name":"%s","relationship":"PARENT","dateOfBirth":"%s","dateOfDeath":%s,"residentInIndia":true}"""
                .formatted(name, birth, death), null);
        assertThat(result.getStatusCode().is2xxSuccessful()).as(result.getBody()).isTrue();
    }

    @Test
    void plan_whenParentsDiffer_comparesOnlyTheSameLivingParent() {
        // Given
        Draft asha = draftFor("Asha", "ABCDE1234F", ownHolderId(OWNER), 2026);
        Draft ravi = draftFor("Ravi", "ABCDE1235F", holderId(OWNER, "Ravi"), 2026);
        parent(asha, "Kiran", "1955-03-01", "null");
        parent(ravi, "Kiran", "1955-03-02", "null");
        parent(ravi, "Meena", "1955-03-01", "null");
        for (Draft draft : List.of(asha, ravi)) {
            parent(draft, "Dev", "1950-01-01", "\"2025-06-01\"");
        }

        // When / Then
        assertThat(plan(asha.draftId(), ravi.draftId()).get("payments").toString()).doesNotContain("HEALTH_PARENTS");
        parent(asha, "Meena", "1955-03-01", "null");
        JsonNode payments = plan(asha.draftId(), ravi.draftId()).get("payments");
        assertThat(payments.at("/2/payment").asString()).isEqualTo("HEALTH_PARENTS");
        assertThat(payments.at("/2/parents/0/name").asString()).isEqualTo("Meena");
        assertThat(payments.at("/2/plainName").asString()).isNotBlank();
        assertThat(payments.at("/2/choices")).hasSize(2);

        // When both parents are shared
        parent(asha, "Raj", "1952-07-09", "null");
        parent(ravi, "Raj", "1952-07-09", "null");
        JsonNode both = plan(asha.draftId(), ravi.draftId()).get("payments");

        // Then — one payment covers both, so it is compared once
        assertThat(both).hasSize(payments.size());
        assertThat(both.at("/2/parents")).hasSize(2);
    }

    @Test
    void plan_whenOneDraftIsClosed_comparesNoPayment() {
        // Given
        String asha = person("Asha", "ABCDE1234F", ownHolderId(OWNER));
        String ravi = person("Ravi", "ABCDE1235F", holderId(OWNER, "Ravi"));
        assertThat(call(HttpMethod.POST, OWNER, "/drafts/" + ravi + "/status", "{\"status\":\"ARCHIVED\"}", null)
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        // When / Then
        assertThat(plan(asha, ravi).get("payments")).isEmpty();
    }

    @Test
    void plan_whenTheYearHasEnded_comparesNoPayment() {
        // Given
        Draft asha = draftFor("Asha", "ABCDE1234F", ownHolderId(OWNER), 2025);
        Draft ravi = draftFor("Ravi", "ABCDE1235F", holderId(OWNER, "Ravi"), 2025);

        // When / Then
        assertThat(plan(asha.draftId(), ravi.draftId()).get("payments")).isEmpty();
    }

    @Test
    void plan_whenAshaHasUsedHerUntaxedGains_pricesRaviFirstAndKeepsNothing() {
        // Given — each lot gains 2,62,950 after 250 deductible charges.
        String holder = holderId(OWNER, "Ravi");
        LocalDate bought = LocalDate.of(2025, 6, 2);
        trade(SHARE, TransactionType.BUY, 1000, 1000, bought);
        trade(SHARE, TransactionType.BUY, 1000, 1000, bought.plusDays(1));
        tradeFor(holder, SHARE, TransactionType.BUY, 1000, 1000, bought);
        String asha = person("Asha", "ABCDE1234F", ownHolderId(OWNER));
        String ravi = person("Ravi", "ABCDE1235F", holder);

        // When / Then — equal sales before either has sold
        JsonNode tie = compareSales(asha, ravi);
        assertThat(tie.get("best").isNull()).isTrue();
        assertThat(tie.get("says").asString()).contains("no difference");

        // When
        trade(SHARE, TransactionType.SELL, 1000, 1263.2, TODAY.minusDays(1));
        Map<String, String> before = stored();
        JsonNode sales = compareSales(asha, ravi);

        // Then — 13% of 1,37,950 for Ravi and of 2,62,950 for Asha, allowing for rounding.
        assertThat(sales.at("/best/draftId").asString()).isEqualTo(ravi);
        assertThat(sales.at("/choices/0/person/name").asString()).isEqualTo("Ravi");
        assertRupees(sales, "/choices/0/figures/saleValue", "1263200");
        assertRupees(sales, "/choices/0/figures/charges", "1325.59");
        near(sales, "/choices/0/figures/changeInTax", "17933.50");
        near(sales, "/choices/0/figures/leftInHand", "1243940.91");
        near(sales, "/choices/0/figures/billAsItStands", "620867");
        near(sales, "/choices/1/figures/changeInTax", "34183.50");
        assertThat(stored()).isEqualTo(before);
    }

    private static void near(JsonNode sales, String pointer, String expected) {
        assertThat(sales.at(pointer + "/amountInRupees").decimalValue().subtract(new BigDecimal(expected)).abs())
                .as(pointer).isLessThanOrEqualTo(BigDecimal.TEN);
    }

    @Test
    void plan_whenAgreementDraftsOrSalesAreInvalid_refusesTheRequest() {
        // Given
        String asha = person("Asha", "ABCDE1234F", ownHolderId(OWNER));
        String ravi = person("Ravi", "ABCDE1235F", holderId(OWNER, "Ravi"));
        List<String> drafts = List.of(asha, ravi);
        String route = "/families/plan";

        // When / Then
        refused(call(HttpMethod.POST, OWNER, route, JSON.writeValueAsString(Map.of("drafts", drafts)), null));
        refused(call(HttpMethod.POST, OWNER, route, JSON.writeValueAsString(Map.of("drafts", List.of(asha), "everyAdultAgrees", true)), null));
        for (var sales : List.of(List.of(saleFor(asha)), List.of(saleFor(asha), saleFor(asha)), List.of(saleFor(asha), saleFor("unknown")),
                List.of(saleFor(asha), Map.of("draftId", ravi, "sale", Map.of())))) {
            refused(call(HttpMethod.POST, OWNER, route, JSON.writeValueAsString(Map.of("drafts", drafts, "everyAdultAgrees", true,
                    "sales", sales)), null));
        }
        String valid = JSON.writeValueAsString(Map.of("drafts", drafts, "everyAdultAgrees", true, "sales", List.of(saleFor(asha), saleFor(ravi))));
        assertThat(refused(call(HttpMethod.POST, "stranger@example.com", route, valid, null)).at("/refusal/reason").asString())
                .isEqualTo("NO_SUCH_DRAFT");
    }
}
