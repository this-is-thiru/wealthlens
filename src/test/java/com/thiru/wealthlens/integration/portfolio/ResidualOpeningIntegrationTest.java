package com.thiru.wealthlens.integration.portfolio;

import static com.thiru.wealthlens.integration.portfolio.OpeningBackfillIntegrationTest.equity;
import static com.thiru.wealthlens.integration.portfolio.OpeningBackfillIntegrationTest.tradebook;
import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.SecurityMovementService;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.importing.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.testsupport.UploadForm;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * W-602 (D-1462): keeping a residual opening when a covered backfill derives less than a single opening states.
 * Hand figures: INFY opening of 150 on 2020-04-01 at total ₹15,000 (or unit ₹100); covered backfill buys 100 on 2017-05-01 at ₹100.
 */
class ResidualOpeningIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "residual-opening@example.com";
    private static final UserMail USER = UserMail.from(EMAIL);
    private static final String IMPORTS = "/api/v1/me/portfolio/transactions/broker-imports";
    private static final String PENDING = "/api/v1/me/portfolio/pending-trades";
    private static final LocalDate OPENING_DATE = LocalDate.of(2020, 4, 1);

    @Autowired
    private BrokerImportStartService starts;

    @Autowired
    private SecurityMovementService movements;

    @Autowired
    private SecurityMovementRepository movementRepository;

    @Autowired
    private PendingTradeRepository pendingTradeRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private String holder;

    @BeforeEach
    void setUp() {
        registerIsins("INFY");
        holder = holderId(EMAIL, "Holder One");
        starts.setStart(USER, new BrokerImportStartRequest(BrokerName.ZERODHA, holder, LocalDate.of(2016, 1, 1)));
    }

    @Test
    void resolve_whenBackfillDerivesLessThanTotalCostOpening_voidsOpeningAndSavesResidualOf50At5000() {
        // Given: INFY opening of 150 on 2020-04-01 at total ₹15,000, and covered backfill buy of 100 on 2017-05-01
        String openingId = recordOpening(150.0, null, 15_000.0);
        importBackfill(100.0, "2017-01-01", "2020-03-31");

        PendingTradeEntity held = onlyPendingRow();
        assertThat(held.getReasonCode()).isEqualTo(PendingReasonCode.BEFORE_OPENING);
        assertThat(held.getReason()).contains("derived 100").contains("states 150");

        // When: the user answers KEEP_RESIDUAL_OPENING
        client.post().uri(PENDING + "/" + held.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(EMAIL, "USER")).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "KEEP_RESIDUAL_OPENING")).exchange().expectStatus().isEqualTo(200);

        // Then: the original opening is voided, a residual of 50 at total ₹5,000 is saved, holding is 150 (100 + 50), row RECORDED
        SecurityMovementEntity original = movementRepository.findById(openingId).orElseThrow();
        assertThat(original.isVoided()).isTrue();

        List<SecurityMovementEntity> activeOpenings = activeOpenings();
        assertThat(activeOpenings).hasSize(1);
        SecurityMovementEntity residual = activeOpenings.getFirst();
        assertThat(residual.getQuantity()).isEqualTo(50.0);
        assertThat(residual.getMovementDate()).isEqualTo(OPENING_DATE);
        assertThat(residual.getTotalCost()).isEqualTo(5_000.0);
        assertThat(residual.getUnitCost()).isNull();
        assertThat(residual.getNotes()).contains(openingId).contains("100");

        PendingTradeEntity resolved = pendingTradeRepository.findById(held.getId()).orElseThrow();
        assertThat(resolved.getStatus()).isEqualTo(PendingTradeStatus.RECORDED);
        assertThat(resolved.getResolution()).isEqualTo(PendingTradeResolution.KEEP_RESIDUAL_OPENING);

        assertThat(jdbc.queryForObject(
                "SELECT SUM(quantity) FROM portfolio.assets WHERE email = ? AND stock_code = 'INFY'", Double.class, EMAIL))
                .isEqualTo(150.0);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM portfolio.assets WHERE email = ? AND stock_code = 'INFY'", Integer.class, EMAIL))
                .isEqualTo(2);
    }

    @Test
    void resolve_whenOpeningStatesUnitCost_keepsUnitCostOnResidual() {
        // Given: INFY opening of 150 on 2020-04-01 at unit cost ₹100
        recordOpening(150.0, 100.0, null);
        importBackfill(100.0, "2017-01-01", "2020-03-31");
        PendingTradeEntity held = onlyPendingRow();

        // When
        client.post().uri(PENDING + "/" + held.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(EMAIL, "USER")).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "KEEP_RESIDUAL_OPENING")).exchange().expectStatus().isEqualTo(200);

        // Then: residual has quantity 50 and unit cost ₹100 unchanged
        List<SecurityMovementEntity> activeOpenings = activeOpenings();
        assertThat(activeOpenings).hasSize(1);
        SecurityMovementEntity residual = activeOpenings.getFirst();
        assertThat(residual.getQuantity()).isEqualTo(50.0);
        assertThat(residual.getUnitCost()).isEqualTo(100.0);
        assertThat(residual.getTotalCost()).isNull();
    }

    @Test
    void resolve_whenBackfillDerivesMoreThanOpening_refusesWith400AndWritesNothing() {
        // Given: INFY opening of 150, backfill buys 200
        String openingId = recordOpening(150.0, null, 15_000.0);
        importBackfill(200.0, "2017-01-01", "2020-03-31");
        PendingTradeEntity held = onlyPendingRow();

        // When / Then: 400 and nothing written
        client.post().uri(PENDING + "/" + held.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(EMAIL, "USER")).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "KEEP_RESIDUAL_OPENING")).exchange().expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains("exceeds"))
                .jsonPath("$.refusal.reason").isEqualTo("MORE_FOUND_THAN_STATED")
                .jsonPath("$.refusal.sharesFound").isEqualTo(200.0).jsonPath("$.refusal.sharesStated").isEqualTo(150.0);

        assertThat(movementRepository.findById(openingId).orElseThrow().isVoided()).isFalse();
        assertThat(activeOpenings()).hasSize(1);
        assertThat(pendingTradeRepository.findById(held.getId()).orElseThrow().getStatus())
                .isEqualTo(PendingTradeStatus.PENDING);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM portfolio.transactions WHERE email = ? AND stock_code = 'INFY'", Integer.class, EMAIL))
                .isEqualTo(0);
    }

    @Test
    void resolve_whenTwoOpeningsSitOnCheckpointDate_refusesWith400NamingBoth() {
        // Given: two openings of 100 and 50 on 2020-04-01, backfill buys 120
        String firstId = recordOpening(100.0, 100.0, null);
        String secondId = recordOpening(50.0, 120.0, null);
        importBackfill(120.0, "2017-01-01", "2020-03-31");
        PendingTradeEntity held = onlyPendingRow();

        // When / Then: 400 naming both openings and writing nothing
        client.post().uri(PENDING + "/" + held.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(EMAIL, "USER")).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "KEEP_RESIDUAL_OPENING")).exchange().expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.detail").value(String.class, found -> assertThat(found).contains(firstId))
                .jsonPath("$.detail").value(String.class, found -> assertThat(found).contains(secondId))
                .jsonPath("$.refusal.reason").isEqualTo("SEVERAL_OPENINGS");

        assertThat(activeOpenings()).hasSize(2);
        assertThat(pendingTradeRepository.findById(held.getId()).orElseThrow().getStatus())
                .isEqualTo(PendingTradeStatus.PENDING);
    }

    /** The opening is of 1 April 2020; the file covers only to 31 December 2019, so 2020's first three months are open. */
    @Test
    void resolve_whenTheFilesStopBeforeTheOpening_saysTheDatesAreNotCovered() {
        // Given
        recordOpening(150.0, null, 15_000.0);
        importBackfill(100.0, "2017-01-01", "2019-12-31");
        PendingTradeEntity held = onlyPendingRow();

        // When / Then
        client.post().uri(PENDING + "/" + held.getId() + "/resolution")
                .header("Authorization", "Bearer " + generateToken(EMAIL, "USER")).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("resolution", "KEEP_RESIDUAL_OPENING")).exchange().expectStatus().isEqualTo(400)
                .expectBody().jsonPath("$.refusal.reason").isEqualTo("DATES_NOT_COVERED");
        assertThat(activeOpenings()).hasSize(1);
    }

    @Test
    void releaseAll_whenBackfillDerivesLessThanOpening_leavesKeyHeld() {
        // Given: INFY opening of 150, covered backfill buys 100
        String openingId = recordOpening(150.0, null, 15_000.0);
        importBackfill(100.0, "2017-01-01", "2020-03-31");
        PendingTradeEntity held = onlyPendingRow();

        // When: release-all runs
        client.post().uri(PENDING + "/release").header("Authorization", "Bearer " + generateToken(EMAIL, "USER")).exchange()
                .expectStatus().isEqualTo(200);

        // Then: opening stands, row stays PENDING (K-5: residual is never automatic)
        assertThat(movementRepository.findById(openingId).orElseThrow().isVoided()).isFalse();
        assertThat(pendingTradeRepository.findById(held.getId()).orElseThrow().getStatus())
                .isEqualTo(PendingTradeStatus.PENDING);
    }

    private String recordOpening(double quantity, Double unitCost, Double totalCost) {
        return movements.record(USER, new SecurityMovementRequest(
                holder, BrokerName.ZERODHA, AssetType.EQUITY, "INFY", "Infosys", isinFor("INFY"),
                MovementDirection.CREDIT, MovementReasonCode.OPENING_POSITION, quantity, OPENING_DATE,
                unitCost, totalCost, 0.0, "Opening", null, null, null,
                LocalDate.of(2016, 1, 1), AcquisitionDateBound.EXACT, AcquisitionMode.PURCHASE,
                OpeningSource.HAND, false, null)).id();
    }

    private void importBackfill(double quantity, String from, String to) {
        byte[] csv = tradebook(equity("2017-05-01", "buy", quantity, 100, "BUY1", "BUY1"));
        client.post()
                .uri(uri -> uri.path(IMPORTS).queryParam("brokerName", "ZERODHA").queryParam("accountHolderId", holder).queryParam("coversFrom", from).queryParam("coversTo", to).build())
                .header("Authorization", "Bearer " + generateToken(EMAIL, "USER")).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(UploadForm.of("tradebook.csv", csv).parts()).exchange().expectStatus().isEqualTo(200);
    }

    private PendingTradeEntity onlyPendingRow() {
        List<PendingTradeEntity> rows = pendingTradeRepository.findAll().stream()
                .filter(row -> EMAIL.equals(row.getEmail())).toList();
        assertThat(rows).hasSize(1);
        return rows.getFirst();
    }

    private List<SecurityMovementEntity> activeOpenings() {
        return movementRepository.findByEmailAndAccountHolderIdAndStockCodeAndReasonCodeAndVoidedFalse(
                EMAIL, holder, "INFY", MovementReasonCode.OPENING_POSITION);
    }
}
