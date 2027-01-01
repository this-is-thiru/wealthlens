package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/** Several people's year read together (W-967), each with a salary of 24,00,000, billed 2,92,500 alone. */
class FamilyYearIntegrationTest extends AbstractTriedSaleIntegrationTest {

    private record Parent(String profileId, String draftId) {
    }

    private String person(String name, String pan, String holder) {
        return parent(name, pan, holder).draftId();
    }

    private Parent parent(String name, String pan, String holder) {
        ResponseEntity<String> profile = call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "%s", "pan": "%s", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01", "residentialStatus": "RESIDENT",
                 "accountHolderId": "%s"}""".formatted(name, pan, holder), null);
        assertThat(profile.getStatusCode().is2xxSuccessful()).as(profile.getBody()).isTrue();
        String profileId = JSON.readTree(profile.getBody()).get("id").asString();
        ResponseEntity<String> made = call(HttpMethod.POST, OWNER, "/profiles/" + profileId
                + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        String id = JSON.readTree(made.getBody()).get("id").asString();
        patch(id, "\"rev-0\"", """
                [{"op": "add", "path": "/entered/employments/-", "value": {
                  "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 2400000}}],
                  "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
                  "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
                 {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"}]""");
        return new Parent(profileId, id);
    }

    private ResponseEntity<String> asked(String caller, boolean agreed, String... drafts) {
        return call(HttpMethod.POST, caller, "/families/year", "{\"everyAdultAgrees\": " + agreed + ", \"drafts\": ["
                + Arrays.stream(drafts).map(draft -> "\"" + draft + "\"").collect(Collectors.joining(",")) + "]}", null);
    }

    private String addChild(Parent parent) {
        return addChild(parent, "2015-03-01");
    }

    private String addChild(Parent parent, String born) {
        ResponseEntity<String> child = call(HttpMethod.POST, OWNER, "/profiles/" + parent.profileId() + "/family-members", """
                {"name":"Kiran","relationship":"CHILD","dateOfBirth":"%s","dependant":true}""".formatted(born), null);
        assertThat(child.getStatusCode().is2xxSuccessful()).as(child.getBody()).isTrue();
        return JSON.readTree(child.getBody()).get("id").asString();
    }

    private void includeInterest(Parent parent, String child, String revision) {
        patch(parent.draftId(), revision, """
                [{"op":"add","path":"/entered/incomeOfOthers/-","value":{
                  "relation":"MINOR_CHILD","childMemberId":"%s","givenOn":null,
                  "item":{"kind":"OTHER_INTEREST","received":{"amountInRupees":60000},
                    "bankerCommission":{"amountInRupees":0},"interestExpense":{"amountInRupees":0},
                    "otherExpenditure":{"amountInRupees":0},"payableOutsideIndiaUntaxed":false,
                    "receivedOn":null,"taxDeducted":{"amountInRupees":0}}}}]""".formatted(child));
    }

    @Test
    void year_whenParentsShareAChild_comparesIncomeWithoutTheChildAndWarnsOnDoubleEntry() {
        // Given — Ravi earns 10,000 more before the 60,000 is included
        Parent asha = parent("Asha", "ABCDE1234F", ownHolderId(OWNER));
        Parent ravi = parent("Ravi", "ABCDE1235F", holderId(OWNER, "Ravi"));
        String child = addChild(ravi);
        includeInterest(asha, addChild(asha), "\"rev-1\"");
        patch(ravi.draftId(), "\"rev-1\"", """
                [{"op":"replace","path":"/entered/employments/0/components/0/annualAmount",
                  "value":{"amountInRupees":2410000}}]""");

        // When
        ResponseEntity<String> answered = asked(OWNER, true, asha.draftId(), ravi.draftId());

        // Then
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode view = JSON.readTree(answered.getBody());
        JsonNode entry = view.at("/people/0/incomeOfOthers/0");
        assertThat(entry.get("relation").asString()).isEqualTo("MINOR_CHILD");
        assertThat(entry.get("childName").asString()).isEqualTo("Kiran");
        assertRupees(entry, "/amount", "60000");
        assertRupees(view, "/people/0/year/asItStands/bill", "308100");
        assertThat(entry.get("says").asString()).contains("Ravi's draft", "higher without it");
        assertThat(view.at("/people/1/incomeOfOthers")).isEmpty();
        assertThat(refused(asked("stranger@example.com", true, asha.draftId(), ravi.draftId()))
                .at("/refusal/reason").asString()).isEqualTo("NO_SUCH_DRAFT");

        // When both enter the same child's income
        includeInterest(ravi, child, "\"rev-2\"");
        JsonNode twice = JSON.readTree(asked(OWNER, true, asha.draftId(), ravi.draftId()).getBody());

        // Then
        assertThat(twice.at("/people/0/incomeOfOthers/0/says").asString()).contains("counted twice", "only on Ravi's draft");
        assertThat(twice.at("/people/1/incomeOfOthers/0/says").asString()).contains("counted twice", "Asha's draft");
    }

    @Test
    void year_whenOnePersonHasSold_showsEachPersonsBillAndWhatIsUnusedAndKeepsNothing() {
        // Given — 1,000 units held since June 2025 gain 2,62,950 after charges
        trade(SHARE, TransactionType.BUY, 1000, 1000, LocalDate.of(2025, 6, 2));
        trade(SHARE, TransactionType.SELL, 1000, 1263.2, TODAY);
        String seller = person("Asha", "ABCDE1234F", ownHolderId(OWNER));
        String other = person("Ravi", "ABCDE1235F", holderId(OWNER, "Ravi"));
        Map<String, String> stored = stored();

        // When
        ResponseEntity<String> answered = asked(OWNER, true, seller, other);

        // Then — 12.5 % of the 1,37,950 over 1,25,000, with cess, is 17,933.50
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode view = JSON.readTree(answered.getBody());
        assertThat(view.get("taxYear").asString()).isEqualTo("2026-27");
        assertThat(view.at("/people/0/name").asString()).isEqualTo("Asha");
        assertRupees(view, "/people/0/year/asItStands/bill", "310433.50");
        assertRupees(view, "/people/1/year/asItStands/bill", "292500");
        assertRupees(view, "/billAsItStands", "602933.50");
        assertThat(view.at("/people/0/taxFreeGains")).hasSize(1);
        assertRupees(view, "/people/0/taxFreeGains/0/left", "0");
        assertRupees(view, "/people/1/taxFreeGains/0/left", "125000");
        assertRupees(view, "/people/1/taxFreeGains/0/limit", "125000");
        assertThat(stored()).isEqualTo(stored);
    }

    @Test
    void year_whenAPersonHasALoss_listsItUnderThemAlone() {
        // Given
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT);
        trade(SHARE, TransactionType.SELL, 1000, 700, TODAY);

        // When
        JsonNode view = JSON.readTree(asked(OWNER, true, person("Asha", "ABCDE1234F", ownHolderId(OWNER)),
                person("Ravi", "ABCDE1235F", holderId(OWNER, "Ravi"))).getBody());

        // Then
        assertRupees(view, "/people/0/losses/0/shortTerm", "300228.93");
        assertThat(view.at("/people/1/losses")).isEmpty();
    }

    @Test
    void year_whenAnAdultHasNotAgreedOrAPersonIsTwiceOrOneIsAnotherLogins_expected400() {
        // Given
        String one = person("Asha", "ABCDE1234F", ownHolderId(OWNER));
        String two = person("Ravi", "ABCDE1235F", holderId(OWNER, "Ravi"));

        // When / Then
        assertThat(refused(asked(OWNER, false, one, two)).get("detail").asString()).contains("each adult must have agreed");
        assertThat(refused(asked(OWNER, true, one, one)).get("detail").asString()).contains("the same person's");
        assertThat(refused(asked(OWNER, true, one)).get("detail").asString()).contains("drafts");
        assertThat(refused(asked("stranger@example.com", true, one, two)).at("/refusal/reason").asString()).isEqualTo("NO_SUCH_DRAFT");
    }

    private ResponseEntity<String> form(Parent parent) {
        return call(HttpMethod.POST, OWNER, "/drafts/" + parent.draftId() + "/itr-form",
                "{\"regime\":\"NEW_TAX_REGIME\",\"returnKind\":\"S263_1\"}", null);
    }

    @Test
    void chooseForm_whenChildInterestIsEntered_listsTheChildByName() {
        // Given
        Parent asha = parent("Asha", "ABCDE1234F", ownHolderId(OWNER));
        String child = addChild(asha);
        includeInterest(asha, child, "\"rev-1\"");

        // When
        ResponseEntity<String> response = form(asha);

        // Then
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode row = JSON.readTree(response.getBody()).at("/incomeOfOthers/0");
        assertThat(row.get("name").asString()).isEqualTo("Kiran");
        assertThat(row.get("childMemberId").asString()).isEqualTo(child);
        assertThat(row.get("head").asString()).isEqualTo("OTHER_SOURCES");
        assertRupees(row, "/amount", "60000");
    }

    @Test
    void chooseForm_whenChildIsAnAdultOnTheFirstDay_refusesWithTheDay() {
        // Given
        Parent asha = parent("Asha", "ABCDE1234F", ownHolderId(OWNER));
        includeInterest(asha, addChild(asha, "2008-04-01"), "\"rev-1\"");

        // When
        ResponseEntity<String> response = form(asha);

        // Then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(JSON.readTree(response.getBody()).get("detail").asString())
                .contains("This child became an adult on 2026-04-01. Leave out income received on or after that day.");
    }
}
