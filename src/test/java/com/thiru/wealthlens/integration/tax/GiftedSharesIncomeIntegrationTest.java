package com.thiru.wealthlens.integration.tax;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/** Whose income the sale of gifted shares is (W-968): each has a salary of 24,00,000, billed 2,92,500 alone. */
class GiftedSharesIncomeIntegrationTest extends AbstractTriedSaleIntegrationTest {

    @Autowired
    private PortfolioService portfolio;

    private String person(String name, String pan, String holder) {
        ResponseEntity<String> profile = call(HttpMethod.POST, OWNER, "/profiles", """
                {"name": "%s", "pan": "%s", "kind": "INDIVIDUAL", "dateOfBirth": "1985-06-01", "residentialStatus": "RESIDENT",
                 "accountHolderId": "%s"}""".formatted(name, pan, holder), null);
        assertThat(profile.getStatusCode().is2xxSuccessful()).as(profile.getBody()).isTrue();
        ResponseEntity<String> made = call(HttpMethod.POST, OWNER, "/profiles/" + JSON.readTree(profile.getBody()).get("id").asString()
                + "/workspaces/2026/drafts", "{\"label\": \"Mine\"}", null);
        String id = JSON.readTree(made.getBody()).get("id").asString();
        patch(id, "\"rev-0\"", """
                [{"op": "add", "path": "/entered/employments/-", "value": {
                  "components": [{"code": {"value": "BASIC"}, "annualAmount": {"amountInRupees": 2400000}}],
                  "termsIncludeDearnessAllowance": false, "employerKind": "OTHER",
                  "dearnessAllowanceCountsForRetirement": false, "companyEmployer": null}},
                 {"op": "replace", "path": "/filing/dueDate", "value": "2027-07-31"}]""");
        return id;
    }

    private ResponseEntity<String> portfolioCall(String caller, HttpMethod method, String path, Map<String, ?> body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(caller));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(URI.create(serverUrl + "/api/v1/me/portfolio" + path), method, new HttpEntity<>(body, headers), String.class);
    }

    /** 1,000 shares given on 1-6-2026, two months after they were bought at 1,000 each; the gift's own entry. */
    private String gift(String giver, String receiver) {
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT);
        ResponseEntity<String> given = portfolioCall(OWNER, HttpMethod.POST, "/movements", Map.ofEntries(Map.entry("brokerName", "ZERODHA"),
                Map.entry("assetType", "EQUITY"), Map.entry("stockCode", SHARE), Map.entry("stockName", SHARE), Map.entry("isin", isinFor(SHARE)),
                Map.entry("direction", "DEBIT"), Map.entry("reasonCode", "GIFT"), Map.entry("quantity", 1000),
                Map.entry("movementDate", "2026-06-01"), Map.entry("accountHolderId", giver), Map.entry("counterpartyHolderId", receiver)));
        assertThat(given.getStatusCode()).as(given.getBody()).isEqualTo(HttpStatus.CREATED);
        return JSON.readTree(given.getBody()).get("id").asString();
    }

    private void sellAs(String holder, BrokerName broker, double price) {
        AssetRequest sale = new AssetRequest();
        sale.setStockCode(SHARE);
        sale.setStockName(SHARE);
        sale.setExchangeName("NSE");
        sale.setBrokerName(broker);
        sale.setAssetType(AssetType.EQUITY);
        sale.setTransactionType(TransactionType.SELL);
        sale.setQuantity(1000d);
        sale.setPrice(price);
        sale.setTransactionDate(TODAY);
        sale.setAccountHolderId(holder);
        portfolio.addTransactionV2(UserMail.from(OWNER), sale);
    }

    private ResponseEntity<String> answer(String caller, String gift, String relationship) {
        return portfolioCall(caller, HttpMethod.PUT, "/movements/" + gift + "/relationship", Map.of("relationship", relationship));
    }

    private JsonNode family(String... drafts) {
        ResponseEntity<String> answered = call(HttpMethod.POST, OWNER, "/families/year", "{\"everyAdultAgrees\": true, \"drafts\": [\""
                + String.join("\",\"", drafts) + "\"]}", null);
        assertThat(answered.getStatusCode()).as(answered.getBody()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(answered.getBody());
    }

    private static void assertBills(JsonNode view, String giver, String receiver) {
        assertRupees(view, "/people/0/year/asItStands/bill", giver);
        assertRupees(view, "/people/1/year/asItStands/bill", receiver);
        assertRupees(view, "/billAsItStands", "639693.60");
    }

    @Test
    void year_whenGiftedSharesAreSoldAtAGain_countsTheGainOnceForWhomTheAnswerSays() {
        // Given — a short-term gain of 2,62,950: 20 % and cess on it is 54,693.60
        String giver = ownHolderId(OWNER);
        String receiver = holderId(OWNER, "Ravi");
        String gift = gift(giver, receiver);
        sellAs(receiver, BrokerName.ZERODHA, 1263.2);
        String givers = person("Asha", "ABCDE1234F", giver);
        String receivers = person("Ravi", "ABCDE1235F", receiver);

        // When / Then — unanswered, the seller's, and the view says so
        JsonNode unanswered = family(givers, receivers);
        assertBills(unanswered, "292500", "347193.60");
        assertThat(unanswered.at("/people/0/giftedSales/0/giftId").asString()).isEqualTo(gift);
        assertThat(unanswered.at("/people/0/giftedSales/0/says").asString()).contains("may be wrong");

        // When / Then — a spouse's or a son's wife's is the giver's
        for (String relation : List.of("SPOUSE", "SONS_WIFE")) {
            assertThat(answer(OWNER, gift, relation).getStatusCode()).isEqualTo(HttpStatus.OK);
            JsonNode answered = family(givers, receivers);
            assertBills(answered, "347193.60", "292500");
            assertThat(answered.at("/people/1/giftedSales/0/countedForHolderId").asString()).isEqualTo(giver);
        }

        // When / Then — anyone else's is their own
        answer(OWNER, gift, "OTHER");
        assertBills(family(givers, receivers), "292500", "347193.60");
    }

    @Test
    void year_whenGiftedSharesAreSoldAtALoss_theLossIsTheGivers() {
        // Given
        String giver = ownHolderId(OWNER);
        String receiver = holderId(OWNER, "Ravi");
        String gift = gift(giver, receiver);
        sellAs(receiver, BrokerName.ZERODHA, 700);

        // When
        answer(OWNER, gift, "SPOUSE");
        JsonNode view = family(person("Asha", "ABCDE1234F", giver), person("Ravi", "ABCDE1235F", receiver));

        // Then
        assertThat(view.at("/people/0/losses")).hasSize(1);
        assertThat(view.at("/people/1/losses")).isEmpty();
    }

    @Test
    void year_whenGiftedSharesMovedToAnotherBrokerBeforeTheSale_theLossIsStillTheGivers() {
        // Given
        String giver = ownHolderId(OWNER);
        String receiver = holderId(OWNER, "Ravi");
        String gift = gift(giver, receiver);
        ResponseEntity<String> moved = portfolioCall(OWNER, HttpMethod.POST, "/custody-transfers", Map.of("accountHolderId", receiver,
                "fromBroker", "ZERODHA", "toBroker", "UPSTOX", "assetType", "EQUITY", "stockCode", SHARE, "stockName", SHARE,
                "isin", isinFor(SHARE), "quantity", 1000, "transferDate", "2026-07-01"));
        assertThat(moved.getStatusCode().is2xxSuccessful()).as(moved.getBody()).isTrue();
        sellAs(receiver, BrokerName.UPSTOX, 700);

        // When
        answer(OWNER, gift, "SPOUSE");
        JsonNode view = family(person("Asha", "ABCDE1234F", giver), person("Ravi", "ABCDE1235F", receiver));

        // Then
        assertThat(view.at("/people/0/losses")).hasSize(1);
        assertThat(view.at("/people/1/losses")).isEmpty();
    }

    @Test
    void whatIfSold_whenTheSharesWereASpousesGift_refusesForTheReceiver() {
        // Given
        String giver = ownHolderId(OWNER);
        String receiver = holderId(OWNER, "Ravi");
        String gift = gift(giver, receiver);
        String receivers = person("Ravi", "ABCDE1235F", receiver);
        String sale = "{\"stockCode\": \"" + SHARE + "\", \"brokerName\": \"ZERODHA\", \"exchangeName\": \"NSE\", \"quantity\": 1000, \"price\": 1263.2}";
        assertThat(call(HttpMethod.POST, OWNER, "/drafts/" + receivers + "/sale-what-if", sale, "\"rev-1\"").getStatusCode()).isEqualTo(HttpStatus.OK);

        // When
        answer(OWNER, gift, "SPOUSE");

        // Then
        assertThat(refused(call(HttpMethod.POST, OWNER, "/drafts/" + receivers + "/sale-what-if", sale, "\"rev-1\"")).get("detail").asString())
                .contains("giver's tax");
    }

    @Test
    void stateRelationship_whenNotThisLoginsOrNotAGiftToAHolder_expected400() {
        // Given
        String gift = gift(ownHolderId(OWNER), holderId(OWNER, "Ravi"));

        // When / Then
        assertThat(refused(answer("stranger@example.com", gift, "SPOUSE")).at("/refusal/reason").asString()).isEqualTo("NOT_ON_FILE");
        ResponseEntity<String> opened = portfolioCall(OWNER, HttpMethod.POST, "/movements", Map.of("brokerName", "UPSTOX", "assetType", "EQUITY",
                "stockCode", SHARE, "stockName", SHARE, "isin", isinFor(SHARE), "direction", "CREDIT", "reasonCode", "IPO_CREDIT",
                "quantity", 10, "movementDate", "2026-06-01", "unitCost", 100));
        assertThat(opened.getStatusCode()).as(opened.getBody()).isEqualTo(HttpStatus.CREATED);
        assertThat(refused(answer(OWNER, JSON.readTree(opened.getBody()).get("id").asString(), "SPOUSE")).at("/refusal/reason").asString())
                .isEqualTo("NOT_A_GIFT_BETWEEN_HOLDERS");
    }

    @Test
    void plan_whenASpousesGiftCannotBePriced_keepsTheRefusalAfterTheOtherSale() {
        // Given
        String giver = ownHolderId(OWNER);
        String receiver = holderId(OWNER, "Ravi");
        assertThat(answer(OWNER, gift(giver, receiver), "SPOUSE").getStatusCode()).isEqualTo(HttpStatus.OK);
        trade(SHARE, TransactionType.BUY, 1000, 1000, BOUGHT.plusDays(1));
        String ravi = person("Ravi", "ABCDE1235F", receiver);
        String asha = person("Asha", "ABCDE1234F", giver);

        // When
        JsonNode sales = compareSales(ravi, asha);

        // Then
        assertThat(sales.at("/choices/0/person/name").asString()).isEqualTo("Asha");
        assertRupees(sales, "/choices/0/figures/saleValue", "1263200");
        assertThat(sales.at("/choices/1/person/name").asString()).isEqualTo("Ravi");
        assertThat(sales.at("/choices/1/refusal").asString()).contains("giver's tax");
        assertThat(sales.get("best").isNull()).isTrue();
    }
}
