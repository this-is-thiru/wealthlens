package com.thiru.wealthlens.portfolio.holding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolding;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingStatement;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsOpeningResponse;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsOpeningResponse.SkippedLine;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementResponse;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.importing.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Hand figures of W-591 (D-1434): openings from a broker holdings statement. */
@ExtendWith(MockitoExtension.class)
class HoldingsOpeningServiceTest {

    private static final UserMail USER = UserMail.from("u@example.com");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);
    private static final LocalDate BOUND_DATE = LocalDate.of(2025, 3, 31);
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-19T06:00:00Z"), ZoneOffset.UTC);

    @Mock
    private InstrumentAliasService aliasService;
    @Mock
    private AccountHolders accountHolders;
    @Mock
    private SecurityMovementService movementService;
    @Mock
    private BrokerImportStartService importStartService;

    private HoldingsOpeningService service;
    private AccountHolderEntity holder;

    @BeforeEach
    void setUp() {
        service = new HoldingsOpeningService(aliasService, accountHolders, movementService, importStartService, FIXED_CLOCK);
        holder = new AccountHolderEntity();
        holder.setId("h-1");
        holder.setName("Self");
        lenient().when(accountHolders.resolve(USER.getEmail(), Optional.empty())).thenReturn(holder);
        lenient().when(importStartService.startOf(USER, BrokerName.ZERODHA, "h-1")).thenReturn(Optional.empty());
        lenient().when(movementService.earlierEntryConflict(any(), any(), eq(false))).thenReturn(Optional.empty());
    }

    @Test
    void openStatement_whenConfirmedTodayWithAveragePrice_createsOpeningAndSetsImportStartToTomorrow() {
        // Given — W-591 hand figure: Zerodha statement dated today, INFY 10 @ avg ₹1,450.50 → total ₹14,505.00
        HoldingStatement statement = statementOf(TODAY,
                new BrokerHolding(2, "INFY", "INE009A01021", 10.0, Optional.of(1450.50), Optional.of(AssetType.EQUITY)));
        when(aliasService.stockCodeOf(InstrumentAliasKind.ISIN, null, "INE009A01021")).thenReturn(Optional.of("INFY"));
        when(movementService.record(eq(USER), any())).thenReturn(movementResponse("mov-1"));

        // When
        HoldingsOpeningResponse response = service.openStatement(
                USER, BrokerName.ZERODHA, Optional.empty(), BOUND_DATE, true, false, statement);

        // Then
        assertThat(response.confirmed()).isTrue();
        assertThat(response.importStartsOn()).isEqualTo(TODAY.plusDays(1));
        assertThat(response.skipped()).isEmpty();
        assertThat(response.openings()).singleElement().satisfies(line -> {
            assertThat(line.stockCode()).isEqualTo("INFY");
            assertThat(line.quantity()).isEqualTo(10.0);
            assertThat(line.totalCost()).isEqualTo(14505.00);
            assertThat(line.costUnknown()).isFalse();
            assertThat(line.costEvidence()).isEqualTo(CostEvidence.STATED_OPENING);
            assertThat(line.acquisitionDateBound()).isEqualTo(AcquisitionDateBound.ON_OR_BEFORE);
            assertThat(line.acquisitionDate()).isEqualTo(BOUND_DATE);
            assertThat(line.movementId()).isEqualTo("mov-1");
        });
        ArgumentCaptor<SecurityMovementRequest> reqCap = ArgumentCaptor.forClass(SecurityMovementRequest.class);
        verify(movementService).record(eq(USER), reqCap.capture());
        SecurityMovementRequest req = reqCap.getValue();
        assertThat(req.direction()).isEqualTo(MovementDirection.CREDIT);
        assertThat(req.reasonCode()).isEqualTo(MovementReasonCode.OPENING_POSITION);
        assertThat(req.totalCost()).isEqualTo(14505.00);
        assertThat(req.acquisitionDateBound()).isEqualTo(AcquisitionDateBound.ON_OR_BEFORE);
        assertThat(req.acquisitionMode()).isEqualTo(AcquisitionMode.PURCHASE);
        assertThat(req.openingSource()).isEqualTo(OpeningSource.HOLDINGS_STATEMENT);
        verify(importStartService).setStart(USER, new BrokerImportStartRequest(BrokerName.ZERODHA, "h-1", TODAY.plusDays(1)));
    }

    @Test
    void openStatement_whenConfirmIsFalse_makesNothingAndAnswersSameLine() {
        // Given — W-591 C1: preview mode writes nothing
        HoldingStatement statement = statementOf(TODAY,
                new BrokerHolding(2, "INFY", "INE009A01021", 10.0, Optional.of(1450.50), Optional.of(AssetType.EQUITY)));
        when(aliasService.stockCodeOf(InstrumentAliasKind.ISIN, null, "INE009A01021")).thenReturn(Optional.of("INFY"));

        // When
        HoldingsOpeningResponse response = service.openStatement(
                USER, BrokerName.ZERODHA, Optional.empty(), BOUND_DATE, false, false, statement);

        // Then
        assertThat(response.confirmed()).isFalse();
        assertThat(response.importStartsOn()).isEqualTo(TODAY.plusDays(1));
        assertThat(response.openings()).singleElement().satisfies(line -> {
            assertThat(line.stockCode()).isEqualTo("INFY");
            assertThat(line.totalCost()).isEqualTo(14505.00);
            assertThat(line.movementId()).isNull();
        });
        verify(movementService, never()).record(any(), any());
        verify(importStartService, never()).setStart(any(), any());
    }

    @Test
    void openStatement_whenTheStatementDoesNotSayShareOrFund_listsAndSkipsIt() {
        // Given — W-591 review: an Upstox line carries no kind; it is never guessed from its ISIN
        HoldingStatement statement = statementOf(TODAY,
                new BrokerHolding(2, "ACME ETF", "INF000A01AB1", 10.0, Optional.of(25.0), Optional.empty()));
        when(aliasService.stockCodeOf(InstrumentAliasKind.ISIN, null, "INF000A01AB1")).thenReturn(Optional.of("ACMEETF"));

        // When
        HoldingsOpeningResponse response = service.openStatement(
                USER, BrokerName.UPSTOX, Optional.empty(), BOUND_DATE, true, true, statement);

        // Then
        assertThat(response.openings()).isEmpty();
        assertThat(response.skipped()).singleElement().extracting(SkippedLine::reason)
                .isEqualTo("The statement does not say whether this is a share or a fund unit; enter its opening by hand");
        verify(movementService, never()).record(any(), any());
    }

    @Test
    void openStatement_whenStatementDatedYesterday_refusesNamingItsDate() {
        // Given — W-591 C2: only today's statement can open positions
        LocalDate yesterday = TODAY.minusDays(1);
        HoldingStatement statement = statementOf(yesterday,
                new BrokerHolding(2, "INFY", "INE009A01021", 10.0, Optional.of(1450.50), Optional.of(AssetType.EQUITY)));

        // When / Then
        assertThatThrownBy(() -> service.openStatement(
                USER, BrokerName.ZERODHA, Optional.empty(), BOUND_DATE, true, false, statement))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining(yesterday.toString())
                .hasMessageContaining("only today's position");
    }

    @Test
    void openStatement_whenIsinIsUnregistered_listsAndSkipsIt() {
        // Given — W-591 C3: unknown ISIN listed and skipped
        HoldingStatement statement = statementOf(TODAY,
                new BrokerHolding(2, "UNKNOWN CO", "INE999Z01019", 5.0, Optional.of(100.0), Optional.of(AssetType.EQUITY)));
        when(aliasService.stockCodeOf(InstrumentAliasKind.ISIN, null, "INE999Z01019")).thenReturn(Optional.empty());

        // When
        HoldingsOpeningResponse response = service.openStatement(
                USER, BrokerName.ZERODHA, Optional.empty(), BOUND_DATE, false, false, statement);

        // Then
        assertThat(response.openings()).isEmpty();
        assertThat(response.skipped()).singleElement().satisfies(skip -> {
            assertThat(skip.isin()).isEqualTo("INE999Z01019");
            assertThat(skip.reason()).contains("INE999Z01019 is not on file");
        });
    }

    @Test
    void openStatement_whenKeyAlreadyHasRecordedTrade_listsAndSkipsIt() {
        // Given — W-591 C3: key with an entry on or before statement date listed and skipped
        HoldingStatement statement = statementOf(TODAY,
                new BrokerHolding(2, "INFY", "INE009A01021", 10.0, Optional.of(1450.50), Optional.of(AssetType.EQUITY)));
        when(aliasService.stockCodeOf(InstrumentAliasKind.ISIN, null, "INE009A01021")).thenReturn(Optional.of("INFY"));
        when(movementService.earlierEntryConflict(
                new HoldingKey(USER.getEmail(), "INFY", BrokerName.ZERODHA, "h-1"), TODAY, false))
                .thenReturn(Optional.of("trade t-1 on 2026-01-10 is already recorded for this holding"));

        // When
        HoldingsOpeningResponse response = service.openStatement(
                USER, BrokerName.ZERODHA, Optional.empty(), BOUND_DATE, false, false, statement);

        // Then
        assertThat(response.openings()).isEmpty();
        assertThat(response.skipped()).singleElement().satisfies(skip -> {
            assertThat(skip.stockCode()).isEqualTo("INFY");
            assertThat(skip.reason()).contains("already recorded");
        });
    }

    @Test
    void openStatement_whenNoAveragePriceWithoutAllowUnknownCost_listsAndSkipsIt() {
        // Given — W-591 C3: missing average price skipped unless allowUnknownCost=true
        HoldingStatement statement = statementOf(TODAY,
                new BrokerHolding(2, "INFY", "INE009A01021", 10.0, Optional.empty(), Optional.of(AssetType.EQUITY)));
        when(aliasService.stockCodeOf(InstrumentAliasKind.ISIN, null, "INE009A01021")).thenReturn(Optional.of("INFY"));

        // When
        HoldingsOpeningResponse response = service.openStatement(
                USER, BrokerName.ZERODHA, Optional.empty(), BOUND_DATE, false, false, statement);

        // Then
        assertThat(response.openings()).isEmpty();
        assertThat(response.skipped()).singleElement().satisfies(skip -> {
            assertThat(skip.stockCode()).isEqualTo("INFY");
            assertThat(skip.reason()).contains("average price");
        });
    }

    @Test
    void openStatement_whenNoAveragePriceWithAllowUnknownCost_opensWithUnknownCost() {
        // Given — W-591 C3: allowUnknownCost=true opens with UNKNOWN_COST
        HoldingStatement statement = statementOf(TODAY,
                new BrokerHolding(2, "INFY", "INE009A01021", 10.0, Optional.empty(), Optional.of(AssetType.EQUITY)));
        when(aliasService.stockCodeOf(InstrumentAliasKind.ISIN, null, "INE009A01021")).thenReturn(Optional.of("INFY"));
        when(movementService.record(eq(USER), any())).thenReturn(movementResponse("mov-2"));

        // When
        HoldingsOpeningResponse response = service.openStatement(
                USER, BrokerName.ZERODHA, Optional.empty(), BOUND_DATE, true, true, statement);

        // Then
        assertThat(response.skipped()).isEmpty();
        assertThat(response.openings()).singleElement().satisfies(line -> {
            assertThat(line.costUnknown()).isTrue();
            assertThat(line.totalCost()).isNull();
            assertThat(line.costEvidence()).isEqualTo(CostEvidence.UNKNOWN_COST);
        });
        ArgumentCaptor<SecurityMovementRequest> reqCap = ArgumentCaptor.forClass(SecurityMovementRequest.class);
        verify(movementService).record(eq(USER), reqCap.capture());
        assertThat(reqCap.getValue().costUnknown()).isTrue();
        assertThat(reqCap.getValue().totalCost()).isNull();
    }

    @Test
    void openStatement_whenImportStartIsAlreadyOnToday_refusesNamingIt() {
        // Given — W-591 C4: import start on or before statement date is refused
        HoldingStatement statement = statementOf(TODAY,
                new BrokerHolding(2, "INFY", "INE009A01021", 10.0, Optional.of(1450.50), Optional.of(AssetType.EQUITY)));
        when(importStartService.startOf(USER, BrokerName.ZERODHA, "h-1")).thenReturn(Optional.of(TODAY));

        // When / Then
        assertThatThrownBy(() -> service.openStatement(
                USER, BrokerName.ZERODHA, Optional.empty(), BOUND_DATE, false, false, statement))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining(TODAY.toString());
    }

    private static HoldingStatement statementOf(LocalDate date, BrokerHolding... holdings) {
        return new HoldingStatement(date, 2, false, List.of(holdings));
    }

    private static SecurityMovementResponse movementResponse(String id) {
        return new SecurityMovementResponse(id, "h-1", BrokerName.ZERODHA, AssetType.EQUITY, "INFY", "INFY",
                "INE009A01021", MovementDirection.CREDIT, MovementReasonCode.OPENING_POSITION, null, 10.0, TODAY,
                null, 14505.0, 0.0, null, false, null, null, null, null, BOUND_DATE, AcquisitionDateBound.ON_OR_BEFORE,
                AcquisitionMode.PURCHASE, OpeningSource.HOLDINGS_STATEMENT, null, List.of(), null, null, List.of());
    }
}
