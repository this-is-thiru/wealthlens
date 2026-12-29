package com.thiru.wealthlens.integration.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.portfolio.event.entity.StagedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.StagedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import jakarta.persistence.EntityManagerFactory;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * W-540q2: NSE/BSE CSV upload into the staged corporate-action review queue — held-only filtering, non-structural skips,
 * alias/ISIN resolution, idempotent re-upload, unknown exchange/header refusals and admin-only access.
 */
class StagedCorporateActionImportIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "staged-import-admin@example.com";
    private static final int LONG_LIST_ROWS = 200;
    private static final long LONG_LIST_STATEMENTS = 30;
    private static final String HOLDER = "staged-import-holder@example.com";
    private static final String ROUTE = "/api/v1/admin/corporate-actions/staged/import";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private StagedCorporateActionRepository stagedCorporateActionRepository;

    @Autowired
    private InstrumentAliasService instrumentAliasService;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    void importCsv_whenNseFileHasHeldAndUnheldRows_stagesHeldRowsAndDeduplicatesReupload() {
        // Given — ACME held; BETA unheld; ZETA is a dividend
        registerIsins("ACME");
        hold("ACME", isinFor("ACME"));
        String csv = """
                SYMBOL,COMPANY NAME,PURPOSE,EX-DATE,RECORD-DATE
                ACME,Acme Ltd,Bonus 1:1,10-May-2025,11-May-2025
                ACME,Acme Ltd,Scheme of Arrangement,05-Jul-2025,06-Jul-2025
                BETA,Beta Ltd,Stock Split 2:1,01-Jun-2025,02-Jun-2025
                ZETA,Zeta Ltd,Dividend Rs 5 per share,07-Jul-2025,08-Jul-2025
                """;

        // When
        ResponseEntity<String> first = upload("NSE", null, csv, "SUPER_USER");

        // Then — two held ACME rows staged (one ambiguous), one unheld skipped, one dividend skipped
        assertThat(first.getStatusCode().value()).as(first.getBody()).isEqualTo(200);
        JsonNode firstCounts = JSON.readTree(first.getBody());
        assertThat(firstCounts.get("staged").asInt()).isEqualTo(2);
        assertThat(firstCounts.get("skippedDuplicate").asInt()).isZero();
        assertThat(firstCounts.get("skippedNotHeld").asInt()).isEqualTo(1);
        assertThat(firstCounts.get("skippedNonStructural").asInt()).isEqualTo(1);
        List<StagedCorporateActionEntity> stored = stagedCorporateActionRepository.findAll();
        assertThat(stored).hasSize(2);
        assertThat(stored).allSatisfy(row -> {
            assertThat(row.getSourceExchange()).isEqualTo("NSE");
            assertThat(row.getExchangeCode()).isEqualTo("ACME");
            assertThat(row.getStatus()).isEqualTo(StagedCorporateActionStatus.PENDING_REVIEW);
        });
        assertThat(stored).extracting(StagedCorporateActionEntity::getProposedType)
                .containsExactlyInAnyOrder(CorporateActionType.BONUS, null);
        StagedCorporateActionEntity bonus = stored.stream()
                .filter(row -> row.getProposedType() == CorporateActionType.BONUS).findFirst().orElseThrow();
        assertThat(bonus.getProposedPayloadJson()).contains("\"type\":\"BONUS\"").contains("\"ratio\":\"1:1\"");

        // And re-uploading the same CSV stages nothing and reports the two duplicates
        ResponseEntity<String> second = upload("NSE", true, csv, "SUPER_USER");
        assertThat(second.getStatusCode().value()).as(second.getBody()).isEqualTo(200);
        JsonNode secondCounts = JSON.readTree(second.getBody());
        assertThat(secondCounts.get("staged").asInt()).isZero();
        assertThat(secondCounts.get("skippedDuplicate").asInt()).isEqualTo(2);
        assertThat(secondCounts.get("skippedNotHeld").asInt()).isEqualTo(1);
        assertThat(secondCounts.get("skippedNonStructural").asInt()).isEqualTo(1);
        assertThat(stagedCorporateActionRepository.findAll()).hasSize(2);
    }

    @Test
    void importCsv_whenHeldOnlyIsFalse_stagesStructuralRowsOutsideHoldings() {
        // Given
        String csv = """
                SYMBOL,COMPANY NAME,PURPOSE,EX-DATE,RECORD-DATE
                ACME,Acme Ltd,Bonus 1:1,10-May-2025,11-May-2025
                BETA,Beta Ltd,Stock Split 2:1,01-Jun-2025,02-Jun-2025
                ZETA,Zeta Ltd,Dividend Rs 5 per share,07-Jul-2025,08-Jul-2025
                """;

        // When
        ResponseEntity<String> response = upload("NSE", false, csv, "SUPER_USER");

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode counts = JSON.readTree(response.getBody());
        assertThat(counts.get("staged").asInt()).isEqualTo(2);
        assertThat(counts.get("skippedNotHeld").asInt()).isZero();
        assertThat(counts.get("skippedNonStructural").asInt()).isEqualTo(1);
        List<StagedCorporateActionEntity> stored = stagedCorporateActionRepository.findAll();
        assertThat(stored).extracting(StagedCorporateActionEntity::getExchangeCode)
                .containsExactlyInAnyOrder("ACME", "BETA");
        assertThat(stored).extracting(StagedCorporateActionEntity::getProposedType)
                .containsExactlyInAnyOrder(CorporateActionType.BONUS, CorporateActionType.STOCK_SPLIT);
    }

    @Test
    void importCsv_whenBseNumberIsAHeldStocks_keepsBsesNumberAndDeduplicatesReupload() {
        // Given — BSE code 500209 is registered as BSE's number of held INFY
        registerIsins("INFY");
        hold("INFY", isinFor("INFY"));
        instrumentAliasService.register(List.of(new InstrumentAliasRequest(InstrumentAliasKind.BSE_NUMBER, null,
                "500209", "INFY", null, null)));
        String csv = """
                Security Code,Security Name,Purpose,Ex Date,Record Date
                500209,Infosys Ltd,Bonus 1:1,10-May-2025,11-May-2025
                """;

        // When
        ResponseEntity<String> response = upload("BSE", true, csv, "SUPER_USER");

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode counts = JSON.readTree(response.getBody());
        assertThat(counts.get("staged").asInt()).isEqualTo(1);
        assertThat(counts.get("skippedNotHeld").asInt()).isZero();
        StagedCorporateActionEntity stored = stagedCorporateActionRepository.findAll().getFirst();
        assertThat(stored.getSourceExchange()).isEqualTo("BSE");
        assertThat(stored.getExchangeCode()).isEqualTo("500209");
        assertThat(stored.getProposedType()).isEqualTo(CorporateActionType.BONUS);
        assertThat(JSON.readTree(upload("BSE", true, csv, "SUPER_USER").getBody()).get("skippedDuplicate").asInt()).isEqualTo(1);
    }

    @Test
    void importCsv_whenRowIsinMatchesHeldIsin_stagesUnheldSymbolByIsin() {
        // Given — only the ISIN matches a held lot; the NSE symbol is unknown
        hold("ACME", "INE000A01011");
        String csv = """
                SYMBOL,COMPANY NAME,PURPOSE,EX-DATE,RECORD-DATE,ISIN
                XNSE,Xnse Ltd,Bonus 1:1,10-May-2025,11-May-2025,INE000A01011
                """;

        // When
        ResponseEntity<String> response = upload("NSE", true, csv, "SUPER_USER");

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        assertThat(JSON.readTree(response.getBody()).get("staged").asInt()).isEqualTo(1);
        StagedCorporateActionEntity stored = stagedCorporateActionRepository.findAll().getFirst();
        assertThat(stored.getExchangeCode()).isEqualTo("XNSE");
        assertThat(stored.getIsin()).isEqualTo("INE000A01011");
        assertThat(stored.getProposedType()).isEqualTo(CorporateActionType.BONUS);
    }

    @Test
    void importCsv_whenExDateIsBlank_stagesAndDeduplicatesNullExDateRow() {
        // Given — a held structural row whose EX-DATE cell is blank (W-571 null-date branch on PostgreSQL)
        registerIsins("ACME");
        hold("ACME", isinFor("ACME"));
        String csv = """
                SYMBOL,COMPANY NAME,PURPOSE,EX-DATE,RECORD-DATE
                ACME,Acme Ltd,Bonus 1:1,,11-May-2025
                """;

        // When
        ResponseEntity<String> first = upload("NSE", true, csv, "SUPER_USER");
        ResponseEntity<String> second = upload("NSE", true, csv, "SUPER_USER");

        // Then
        assertThat(first.getStatusCode().value()).as(first.getBody()).isEqualTo(200);
        assertThat(JSON.readTree(first.getBody()).get("staged").asInt()).isEqualTo(1);
        assertThat(second.getStatusCode().value()).as(second.getBody()).isEqualTo(200);
        assertThat(JSON.readTree(second.getBody()).get("staged").asInt()).isZero();
        assertThat(JSON.readTree(second.getBody()).get("skippedDuplicate").asInt()).isEqualTo(1);
        List<StagedCorporateActionEntity> stored = stagedCorporateActionRepository.findAll();
        assertThat(stored).hasSize(1);
        assertThat(stored.getFirst().getExDate()).isNull();
        assertThat(stored.getFirst().getRecordDate()).isEqualTo(LocalDate.of(2025, 5, 11));
    }

    @Test
    void importCsv_whenARowIsRepeatedInOneFile_stagesItOnce() {
        // Given — two rows, one of them without an ex-date, each written twice
        registerIsins("ACME");
        hold("ACME", isinFor("ACME"));
        String csv = """
                SYMBOL,COMPANY NAME,PURPOSE,EX-DATE,RECORD-DATE
                ACME,Acme Ltd,Bonus 1:1,10-May-2025,11-May-2025
                ACME,Acme Ltd,Bonus 1:1,10-May-2025,11-May-2025
                ACME,Acme Ltd,Stock Split 2:1,,02-Jun-2025
                ACME,Acme Ltd,Stock Split 2:1,,02-Jun-2025
                """;

        // When
        ResponseEntity<String> response = upload("NSE", true, csv, "SUPER_USER");

        // Then
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode counts = JSON.readTree(response.getBody());
        assertThat(counts.get("staged").asInt()).isEqualTo(2);
        assertThat(counts.get("skippedDuplicate").asInt()).isEqualTo(2);
        assertThat(stagedCorporateActionRepository.findAll()).hasSize(2);
    }

    @Test
    void importCsv_whenTheListIsLong_asksTheDatabaseNoMoreForMoreRows() {
        // Given — BSE rows, which need a code and an ISIN looked up as well as the duplicate check
        String csv = "Security Code,Security Name,Purpose,Ex Date,Record Date\n" + IntStream.range(0, LONG_LIST_ROWS)
                .mapToObj(row -> (600000 + row) + ",Company " + row + ",Bonus 1:1,10-May-2025,11-May-2025\n")
                .collect(Collectors.joining());

        // When
        long firstLoad = statementsOf(csv, "staged");
        long secondLoad = statementsOf(csv, "skippedDuplicate");

        // Then
        assertThat(firstLoad).as("statements to stage the list").isLessThanOrEqualTo(LONG_LIST_STATEMENTS);
        assertThat(secondLoad).as("statements to skip the list").isLessThanOrEqualTo(LONG_LIST_STATEMENTS);
    }

    @Test
    void importCsv_whenExchangeIsUnknown_answers400NamingSupportedExchanges() {
        // When
        ResponseEntity<String> response = upload("LSE", true,
                "SYMBOL,PURPOSE,EX-DATE\nACME,Bonus 1:1,10-May-2025\n", "SUPER_USER");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).contains("not one of").contains("NSE").contains("BSE");
    }

    @Test
    void importCsv_whenRequiredHeaderIsMissing_answers400NamingColumn() {
        // When
        ResponseEntity<String> response = upload("NSE", true, "SYMBOL,PURPOSE\nACME,Bonus 1:1\n", "SUPER_USER");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).contains("missing required column").contains("EX-DATE");
    }

    @Test
    void importCsv_whenACellIsNotRead_answersItsRowAndColumnAsFacts() {
        // When
        ResponseEntity<String> response = upload("NSE", null, "SYMBOL,PURPOSE,EX-DATE\nACME,Bonus 1:1,soon\n", "SUPER_USER");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        JsonNode refusal = JSON.readTree(response.getBody()).get("refusal");
        assertThat(refusal.get("reason").asString()).isEqualTo("ROW_NOT_READ");
        assertThat(refusal.get("row").asInt()).isEqualTo(2);
        assertThat(refusal.get("column").asString()).isEqualTo("EX-DATE");
    }

    @Test
    void importCsv_whenCalledByAUser_refuses() {
        // When
        ResponseEntity<String> response = upload("NSE", true,
                "SYMBOL,PURPOSE,EX-DATE\nACME,Bonus 1:1,10-May-2025\n", "USER");

        // Then
        assertThat(response.getStatusCode().value()).isEqualTo(403);
    }

    /** Loads the list, checks that every row was counted under {@code count}, and answers the statements it prepared. */
    private long statementsOf(String csv, String count) {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            ResponseEntity<String> response = upload("BSE", false, csv, "SUPER_USER");
            assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
            assertThat(JSON.readTree(response.getBody()).get(count).asInt()).isEqualTo(LONG_LIST_ROWS);
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    private void hold(String stockCode, String isin) {
        AssetEntity lot = new AssetEntity();
        lot.setEmail(HOLDER);
        lot.setAccountHolderId(ownHolderId(HOLDER));
        lot.setStockCode(stockCode);
        lot.setStockName(stockCode + " Ltd");
        lot.setIsin(isin);
        lot.setAssetType(AssetType.EQUITY);
        lot.setBrokerName(BrokerName.ZERODHA);
        lot.setExchangeName("NSE");
        lot.setTransactionType(TransactionType.BUY);
        lot.setQuantity(10.0);
        lot.setPrice(100.0);
        lot.setTransactionDate(LocalDate.of(2025, 1, 1));
        saveAsset(lot);
    }

    private ResponseEntity<String> upload(String exchange, Boolean heldOnly, String csv, String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(generateToken(ADMIN, role));
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource(csv.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "corporate-actions.csv";
            }
        });
        body.add("exchange", exchange);
        if (heldOnly != null) {
            body.add("heldOnly", heldOnly.toString());
        }
        return exchange(URI.create(serverUrl + ROUTE), HttpMethod.POST,
                new HttpEntity<>(body, headers), String.class);
    }
}
