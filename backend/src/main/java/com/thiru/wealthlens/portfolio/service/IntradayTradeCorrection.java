package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.brokercharges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.brokercharges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.dto.HoldingCorrected;
import com.thiru.wealthlens.portfolio.dto.context.ProfitLossContext;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a correction of an intraday trade changes besides the trade (W-624). The trade makes no lot, so the holding's rebuild passes
 * it by: its charges, the charge summary of its year and the tax drafts of that year are brought up to date here.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class IntradayTradeCorrection {

    private static final List<ChargeEvent> TRADE_CHARGE_EVENTS = List.of(ChargeEvent.BUY, ChargeEvent.SELL);

    private final ChargeRecordingGateway chargeRecordingGateway;
    private final UserChargeRepository userChargeRepository;
    private final ProfitAndLossService profitAndLossService;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Prices the corrected trade again, or drops the charges of a voided one, and folds again the years it was and is in.
     *
     * @param trade the trade as corrected
     * @param tradedOnBefore the day it was dated before the correction
     * @param amendmentId the {@code trade_amendments} row that records the correction
     */
    public void apply(UserMail userMail, TransactionEntity trade, LocalDate tradedOnBefore, String amendmentId) {
        if (trade.getVoidedAt() != null) {
            userChargeRepository.deleteByEmailAndTransactionId(trade.getEmail(), trade.getId());
        } else {
            chargeRecordingGateway.record(userMail, contextOf(trade));
        }
        List<FinancialYear> years = Stream.of(tradedOnBefore, trade.getTransactionDate()).map(FinancialYear::containing)
                .distinct().toList();
        years.forEach(year -> refoldCharges(trade, year));
        eventPublisher.publishEvent(new HoldingCorrected(trade.getEmail(), trade.getAccountHolderId(), amendmentId,
                years.stream().map(FinancialYear::label).toList()));
    }

    private void refoldCharges(TransactionEntity trade, FinancialYear year) {
        profitAndLossService.recomputeCharges(trade.getEmail(), trade.getAccountHolderId(), year.label(),
                userChargeRepository.findByEmailAndAccountHolderIdAndEventInAndTransactionDateBetween(trade.getEmail(),
                        trade.getAccountHolderId(), TRADE_CHARGE_EVENTS, year.startsOn(), year.endsOn()));
    }

    /** The segment priced is the trade's nature, not the one it names: a broker file writes every trade under delivery (W-615). */
    private static ProfitLossContext contextOf(TransactionEntity trade) {
        return new ProfitLossContext(trade.getId(), trade.getQuantity(), trade.getTransactionDate(), trade.getPrice(),
                trade.getStockCode(), trade.getBrokerName(), trade.getExchangeName(), trade.getAssetType(),
                trade.getTransactionType(), trade.getCorporateActionType(), trade.getAccountHolderId(), List.of(),
                TradeSegment.INTRADAY);
    }
}
