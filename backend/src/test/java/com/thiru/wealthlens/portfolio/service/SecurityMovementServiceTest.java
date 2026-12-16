package com.thiru.wealthlens.portfolio.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.dto.SecurityMovementResponse;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Recording a credit movement (W-540h1): its required facts, its holder, and the key it rebuilds. */
@ExtendWith(MockitoExtension.class)
class SecurityMovementServiceTest {

    private static final String EMAIL = "movements@example.com";
    private static final UserMail USER = UserMail.from(EMAIL);
    private static final LocalDate CREDIT_DATE = LocalDate.of(2026, 2, 3);

    @Mock
    private SecurityMovementRepository securityMovementRepository;

    @Mock
    private AccountHolders accountHolders;

    @Mock
    private HoldingRebuild holdingRebuild;

    @Mock
    private PortfolioRepository portfolioRepository;

    @Mock
    private HoldingKeyLock holdingKeyLock;

    private SecurityMovementService service;
    private final AccountHolderEntity holder = new AccountHolderEntity();

    @BeforeEach
    void setUp() {
        service = new SecurityMovementService(securityMovementRepository, accountHolders, holdingRebuild,
                portfolioRepository, holdingKeyLock);
        holder.setId("own-id");
        holder.setEmail(EMAIL);
    }

    private void rebuildSucceeds() {
        when(holdingRebuild.rebuild(eq(USER), any(HoldingKey.class)))
                .thenReturn(new HoldingRebuildResult(HoldingRebuildStatus.REBUILT, null, List.of(), null, null));
    }

    private static SecurityMovementRequest ipoCredit(Double unitCost) {
        return new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "MEESHO", "Meesho", "INE0VDM01015",
                MovementDirection.CREDIT, MovementReasonCode.IPO_CREDIT, 135.0, CREDIT_DATE, unitCost, null, null, "allotment",
                null, null, null);
    }

    @Test
    void record_whenAnIpoCreditStatesItsUnitCost_savesItAndRebuildsTheKey() {
        // Given
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        rebuildSucceeds();

        // When
        SecurityMovementResponse answer = service.record(USER, ipoCredit(167.55));

        // Then
        assertThat(answer.stockCode()).isEqualTo("MEESHO");
        assertThat(answer.reasonCode()).isEqualTo(MovementReasonCode.IPO_CREDIT);
        assertThat(answer.movementDate()).isEqualTo(CREDIT_DATE);
        verify(securityMovementRepository).save(any(SecurityMovementEntity.class));
        verify(holdingRebuild).rebuild(eq(USER), eq(new HoldingKey(EMAIL, "MEESHO", BrokerName.ZERODHA, "own-id")));
    }

    @Test
    void record_whenAnEsopCreditStatesItsUnitCost_savesIt() {
        // Given
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        rebuildSucceeds();
        SecurityMovementRequest esop = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "INFY",
                "Infosys", "INE009A01021", MovementDirection.CREDIT, MovementReasonCode.ESOP_CREDIT, 10.0, CREDIT_DATE,
                1500.0, null, null, null, CREDIT_DATE, null, null);

        // When
        SecurityMovementResponse answer = service.record(USER, esop);

        // Then
        assertThat(answer.reasonCode()).isEqualTo(MovementReasonCode.ESOP_CREDIT);
        assertThat(answer.unitCost()).isEqualTo(1500.0);
        assertThat(answer.allotmentOrTransferDate()).isEqualTo(CREDIT_DATE);
    }

    @Test
    void record_whenAnEsopCreditHasNoAllotmentOrTransferDate_refuses() {
        // Given
        SecurityMovementRequest esop = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "INFY",
                "Infosys", "INE009A01021", MovementDirection.CREDIT, MovementReasonCode.ESOP_CREDIT, 10.0, CREDIT_DATE,
                1500.0, null, null, null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, esop)).isInstanceOf(BadRequestException.class)
                .hasMessage("An ESOP credit needs its allotment or transfer date");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenTheQuantityIsNotAboveZero_refusesAndSavesNothing() {
        // Given
        SecurityMovementRequest zero = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "MEESHO",
                "Meesho", null, MovementDirection.CREDIT, MovementReasonCode.IPO_CREDIT, 0.0, CREDIT_DATE, 10.0, null, null, null,
                null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, zero)).isInstanceOf(BadRequestException.class)
                .hasMessage("A movement's quantity must be above zero");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenAnIpoCreditStatesNoCost_refuses() {
        // When / Then
        assertThatThrownBy(() -> service.record(USER, ipoCredit(null))).isInstanceOf(BadRequestException.class)
                .hasMessage("An IPO credit needs its unit cost or its total cost");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenAnEsopCreditStatesNoUnitCost_refuses() {
        // Given — the exercise fair market value is the cost basis, so it is required
        SecurityMovementRequest esop = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "INFY",
                "Infosys", "INE009A01021", MovementDirection.CREDIT, MovementReasonCode.ESOP_CREDIT, 10.0, CREDIT_DATE, null,
                15000.0, null, null, CREDIT_DATE, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, esop)).isInstanceOf(BadRequestException.class)
                .hasMessage("An ESOP credit needs the fair market value on exercise as its unit cost");
    }

    @Test
    void record_whenTheUnitCostIsNotAboveZero_refuses() {
        // When / Then
        assertThatThrownBy(() -> service.record(USER, ipoCredit(-1.0))).isInstanceOf(BadRequestException.class)
                .hasMessage("A movement's unit cost must be above zero");
    }

    @Test
    void record_whenTheMovementIsOutwardOwnAccountTransfer_refusesNamingCustodyTransfers() {
        // Given — own-account transfers use the custody-transfer route, not a movement
        SecurityMovementRequest debit = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "MEESHO",
                "Meesho", null, MovementDirection.DEBIT, MovementReasonCode.OWN_ACCOUNT_TRANSFER, 10.0, CREDIT_DATE, 10.0, null,
                null, null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, debit)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("OWN_ACCOUNT_TRANSFER").hasMessageContaining("custody-transfers");
        verify(securityMovementRepository, never()).save(any());
    }

    @Test
    void record_whenTheReasonIsOwnAccountTransferCredit_refusesNamingCustodyTransfers() {
        // Given — own-account transfers are not accepted as a security movement
        SecurityMovementRequest transfer = new SecurityMovementRequest(null, BrokerName.ZERODHA, AssetType.EQUITY, "MEESHO",
                "Meesho", null, MovementDirection.CREDIT, MovementReasonCode.OWN_ACCOUNT_TRANSFER, 10.0, CREDIT_DATE, 10.0, null,
                null, null, null, null, null);

        // When / Then
        assertThatThrownBy(() -> service.record(USER, transfer)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("OWN_ACCOUNT_TRANSFER").hasMessageContaining("custody-transfers");
    }

    @Test
    void record_whenTheRebuildRefuses_passesItsReasonOn() {
        // Given
        when(accountHolders.resolve(eq(EMAIL), any())).thenReturn(holder);
        when(holdingRebuild.rebuild(eq(USER), any(HoldingKey.class))).thenReturn(new HoldingRebuildResult(
                HoldingRebuildStatus.REFUSED_V1_FLOW, "the holding holds a trade of the removed V1 flow", List.of(), null, null));

        // When / Then
        assertThatThrownBy(() -> service.record(USER, ipoCredit(167.55))).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("the holding holds a trade of the removed V1 flow");
    }

    @Test
    void list_whenFiltersAreGiven_keepsOnlyTheMatches() {
        // Given — two movements of one user, one of them a different stock
        SecurityMovementEntity ipo = movement("m-1", "MEESHO", MovementReasonCode.IPO_CREDIT, CREDIT_DATE);
        SecurityMovementEntity esop = movement("m-2", "INFY", MovementReasonCode.ESOP_CREDIT, CREDIT_DATE.plusDays(1));
        when(securityMovementRepository.findByEmail(EMAIL)).thenReturn(List.of(ipo, esop));

        // When
        List<SecurityMovementResponse> listed = service.list(USER, null, null, "INFY", MovementReasonCode.ESOP_CREDIT);

        // Then
        assertThat(listed).extracting(SecurityMovementResponse::stockCode).containsExactly("INFY");
    }

    @Test
    void list_whenNoFilterIsGiven_answersNewestCreditFirst() {
        // Given
        SecurityMovementEntity older = movement("m-1", "MEESHO", MovementReasonCode.IPO_CREDIT, CREDIT_DATE);
        SecurityMovementEntity newer = movement("m-2", "MEESHO", MovementReasonCode.ESOP_CREDIT, CREDIT_DATE.plusDays(1));
        when(securityMovementRepository.findByEmail(EMAIL)).thenReturn(List.of(older, newer));

        // When
        List<SecurityMovementResponse> listed = service.list(USER, null, null, null, null);

        // Then
        assertThat(listed).extracting(SecurityMovementResponse::id).containsExactly("m-2", "m-1");
    }

    private static SecurityMovementEntity movement(String id, String stockCode, MovementReasonCode reason, LocalDate date) {
        SecurityMovementEntity movement = new SecurityMovementEntity();
        movement.setId(id);
        movement.setEmail(EMAIL);
        movement.setAccountHolderId("own-id");
        movement.setStockCode(stockCode);
        movement.setBrokerName(BrokerName.ZERODHA);
        movement.setAssetType(AssetType.EQUITY);
        movement.setDirection(MovementDirection.CREDIT);
        movement.setReasonCode(reason);
        movement.setQuantity(10.0);
        movement.setMovementDate(date);
        movement.setUnitCost(100.0);
        return movement;
    }

    @Test
    void record_whenNoHolderIsNamed_isTheLoginsOwn() {
        // Given
        when(accountHolders.resolve(eq(EMAIL), eq(Optional.empty()))).thenReturn(holder);
        rebuildSucceeds();

        // When
        service.record(USER, ipoCredit(167.55));

        // Then
        verify(holdingRebuild).rebuild(eq(USER), eq(new HoldingKey(EMAIL, "MEESHO", BrokerName.ZERODHA, "own-id")));
    }
}
