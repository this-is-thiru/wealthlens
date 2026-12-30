package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.StagedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.StagedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import java.net.URI;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The staged corporate-action review queue (W-540q1): listing by status, promoting through the recorded-action service
 * without performing it, rejecting with a note, idempotent source key, and admin-only access.
 */
class StagedCorporateActionIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "staged-ca-admin@example.com";
    private static final String USER = "staged-ca-user@example.com";
    private static final String ROUTE = "/api/v1/admin/corporate-actions/staged";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private StagedCorporateActionRepository stagedCorporateActionRepository;

    @Autowired
    private InstrumentAliasService instrumentAliasService;

    @Test
    void staged_whenListedByStatus_answersOnlyThatStatusNewestExDateFirst() {
        // Given — two pending rows of different ex-dates and one already promoted
        stagedCorporateActionRepository.save(row("staged-a", "ACME", "NSE", LocalDate.of(2025, 5, 10), "Bonus 1:1",
                StagedCorporateActionStatus.PENDING_REVIEW));
        stagedCorporateActionRepository.save(row("staged-b", "BETA", "BSE", LocalDate.of(2025, 6, 1), "Split 2:1",
                StagedCorporateActionStatus.PENDING_REVIEW));
        stagedCorporateActionRepository.save(row("staged-c", "GAMMA", "NSE", LocalDate.of(2025, 7, 1), "Buyback",
                StagedCorporateActionStatus.PROMOTED));

        // When
        ResponseEntity<String> response = call(HttpMethod.GET, ROUTE + "?status=PENDING_REVIEW", "SUPER_USER", null);

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode page = JSON.readTree(response.getBody());
        JsonNode content = page.get("content");
        assertThat(content.size()).isEqualTo(2);
        assertThat(content.get(0).get("id").asString()).isEqualTo("staged-b");
        assertThat(content.get(1).get("id").asString()).isEqualTo("staged-a");
        assertThat(content.get(0).get("sourceExchange").asString()).isEqualTo("BSE");
        assertThat(content.get(0).get("rawPurpose").asString()).isEqualTo("Split 2:1");
        assertThat(page.get("page").get("totalElements").asInt()).isEqualTo(2);

        // And no status filter answers every status
        JsonNode all = JSON.readTree(call(HttpMethod.GET, ROUTE, "SUPER_USER", null).getBody());
        assertThat(all.get("content").size()).isEqualTo(3);
    }

    @Test
    void staged_whenNarrowed_keepsTheRowsThatMatchEveryPartGiven() {
        // Given
        StagedCorporateActionEntity bonus = row("staged-a", "ACME", "NSE", LocalDate.of(2025, 5, 10), "Bonus 1:1", StagedCorporateActionStatus.PENDING_REVIEW);
        bonus.setIsin("INE000A01011");
        StagedCorporateActionEntity split = row("staged-b", "500200", "BSE", LocalDate.of(2025, 6, 1), "Split 2:1", StagedCorporateActionStatus.PENDING_REVIEW);
        split.setCompanyName("Acme Paints");
        split.setProposedType(CorporateActionType.STOCK_SPLIT);
        StagedCorporateActionEntity unread = row("staged-c", "GAMMA", "NSE", null, "100% bonus", StagedCorporateActionStatus.REJECTED);
        unread.setProposedType(null);
        stagedCorporateActionRepository.saveAll(List.of(bonus, split, unread));

        // When / Then
        assertThat(idsOf("?search=acme")).containsExactly("staged-b", "staged-a");
        assertThat(idsOf("?search=paints%20ACME")).containsExactly("staged-b");
        assertThat(idsOf("?search=ine000a")).containsExactly("staged-a");
        assertThat(idsOf("?search=bonus")).containsExactlyInAnyOrder("staged-a", "staged-c");
        assertThat(idsOf("?search=%25")).as("a per cent sign is itself, not any text").containsExactly("staged-c");
        assertThat(idsOf("?exchange=nse")).containsExactlyInAnyOrder("staged-a", "staged-c");
        assertThat(idsOf("?type=STOCK_SPLIT")).containsExactly("staged-b");
        assertThat(idsOf("?from=2025-05-10&to=2025-05-31")).containsExactly("staged-a");
        assertThat(idsOf("?from=2025-05-11&to=2025-06-01")).containsExactly("staged-b");
        assertThat(idsOf("?search=acme&status=PENDING_REVIEW&exchange=BSE")).containsExactly("staged-b");
        assertThat(idsOf("?search=acme&status=REJECTED")).isEmpty();
        ResponseEntity<String> oneEnd = call(HttpMethod.GET, ROUTE + "?from=2025-05-10", "SUPER_USER", null);
        assertThat(oneEnd.getStatusCode().value()).isEqualTo(400);
        assertThat(JSON.readTree(oneEnd.getBody()).at("/refusal/reason").asString()).isEqualTo("DAY_MISSING");
    }

    @Test
    void staged_whenNarrowedAndPaged_givesEachMatchOnceNewestExDateThenIdAndCountsOnlyMatches() {
        // Given — three matches, two of one day, and a newer row that does not match
        stagedCorporateActionRepository.saveAll(List.of(
                row("staged-2", "ACME", "NSE", LocalDate.of(2025, 5, 10), "Bonus 1:1", StagedCorporateActionStatus.PENDING_REVIEW),
                row("staged-1", "ACME", "BSE", LocalDate.of(2025, 5, 10), "Bonus 1:1", StagedCorporateActionStatus.PENDING_REVIEW),
                row("staged-3", "ACME", "NSE", LocalDate.of(2025, 6, 1), "Bonus 1:1", StagedCorporateActionStatus.PENDING_REVIEW),
                row("staged-4", "BETA", "NSE", LocalDate.of(2025, 7, 1), "Bonus 1:1", StagedCorporateActionStatus.PENDING_REVIEW)));

        // When / Then
        assertThat(idsOf("?search=acme&size=2&page=0")).containsExactly("staged-3", "staged-1");
        assertThat(idsOf("?search=acme&size=2&page=1")).containsExactly("staged-2");
        JsonNode page = JSON.readTree(call(HttpMethod.GET, ROUTE + "?search=acme&size=2", "SUPER_USER", null).getBody()).get("page");
        assertThat(page.get("totalElements").asInt()).isEqualTo(3);
    }

    private List<String> idsOf(String narrowedTo) {
        ResponseEntity<String> answered = call(HttpMethod.GET, ROUTE + narrowedTo, "SUPER_USER", null);
        assertThat(answered.getStatusCode().value()).as(answered.getBody()).isEqualTo(200);
        return JSON.readTree(answered.getBody()).get("content").valueStream().map(row -> row.get("id").asString()).toList();
    }

    @Test
    void promote_whenStagedRowIsPending_recordsActionWithoutPerformingIt() {
        // Given
        putOnFile();
        stagedCorporateActionRepository.save(row("staged-1", "ACME", "NSE", LocalDate.of(2025, 5, 10), "Bonus 1:1",
                StagedCorporateActionStatus.PENDING_REVIEW));

        // When
        ResponseEntity<String> response = call(HttpMethod.POST, ROUTE + "/staged-1/promote", "SUPER_USER", bonusBody());

        // Then — the staged row names the recorded action, which exists exactly once
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode answer = JSON.readTree(response.getBody());
        assertThat(answer.get("status").asString()).isEqualTo("PROMOTED");
        assertThat(answer.get("stockCode").asString()).isEqualTo("ACME");
        String actionId = answer.get("promotedActionId").asString();
        assertThat(actionId).isNotBlank();
        CorporateActionEntity recorded = corporateActionRepository.findById(actionId).orElseThrow();
        assertThat(recorded.getStockCode()).isEqualTo("ACME");
        assertThat(recorded.getType()).isEqualTo(CorporateActionType.BONUS);
        assertThat(recorded.getRatio()).isEqualTo("1:1");
        StagedCorporateActionEntity stored = stagedCorporateActionRepository.findById("staged-1").orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(StagedCorporateActionStatus.PROMOTED);
        assertThat(stored.getPromotedActionId()).isEqualTo(actionId);

        // And nothing was performed: no applied-action ledger row
        assertThat(appliedCorporateActionRepository.findAll()).isEmpty();

        // And promoting the same row again is refused without recording a second action
        ResponseEntity<String> again = call(HttpMethod.POST, ROUTE + "/staged-1/promote", "SUPER_USER", bonusBody());
        assertThat(again.getStatusCode().value()).isEqualTo(400);
        assertThat(again.getBody()).contains("PROMOTED, not PENDING_REVIEW");
        assertThat(corporateActionRepository.findAll()).hasSize(1);
    }

    @Test
    void promote_whenReviewBodyIsRefused_answers400AndLeavesRowPending() {
        // Given — a bonus body with no record date, refused by the corporate-action service
        putOnFile();
        stagedCorporateActionRepository.save(row("staged-1", "ACME", "NSE", LocalDate.of(2025, 5, 10), "Bonus 1:1",
                StagedCorporateActionStatus.PENDING_REVIEW));
        Map<String, Object> invalid = bonusBody();
        invalid.remove("recordDate");

        // When
        ResponseEntity<String> response = call(HttpMethod.POST, ROUTE + "/staged-1/promote", "SUPER_USER", invalid);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).contains("Record date is invalid");
        assertThat(corporateActionRepository.findAll()).isEmpty();
        assertThat(stagedCorporateActionRepository.findById("staged-1").orElseThrow().getStatus())
                .isEqualTo(StagedCorporateActionStatus.PENDING_REVIEW);
    }

    @Test
    void promote_whenTwoPromotesRunAtOnce_recordsOneActionAndRefusesTheOtherAsAlreadyDecided() throws Exception {
        // Given — one pending row both callers promote at the same moment
        putOnFile();
        stagedCorporateActionRepository.saveAndFlush(row("staged-race", "ACME", "NSE", LocalDate.of(2025, 5, 10),
                "Bonus 1:1", StagedCorporateActionStatus.PENDING_REVIEW));
        ExecutorService threads = Executors.newFixedThreadPool(2);
        CyclicBarrier startTogether = new CyclicBarrier(2);
        Callable<ResponseEntity<String>> promote = () -> {
            startTogether.await(5, TimeUnit.SECONDS);
            return call(HttpMethod.POST, ROUTE + "/staged-race/promote", "SUPER_USER", bonusBody());
        };

        // When
        ResponseEntity<String> first;
        ResponseEntity<String> second;
        try {
            Future<ResponseEntity<String>> one = threads.submit(promote);
            Future<ResponseEntity<String>> two = threads.submit(promote);
            first = one.get(20, TimeUnit.SECONDS);
            second = two.get(20, TimeUnit.SECONDS);
        } finally {
            threads.shutdownNow();
        }

        // Then — one recorded the action; the other was refused after the row lock, and only one action exists
        assertThat(List.of(first.getStatusCode().value(), second.getStatusCode().value()))
                .containsExactlyInAnyOrder(200, 400);
        ResponseEntity<String> refused = first.getStatusCode().value() == 400 ? first : second;
        assertThat(refused.getBody()).contains("PROMOTED, not PENDING_REVIEW");
        assertThat(corporateActionRepository.findAll()).hasSize(1);
        assertThat(stagedCorporateActionRepository.findById("staged-race").orElseThrow().getStatus())
                .isEqualTo(StagedCorporateActionStatus.PROMOTED);
    }

    @Test
    void reject_whenStagedRowIsPending_marksItRejectedWithTheReviewNote() {
        // Given
        stagedCorporateActionRepository.save(row("staged-1", "ACME", "NSE", LocalDate.of(2025, 5, 10), "Bonus 1:1",
                StagedCorporateActionStatus.PENDING_REVIEW));

        // When
        ResponseEntity<String> response = call(HttpMethod.POST, ROUTE + "/staged-1/reject", "SUPER_USER",
                Map.of("reviewNote", "Not a structural action"));

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode answer = JSON.readTree(response.getBody());
        assertThat(answer.get("status").asString()).isEqualTo("REJECTED");
        assertThat(answer.get("reviewNote").asString()).isEqualTo("Not a structural action");
        StagedCorporateActionEntity stored = stagedCorporateActionRepository.findById("staged-1").orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(StagedCorporateActionStatus.REJECTED);
        assertThat(stored.getReviewNote()).isEqualTo("Not a structural action");
        assertThat(corporateActionRepository.findAll()).isEmpty();

        // And rejecting it again is refused, keeping the first note
        ResponseEntity<String> again = call(HttpMethod.POST, ROUTE + "/staged-1/reject", "SUPER_USER",
                Map.of("reviewNote", "Second note"));
        assertThat(again.getStatusCode().value()).isEqualTo(400);
        assertThat(again.getBody()).contains("REJECTED, not PENDING_REVIEW");
        assertThat(stagedCorporateActionRepository.findById("staged-1").orElseThrow().getReviewNote())
                .isEqualTo("Not a structural action");
    }

    @Test
    void staged_whenTheSameExchangeRowIsSavedTwice_refusesTheSecondRow() {
        // Given — one staged row already holds the source key
        StagedCorporateActionEntity first = row("staged-1", "ACME", "NSE", LocalDate.of(2025, 5, 10), "Bonus 1:1",
                StagedCorporateActionStatus.PENDING_REVIEW);
        stagedCorporateActionRepository.saveAndFlush(first);

        // When — a second row with the same exchange, stock, ex-date and raw purpose
        StagedCorporateActionEntity duplicate = row("staged-2", "ACME", "NSE", LocalDate.of(2025, 5, 10), "Bonus 1:1",
                StagedCorporateActionStatus.PENDING_REVIEW);

        // Then — the unique source key refuses it, while a different purpose is accepted
        assertThatThrownBy(() -> stagedCorporateActionRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
        stagedCorporateActionRepository.saveAndFlush(row("staged-3", "ACME", "NSE", LocalDate.of(2025, 5, 10), "Split 2:1",
                StagedCorporateActionStatus.PENDING_REVIEW));
        assertThat(stagedCorporateActionRepository.findAll()).hasSize(2);

        // And a missing ex-date still collides on the same source key (the index is NULLS NOT DISTINCT)
        stagedCorporateActionRepository.saveAndFlush(row("staged-null-1", "DELTA", "BSE", null, "Buyback",
                StagedCorporateActionStatus.PENDING_REVIEW));
        StagedCorporateActionEntity nullDuplicate = row("staged-null-2", "DELTA", "BSE", null, "Buyback",
                StagedCorporateActionStatus.PENDING_REVIEW);
        assertThatThrownBy(() -> stagedCorporateActionRepository.saveAndFlush(nullDuplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void staged_whenCalledByAUser_refuses() {
        // When
        ResponseEntity<String> response = call(HttpMethod.GET, ROUTE, "USER", null);

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(403);
    }

    /** NSE's ACME is the stock ACME. */
    private void putOnFile() {
        registerIsins("ACME");
        instrumentAliasService.register(List.of(new InstrumentAliasRequest(InstrumentAliasKind.NSE_SYMBOL, null, "ACME", "ACME", null, null)));
    }

    private static StagedCorporateActionEntity row(String id, String stockCode, String sourceExchange, LocalDate exDate,
                                                   String rawPurpose, StagedCorporateActionStatus status) {
        StagedCorporateActionEntity row = new StagedCorporateActionEntity();
        row.setId(id);
        row.setSourceExchange(sourceExchange);
        row.setExchangeCode(stockCode);
        row.setCompanyName(stockCode + " Ltd");
        row.setRawPurpose(rawPurpose);
        row.setExDate(exDate);
        row.setRecordDate(exDate);
        row.setProposedType(CorporateActionType.BONUS);
        row.setStatus(status);
        return row;
    }

    private static Map<String, Object> bonusBody() {
        return new HashMap<>(Map.<String, Object>of(
                "stockCode", "ACME",
                "stockName", "Acme Ltd",
                "type", "BONUS",
                "assetType", "EQUITY",
                "ratio", "1:1",
                "exDate", "2025-05-10",
                "recordDate", "2025-05-10",
                "priority", 0));
    }

    private ResponseEntity<String> call(HttpMethod method, String path, String role, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(generateToken(ADMIN, role));
        return exchange(URI.create(serverUrl + path), method,
                new HttpEntity<>(body, headers), String.class);
    }
}
