package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.tax.planning.gazette.GazetteLead;
import com.thiru.wealthlens.tax.planning.gazette.GazetteLeadRepository;
import com.thiru.wealthlens.tax.planning.jobs.JobFailure;
import com.thiru.wealthlens.tax.planning.jobs.JobFailureRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfileRepository;
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The seven lists that grow without bound answer a page (W-358c3b, D-861): Spring Data's `{"content", "page"}`, 50 by default, at
 * most 200. Each is read with three rows behind it, two to a page.
 */
class PaginationIntegrationTest extends AbstractIntegrationTest {

    private static final String USER = "pager@example.com";
    private static final String OWNER = "pager-admin@example.com";

    @Autowired
    private GazetteLeadRepository gazetteLeads;

    @Autowired
    private JobFailureRepository jobFailures;

    @Autowired
    private TaxpayerProfileRepository profiles;

    private ResponseEntity<String> call(HttpMethod method, String caller, String role, String path, String body, String ifMatch) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller, role));
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            headers.set(HttpHeaders.IF_MATCH, ifMatch);
        }
        return exchange(URI.create(serverUrl + path), method, new HttpEntity<>(body, headers),
                String.class);
    }

    private static JsonNode json(ResponseEntity<String> response) {
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        return JsonMapper.builder().build().readTree(response.getBody());
    }

    /** Page 0 of two holds two, page 1 the third, and the page says three in all. */
    private void pagesThree(HttpMethod method, String caller, String role, String path, String body) {
        String join = path.contains("?") ? "&" : "?";
        JsonNode first = json(call(method, caller, role, path + join + "size=2", body, null));
        JsonNode second = json(call(method, caller, role, path + join + "size=2&page=1", body, null));
        assertThat(first.get("content").size()).as(path).isEqualTo(2);
        assertThat(first.at("/page/totalElements").asLong()).as(path).isEqualTo(3);
        assertThat(first.at("/page/size").asInt()).as(path).isEqualTo(2);
        assertThat(second.get("content").size()).as(path).isEqualTo(1);
    }

    private void threeTransactions() {
        for (int day = 1; day <= 3; day++) {
            TransactionEntity transaction = new TransactionEntity();
            transaction.setId("T-" + day);
            transaction.setEmail(USER);
            transaction.setAccountHolderId(ownHolderId(USER));
            transaction.setStockCode("INFY");
            transaction.setStockName("INFY");
            transaction.setBrokerName(BrokerName.ZERODHA);
            transaction.setAssetType(AssetType.EQUITY);
            transaction.setQuantity(1.0);
            transaction.setTransactionType(TransactionType.BUY);
            transaction.setTransactionDate(LocalDate.of(2026, 1, day));
            saveTransaction(transaction);
        }
    }

    @Test
    void transactions_whenThreeAreHeld_answerAPageOfTwo() {
        // Given
        threeTransactions();

        // When / Then
        pagesThree(HttpMethod.GET, USER, "USER", "/api/v1/me/portfolio/transactions", null);
    }

    @Test
    void transactionSearch_whenThreeMatch_answersAPageOfTwo() {
        // Given
        threeTransactions();

        // When / Then
        pagesThree(HttpMethod.POST, USER, "USER", "/api/v1/me/portfolio/transactions/search", "{\"queryFilters\": []}");
    }

    @Test
    void chargeHistory_whenThreeTradesWerePriced_answersAPageOfTwo() {
        // Given
        for (int day = 1; day <= 3; day++) {
            UserChargeEntity charge = new UserChargeEntity();
            charge.setEmail(USER);
            charge.setAccountHolderId(ownHolderId(USER));
            charge.setTransactionId("T-" + day);
            charge.setStockCode("INFY");
            charge.setAssetType(AssetType.EQUITY);
            charge.setTransactionDate(LocalDate.of(2026, 1, day));
            userChargeRepository.save(charge);
        }

        // When / Then
        pagesThree(HttpMethod.GET, USER, "USER", "/api/v1/me/charges/user-charges", null);

        // Then — the list and its totals bind the same filter from the address (W-743)
        String filter = "?from=2026-01-02&to=2026-01-03&assetType=EQUITY&search=infy&accountHolderId=" + ownHolderId(USER);
        assertThat(json(call(HttpMethod.GET, USER, "USER", "/api/v1/me/charges/user-charges" + filter, null, null))
                .at("/page/totalElements").asInt()).isEqualTo(2);
        assertThat(json(call(HttpMethod.GET, USER, "USER", "/api/v1/me/charges/user-charges/totals" + filter, null, null))
                .get("charges").asInt()).isEqualTo(2);
        assertThat(json(call(HttpMethod.GET, USER, "USER", "/api/v1/me/charges/user-charges/totals?accountHolderId=nobody", null, null))
                .get("charges").asInt()).isZero();
    }

    @Test
    void corporateActions_whenThreeAreRecorded_answerAPageOfTwo() {
        // Given
        for (int day = 1; day <= 3; day++) {
            CorporateActionEntity action = new CorporateActionEntity();
            action.setStockCode("STOCK" + day);
            action.setStockName("STOCK" + day);
            action.setType(CorporateActionType.BONUS);
            action.setAssetType(AssetType.EQUITY);
            action.setRatio("1:1");
            action.setPriority(day);
            action.setRecordDate(LocalDate.of(2026, 1, day));
            corporateActionRepository.save(action);
        }

        // When / Then
        pagesThree(HttpMethod.GET, USER, "USER", "/api/v1/me/corporate-actions", null);
    }

    @Test
    void gazetteLeads_whenThreeWereFlagged_answerAPageOfTwo() {
        // Given
        for (int number = 1; number <= 3; number++) {
            GazetteLead lead = new GazetteLead();
            lead.setUrl("https://egazette.gov.in/" + number);
            lead.setYear(2026);
            lead.setNumber(number);
            lead.setMatchedTerms(List.of("Income-tax"));
            lead.setFoundAt(LocalDateTime.of(2026, 1, number, 9, 0));
            gazetteLeads.save(lead);
        }

        // When / Then
        pagesThree(HttpMethod.GET, OWNER, "SUPER_USER", "/api/v1/admin/tax/gazette-leads", null);
    }

    @Test
    void jobFailures_whenThreeAreOpen_answerAPageOfTwo() {
        // Given
        for (int number = 1; number <= 3; number++) {
            JobFailure failure = new JobFailure();
            failure.setJob("retention-purge");
            failure.setSubject("tax year 202" + number + "-2" + (number + 1));
            failure.setReason("no shipped pack");
            failure.setFailedAt(LocalDateTime.of(2026, 12, number, 9, 0));
            jobFailures.save(failure);
        }

        // When / Then
        pagesThree(HttpMethod.GET, OWNER, "SUPER_USER", "/api/v1/admin/tax/jobs/failures", null);
    }

    private String profile() {
        call(HttpMethod.POST, USER, "USER", "/api/v1/me/tax/profiles", """
                {"name": "Self", "pan": "ABCDE1234F", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01",
                 "residentialStatus": "RESIDENT"}""", null);
        return profiles.findAll().getFirst().getId();
    }

    private String draft(String profileId, String label) {
        String draftId = json(call(HttpMethod.POST, USER, "USER", "/api/v1/me/tax/profiles/" + profileId + "/workspaces/2026/drafts",
                "{\"label\": \"" + label + "\"}", null)).get("id").asString();
        json(call(HttpMethod.PATCH, USER, "USER", "/api/v1/me/tax/drafts/" + draftId, """
                [{"op": "add", "path": "/entered/employments/-", "value": {
                  "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 175000}}],
                  "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
                  "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
                 {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"}]""", "\"rev-0\""));
        return draftId;
    }

    @Test
    void computations_whenThreeAreStored_answerAPageOfTwo() {
        // Given — three drafts, each computed once
        String profileId = profile();
        for (String label : List.of("One", "Two", "Three")) {
            json(call(HttpMethod.POST, USER, "USER", "/api/v1/me/tax/drafts/" + draft(profileId, label) + "/compute",
                    "{\"regime\": \"NEW_TAX_REGIME\"}", null));
        }

        // When / Then
        pagesThree(HttpMethod.GET, USER, "USER", "/api/v1/me/tax/profiles/" + profileId + "/computations", null);
    }

    @Test
    void revisions_whenADraftWasEditedTwice_answerAPageOfTwo() {
        // Given — revision 0 at creation, 1 and 2 from two edits
        String draftId = draft(profile(), "Mine");
        json(call(HttpMethod.PATCH, USER, "USER", "/api/v1/me/tax/drafts/" + draftId,
                "[{\"op\": \"replace\", \"path\": \"/filing/dueDate\", \"value\": \"2027-08-31\"}]", "\"rev-1\""));

        // When / Then
        pagesThree(HttpMethod.GET, USER, "USER", "/api/v1/me/tax/drafts/" + draftId + "/revisions", null);

        // Then — the latest save first, each with its time in UTC (W-744)
        JsonNode saves = json(call(HttpMethod.GET, USER, "USER", "/api/v1/me/tax/drafts/" + draftId + "/revisions", null, null)).get("content");
        assertThat(saves).extracting(save -> save.get("revisionNumber").asInt()).containsExactly(2, 1, 0);
        assertThat(saves).allSatisfy(save -> assertThat(save.get("savedAt").asString()).matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ"));
    }

    @Test
    void page_whenAskedForMoreThanTwoHundred_isCutToTwoHundred() {
        // Given
        threeTransactions();

        // When
        JsonNode page = json(call(HttpMethod.GET, USER, "USER", "/api/v1/me/portfolio/transactions?size=1000", null, null));

        // Then — Spring caps the size at max-page-size (D-861 C2a)
        assertThat(page.at("/page/size").asInt()).isEqualTo(200);
        assertThat(page.get("content").size()).isEqualTo(3);
    }
}
