package com.thiru.wealthlens.portfolio.event.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.RateCardRefusal;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionApplyRefusal;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformResult.PerformedAction;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionPerformOutcome;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionSkipReason;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.EntryRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.CorporateActionsDue;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DueCorporateActionsTest {

    private static final String USER = "due@example.com";

    @Mock
    private CorporateActionRepository corporateActionRepository;
    @Mock
    private CorporateActionService corporateActionService;

    @InjectMocks
    private DueCorporateActions dueCorporateActions;

    @Test
    void apply_whenADueActionIsSkipped_refusesTheTradeWithItsReasonAndACode() {
        // Given
        CorporateActionEntity split = new CorporateActionEntity();
        when(corporateActionRepository.findById("split")).thenReturn(Optional.of(split));
        when(corporateActionService.performPendingCorporateAction(USER, split, BrokerName.ZERODHA)).thenReturn(new PerformedAction("split",
                CorporateActionType.STOCK_SPLIT, "ACME", LocalDate.of(2025, 4, 1), BrokerName.ZERODHA, CorporateActionPerformOutcome.SKIPPED,
                "the history does not fit", List.of(), CorporateActionSkipReason.HOLDING_NOT_RECONCILED, null));

        // When
        IllegalArgumentException refused = catchThrowableOfType(IllegalArgumentException.class,
                () -> dueCorporateActions.apply(new CorporateActionsDue(USER, BrokerName.ZERODHA, List.of("split"))));

        // Then
        assertThat(refused).hasMessage("the history does not fit");
        assertThat(TradeRefusal.reasonOf(refused)).isEqualTo(TradeRefusalReason.CORPORATE_ACTION_NOT_APPLIED);
        assertThat(TradeRefusal.reasonOf(new IllegalArgumentException("another"))).isEqualTo(TradeRefusalReason.OTHER);
        assertThat(InstrumentRefusal.Reason.values()).allSatisfy(reason -> assertThat(TradeRefusal.reasonOf(
                InstrumentRefusal.of(reason, "INFY", "not as on file")).name()).isEqualTo(reason.name()));
        assertThat(TradeRefusal.reasonOf(CorporateActionApplyRefusal.ofEvent(CorporateActionApplyRefusal.Reason.ALLOTMENT_DATE_MISSING,
                split, "no allotment date"))).isEqualTo(TradeRefusalReason.CORPORATE_ACTION_NOT_APPLIED);
        assertThat(TradeRefusal.reasonOf(EntryRefusal.of(EntryRefusalReason.SHARES_GIVEN_OR_MOVED, "given away since")))
                .isEqualTo(TradeRefusalReason.HOLDING_NOT_REBUILT);
        assertThat(TradeRefusal.reasonOf(RateCardRefusal.ofAlike(Optional.empty(), List.of("A", "B"), "two cards")))
                .isEqualTo(TradeRefusalReason.RATE_CARDS_OVERLAP);
        assertThat(TradeRefusal.reasonOf(EntryRefusal.of(EntryRefusalReason.CORPORATE_ACTION_DUE, "a split is due")))
                .isEqualTo(TradeRefusalReason.OTHER);
    }
}
