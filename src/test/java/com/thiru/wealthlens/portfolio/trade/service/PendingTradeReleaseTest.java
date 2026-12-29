package com.thiru.wealthlens.portfolio.trade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.service.OpeningBackfill;
import com.thiru.wealthlens.portfolio.importing.service.BrokerCreditImport;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.StockRenameService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PendingAnswerRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.PendingAnswerRefusal.Reason;
import com.thiru.wealthlens.portfolio.trade.dto.PendingTradeResolutionRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSettlement;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService.HeldTradeAttempt;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Each answer that does not fit its waiting trade says why with a code (W-856); the trade is a sale of 10 on 2 May 2024. */
@ExtendWith(MockitoExtension.class)
class PendingTradeReleaseTest {

    private static final UserMail USER = UserMail.from("trader@example.com");
    private static final LocalDate SOLD_ON = LocalDate.of(2024, 5, 2);

    @Mock
    private PendingTradeService pendingTradeService;
    @Mock
    private HeldTradeService heldTradeService;
    @Mock
    private TradeCollisionRetry tradeCollisionRetry;
    @Mock
    private CorporateActionRepository corporateActionRepository;
    @Mock
    private CorporateActionLegRepository corporateActionLegRepository;
    @Mock
    private InstrumentAliasService instrumentAliasService;
    @Mock
    private StockRenameService stockRenameService;
    @Mock
    private OpeningBackfill openingBackfill;
    @Mock
    private BrokerCreditImport brokerCreditImport;
    @InjectMocks
    private PendingTradeRelease release;

    private final PendingTradeEntity sale = new PendingTradeEntity();

    @BeforeEach
    void setUp() {
        sale.setId("p-1");
        sale.setStatus(PendingTradeStatus.PENDING);
        sale.setReasonCode(PendingReasonCode.EXCEEDS_HOLDING);
        sale.setStockCode("INFY");
        sale.setTransactionType(TransactionType.SELL);
        sale.setTransactionDate(SOLD_ON);
        sale.setQuantity(10);
        sale.setAssetRequest(new AssetRequest());
    }

    @Test
    void resolve_whenTheStockIsNotOnFile_saysSo() {
        // Given
        sale.setReasonCode(PendingReasonCode.UNKNOWN_INSTRUMENT);
        sale.setInstrumentKind(InstrumentAliasKind.BROKER_SYMBOL);

        // When / Then
        assertThat(answered(PendingTradeResolution.RECORD, null)).isEqualTo(reason(Reason.STOCK_NOT_KNOWN));
    }

    @Test
    void resolve_whenTheOpeningsRestIsKeptOnATradeNotBeforeIt_saysSo() {
        // When / Then
        assertThat(answered(PendingTradeResolution.KEEP_RESIDUAL_OPENING, null)).isEqualTo(reason(Reason.NOT_BEFORE_THE_OPENING));
    }

    @Test
    void resolve_whenATenderDoesNotFit_saysWhyAndTheMostSharesItCanBe() {
        // Given — a buyback open from 1 to 10 May 2024, with no price
        CorporateActionEntity buyback = new CorporateActionEntity();
        buyback.setWindowOpens(LocalDate.of(2024, 5, 1));
        buyback.setWindowSettles(LocalDate.of(2024, 5, 10));
        when(corporateActionRepository.findByStockCodeAndTypeIn(any(), any())).thenReturn(List.of(), List.of(buyback));

        // When / Then
        assertThat(answered(PendingTradeResolution.TENDER, 4.0)).isEqualTo(reason(Reason.NOT_IN_A_BUYBACK));
        assertThat(answered(PendingTradeResolution.TENDER, 11.0))
                .isEqualTo(new PendingAnswerRefusal(Reason.MORE_ACCEPTED_THAN_TENDERED, Optional.empty(), Optional.of(10.0)));
        assertThat(answered(PendingTradeResolution.TENDER, 4.0)).isEqualTo(reason(Reason.BUYBACK_PRICE_MISSING));
        buyback.setActionPrice("one hundred");
        assertThat(answered(PendingTradeResolution.TENDER, 4.0)).isEqualTo(reason(Reason.BUYBACK_PRICE_MISSING));
        sale.setTransactionType(TransactionType.BUY);
        assertThat(answered(PendingTradeResolution.TENDER, 4.0)).isEqualTo(reason(Reason.NO_SALE_TENDERED));
    }

    @Test
    void resolve_whenTheRowIsABuybackOrACredit_saysHowItIsTaken() {
        // Given
        sale.setReasonCode(PendingReasonCode.UNKNOWN_INSTRUMENT);
        sale.setSettlement(TradeSettlement.BUYBACK);

        // When / Then
        assertThat(answered(PendingTradeResolution.RECORD, null)).isEqualTo(reason(Reason.BUYBACK_NOT_ON_FILE));
        sale.setMovementReason(MovementReasonCode.IPO_CREDIT);
        assertThat(answered(PendingTradeResolution.RECORD_CORRECTED, null)).isEqualTo(reason(Reason.CREDIT_TAKEN_AS_STATED));
    }

    @Test
    void resolve_whenTheTradeIsShortOrRefused_givesTheShortageOrTheTradesOwnCode() {
        // Given — 5 held on the day, 10 sold; then the trade itself is refused
        SaleShortfall shortfall = new SaleShortfall(SOLD_ON, 5, 10, Optional.empty());
        when(tradeCollisionRetry.recordPendingTrade(any(), any(), any(), any(), any(), any()))
                .thenReturn(new HeldTradeAttempt(shortfall.heldReason(), false, Optional.of(shortfall)))
                .thenThrow(TradeRefusal.of(TradeRefusalReason.STOCK_RENAMED, "INFY was renamed"));

        // When / Then
        assertThat(answered(PendingTradeResolution.RECORD, null)).isEqualTo(reason(Reason.SALE_SHORT_OF_SHARES));
        assertThat(answered(PendingTradeResolution.RECORD, null))
                .isEqualTo(new TradeRefusal(TradeRefusalReason.STOCK_RENAMED, Optional.empty(), List.of(), Optional.empty(), Optional.empty()));
    }

    @Test
    void resolveGroup_whenPartlyAnsweredOrKeptAsOpening_saysSo() {
        // Given — one of the two is already answered; then neither is
        PendingTradeEntity other = new PendingTradeEntity();
        other.setStatus(PendingTradeStatus.NOT_A_TRADE);
        other.setResolution(PendingTradeResolution.NOT_A_TRADE);
        when(pendingTradeService.findGroup(USER, "g-1")).thenReturn(List.of(sale, other), List.of(sale));

        // When / Then
        assertThat(RefusalFacts.of(() -> release.resolveGroup(USER, "g-1", request(PendingTradeResolution.RECORD, null))))
                .isEqualTo(reason(Reason.ALREADY_ANSWERED));
        assertThat(RefusalFacts.of(() -> release.resolveGroup(USER, "g-1", request(PendingTradeResolution.KEEP_RESIDUAL_OPENING, null))))
                .isEqualTo(reason(Reason.NOT_BEFORE_THE_OPENING));
    }

    private Object answered(PendingTradeResolution resolution, Double accepted) {
        when(pendingTradeService.findOwned(USER, "p-1")).thenReturn(sale);
        return RefusalFacts.of(() -> release.resolve(USER, "p-1", request(resolution, accepted)));
    }

    private static PendingTradeResolutionRequest request(PendingTradeResolution resolution, Double accepted) {
        return new PendingTradeResolutionRequest(resolution, null, null, null, null, accepted);
    }

    private static PendingAnswerRefusal reason(Reason reason) {
        return new PendingAnswerRefusal(reason, Optional.empty(), Optional.empty());
    }
}
