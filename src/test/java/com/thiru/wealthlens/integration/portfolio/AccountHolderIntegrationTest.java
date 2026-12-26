package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.AccountHolderRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.importing.entity.BrokerImportStartEntity;
import com.thiru.wealthlens.portfolio.importing.repository.BrokerImportStartRepository;
import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The account holder routes, and the rows a rename or merge moves (W-502a, D-1273). */
class AccountHolderIntegrationTest extends AbstractIntegrationTest {

    /** The codes these tests trade, so each trade carries an ISIN (W-522). */
    @BeforeEach
    void registerTheTradedIsins() {
        registerIsins("INFY");
    }

    private static final String OWNER = "holders@example.com";
    private static final String OTHER = "holders-other@example.com";
    private static final String ROUTE = "/api/v1/me/portfolio/account-holders";

    @Autowired
    private AccountHolderRepository accountHolderRepository;

    @Autowired
    private BrokerImportStartRepository brokerImportStartRepository;

    @Autowired
    private SecurityMovementRepository securityMovementRepository;

    private ResponseEntity<String> call(String email, HttpMethod method, String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(generateToken(email));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(URI.create(serverUrl + path), method, new HttpEntity<>(body, headers),
                String.class);
    }

    private static void ok(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
    }

    private static JsonNode json(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        return JsonMapper.builder().build().readTree(response.getBody());
    }

    private String register(String name) {
        return json(call(OWNER, HttpMethod.POST, ROUTE, Map.of("name", name))).get("id").asString();
    }

    private Map<String, Object> buy(double quantity) {
        Map<String, Object> body = new HashMap<>();
        body.put("stockCode", "INFY");
        body.put("stockName", "Infosys");
        body.put("exchangeName", "NSE");
        body.put("brokerName", "ZERODHA");
        body.put("assetType", "EQUITY");
        body.put("transactionType", "BUY");
        body.put("price", 100.0);
        body.put("quantity", quantity);
        body.put("transactionDate", "2026-01-05");
        return body;
    }

    private List<AssetEntity> lots() {
        return portfolioRepository.findAll().stream().filter(lot -> OWNER.equals(lot.getEmail())).toList();
    }

    @Test
    void holders_whenTheLoginHasNoneYet_answersItsOwnCalledSelf() {
        // When
        JsonNode holders = json(call(OWNER, HttpMethod.GET, ROUTE, null));

        // Then
        assertThat(holders.size()).isEqualTo(1);
        assertThat(holders.get(0).get("name").asString()).isEqualTo("Self");
        assertThat(holders.get(0).get("own").asBoolean()).isTrue();
    }

    @Test
    void register_whenTheNameDiffersOnlyInCaseAndSpacing_answers400() {
        // Given
        register("Ravi Kumar");

        // When
        ResponseEntity<String> again = call(OWNER, HttpMethod.POST, ROUTE, Map.of("name", "  ravi   KUMAR"));

        // Then
        assertThat(again.getStatusCode().value()).isEqualTo(400);
        assertThat(again.getBody()).contains("This account already has an account holder of that name");
        assertThat(accountHolderRepository.findByEmail(OWNER)).hasSize(2);
    }

    @Test
    void addTransactionV2_whenTheBodyNamesItsHolderByName_answers400AndStoresNothing() {
        // Given — the field trades named their holder by before W-502a
        Map<String, Object> body = buy(10.0);
        body.put("accountHolder", "Self");

        // When
        ResponseEntity<String> refused = call(OWNER, HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", body);

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("A trade names its account holder by accountHolderId, not by name");
        assertThat(lots()).isEmpty();
    }

    @Test
    void addTransactionV2_whenTheBodyNamesAnAccountType_answers400AndStoresNothing() {
        // Given — the field trades were sorted by before W-505b
        Map<String, Object> body = buy(10.0);
        body.put("accountType", "OUTSOURCED");

        // When
        ResponseEntity<String> refused = call(OWNER, HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", body);

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("A trade belongs to the holder its accountHolderId names; the account type is no longer taken");
        assertThat(lots()).isEmpty();
    }

    @Test
    void addTransactionV2_whenTheHolderIsAnotherLogins_answers400AndStoresNothing() {
        // Given
        String theirs = holderId(OTHER, "Ravi");
        Map<String, Object> body = buy(10.0);
        body.put("accountHolderId", theirs);

        // When
        ResponseEntity<String> refused = call(OWNER, HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", body);

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("No account holder of this account has that id");
        assertThat(lots()).isEmpty();
    }

    @Test
    void rename_whenAHolderHoldsRows_answersTheNewNameOnEachAndRewritesNoRow() {
        // Given — a lot, its trade and a demat account of Ravi's
        String ravi = register("Ravi");
        Map<String, Object> body = buy(10.0);
        body.put("accountHolderId", ravi);
        ok(call(OWNER, HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", body));
        ok(call(OWNER, HttpMethod.POST, "/api/v1/me/charges/charge-accounts", Map.of("accountHolderId", ravi, "brokerName", "ZERODHA",
                "dematAccountId", "1208160000000001", "amcFrequency", "ANNUALLY")));

        // When
        JsonNode renamed = json(call(OWNER, HttpMethod.PUT, ROUTE + "/" + ravi, Map.of("name", "Ravi Kumar")));

        // Then — same id on the row, and every answer reads the register's new name (W-502b)
        assertThat(renamed.get("id").asString()).isEqualTo(ravi);
        assertThat(lots()).extracting(AssetEntity::getAccountHolderId).containsExactly(ravi);
        assertThat(json(call(OWNER, HttpMethod.GET, "/api/v1/me/portfolio/stocks", null)).get(0).get("accountHolder").asString())
                .isEqualTo("Ravi Kumar");
        assertThat(json(call(OWNER, HttpMethod.GET, "/api/v1/me/portfolio/transactions", null)).get("content").get(0).get("accountHolder")
                .asString()).isEqualTo("Ravi Kumar");
        assertThat(json(call(OWNER, HttpMethod.GET, "/api/v1/me/charges/charge-accounts", null)).get(0).get("accountHolder").asString())
                .isEqualTo("Ravi Kumar");
    }

    @Test
    void merge_whenTwoHoldersAreOnePerson_movesTheLotsAndRemovesTheMergedHolder() {
        // Given — 10 under "Me" registered by mistake, 5 under the login's own
        String mistaken = register("Me");
        Map<String, Object> mine = buy(10.0);
        mine.put("accountHolderId", mistaken);
        ok(call(OWNER, HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", mine));
        ok(call(OWNER, HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", buy(5.0)));
        String own = ownHolderId(OWNER);

        // When
        JsonNode into = json(call(OWNER, HttpMethod.POST, ROUTE + "/" + mistaken + "/merge", Map.of("intoId", own)));

        // Then — both lots the own holder's, 15 in all, and "Me" gone
        assertThat(into.get("id").asString()).isEqualTo(own);
        assertThat(lots()).extracting(AssetEntity::getAccountHolderId).containsOnly(own);
        assertThat(lots().stream().mapToDouble(AssetEntity::getQuantity).sum()).isEqualTo(15.0);
        assertThat(accountHolderRepository.findByIdAndEmail(mistaken, OWNER)).isEmpty();
    }

    @Test
    void merge_whenTheMergedHolderHasAnIpoCredit_movesTheMovementAndKeepsTheLot() {
        // Given — 10 INFY credited by IPO to "Me" (W-574)
        String mistaken = register("Me");
        Map<String, Object> movement = new HashMap<>();
        movement.put("accountHolderId", mistaken);
        movement.put("brokerName", "ZERODHA");
        movement.put("assetType", "EQUITY");
        movement.put("stockCode", "INFY");
        movement.put("stockName", "Infosys");
        movement.put("isin", isinFor("INFY"));
        movement.put("direction", "CREDIT");
        movement.put("reasonCode", "IPO_CREDIT");
        movement.put("quantity", 10.0);
        movement.put("movementDate", "2025-01-05");
        movement.put("unitCost", 100.0);
        ResponseEntity<String> posted = call(OWNER, HttpMethod.POST, "/api/v1/me/portfolio/movements", movement);
        assertThat(posted.getStatusCode().value()).as(posted.getBody()).isEqualTo(201);
        String own = ownHolderId(OWNER);

        // When
        ok(call(OWNER, HttpMethod.POST, ROUTE + "/" + mistaken + "/merge", Map.of("intoId", own)));

        // Then — the movement and its lot name the own holder
        assertThat(securityMovementRepository.findByEmail(OWNER)).singleElement()
                .satisfies(row -> assertThat(row.getAccountHolderId()).isEqualTo(own));
        assertThat(lots()).singleElement().satisfies(lot -> {
            assertThat(lot.getAccountHolderId()).isEqualTo(own);
            assertThat(lot.getQuantity()).isEqualTo(10.0);
        });
    }

    @Test
    void merge_whenRunAgain_answers400AndChangesNothing() {
        // Given
        String mistaken = register("Me");
        String own = ownHolderId(OWNER);
        json(call(OWNER, HttpMethod.POST, ROUTE + "/" + mistaken + "/merge", Map.of("intoId", own)));

        // When
        ResponseEntity<String> again = call(OWNER, HttpMethod.POST, ROUTE + "/" + mistaken + "/merge", Map.of("intoId", own));

        // Then
        assertThat(again.getStatusCode().value()).isEqualTo(400);
        assertThat(accountHolderRepository.findByEmail(OWNER)).hasSize(1);
    }

    @Test
    void merge_whenBothHoldersHaveAnImportStartAtOneBroker_answers400AndMovesNothing() {
        // Given
        String ravi = register("Ravi");
        String own = ownHolderId(OWNER);
        ok(call(OWNER, HttpMethod.PUT, "/api/v1/me/portfolio/broker-import-starts",
                Map.of("brokerName", "ZERODHA", "accountHolderId", ravi, "startsOn", "2025-04-01")));
        ok(call(OWNER, HttpMethod.PUT, "/api/v1/me/portfolio/broker-import-starts",
                Map.of("brokerName", "ZERODHA", "startsOn", "2025-05-01")));

        // When
        ResponseEntity<String> refused = call(OWNER, HttpMethod.POST, ROUTE + "/" + ravi + "/merge", Map.of("intoId", own));

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("Both holders have an import start for [ZERODHA]");
        assertThat(brokerImportStartRepository.findByEmailAndAccountHolderId(OWNER, ravi))
                .extracting(BrokerImportStartEntity::getAccountHolderId).containsExactly(ravi);
    }

    @Test
    void previewMerge_whenTheHolderHasRecords_countsWhatMovesAndWhatStaysAndMovesNothing() {
        // Given — "Me" bought 10 and sold 4 in 2025-26
        String mistaken = register("Me");
        String own = ownHolderId(OWNER);
        Map<String, Object> bought = buy(10.0);
        bought.put("accountHolderId", mistaken);
        ok(call(OWNER, HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", bought));
        Map<String, Object> sold = buy(4.0);
        sold.put("accountHolderId", mistaken);
        sold.put("transactionType", "SELL");
        sold.put("transactionDate", "2026-01-20");
        ok(call(OWNER, HttpMethod.POST, "/api/v1/me/portfolio/transaction/v2", sold));

        // When
        JsonNode effect = json(call(OWNER, HttpMethod.POST, ROUTE + "/" + mistaken + "/merge/preview", Map.of("intoId", own)));

        // Then
        assertThat(effect.get("mergedId").asString()).isEqualTo(mistaken);
        assertThat(effect.get("intoId").asString()).isEqualTo(own);
        assertThat(effect.at("/moved/lots").asLong()).isEqualTo(1L);
        assertThat(effect.at("/moved/transactions").asLong()).isEqualTo(2L);
        assertThat(effect.at("/moved/tradeOutcomes").asLong()).isEqualTo(1L);
        assertThat(effect.at("/leftBehind/profitAndLossYears").asLong()).isEqualTo(1L);
        assertThat(lots()).extracting(AssetEntity::getAccountHolderId).containsOnly(mistaken);
        assertThat(accountHolderRepository.findByIdAndEmail(mistaken, OWNER)).isPresent();
    }

    @Test
    void previewMerge_whenBothHoldersHaveAnImportStartAtOneBroker_isRefusedAsTheMergeIs() {
        // Given
        String ravi = register("Ravi");
        Map<String, String> into = Map.of("intoId", ownHolderId(OWNER));
        ok(call(OWNER, HttpMethod.PUT, "/api/v1/me/portfolio/broker-import-starts",
                Map.of("brokerName", "ZERODHA", "accountHolderId", ravi, "startsOn", "2025-04-01")));
        ok(call(OWNER, HttpMethod.PUT, "/api/v1/me/portfolio/broker-import-starts",
                Map.of("brokerName", "ZERODHA", "startsOn", "2025-05-01")));

        // When
        ResponseEntity<String> preview = call(OWNER, HttpMethod.POST, ROUTE + "/" + ravi + "/merge/preview", into);

        // Then
        assertThat(preview.getStatusCode().value()).isEqualTo(400);
        JsonMapper json = JsonMapper.builder().build();
        assertThat(json.readTree(preview.getBody()).get("detail"))
                .isEqualTo(json.readTree(call(OWNER, HttpMethod.POST, ROUTE + "/" + ravi + "/merge", into).getBody()).get("detail"));
    }

    @Test
    void merge_whenTheOwnHolderIsMerged_answers400() {
        // Given
        String ravi = register("Ravi");

        // When
        ResponseEntity<String> refused = call(OWNER, HttpMethod.POST, ROUTE + "/" + ownHolderId(OWNER) + "/merge",
                Map.of("intoId", ravi));

        // Then
        assertThat(refused.getStatusCode().value()).isEqualTo(400);
        assertThat(refused.getBody()).contains("The account's own holder cannot be merged into another");
    }
}
