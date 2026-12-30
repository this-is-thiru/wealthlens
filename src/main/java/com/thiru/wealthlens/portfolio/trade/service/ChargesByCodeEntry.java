package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.charges.entity.ChargeCatalogueEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeCatalogueRepository;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrected;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.ChargesByCodeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.ChargesByCodeRefusal.Reason;
import com.thiru.wealthlens.portfolio.trade.dto.ChargesByCodeRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TradeAmendmentResponse;
import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeAmendmentEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeAmendmentRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.enums.EntityStatus;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Breaks a recorded sale's charges down by code where none was kept (W-644), so its gain can be worked out: which charges reduce a
 * gain is decided per code. The codes must add up to the charge already recorded, so no cost, profit or holding changes. A trade the
 * charge engine priced is refused, since a rebuild reads its charges from the engine's record and would drop the entry.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class ChargesByCodeEntry {

    private final TransactionRepository transactionRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final TradeAmendmentRepository tradeAmendmentRepository;
    private final TradeAmendmentService tradeAmendmentService;
    private final ChargeCatalogueRepository chargeCatalogueRepository;
    private final HoldingKeyLock holdingKeyLock;
    private final ApplicationEventPublisher eventPublisher;

    /** @throws BadRequestException where the sale or the codes cannot be taken; nothing is then changed */
    public TradeAmendmentResponse enter(UserMail userMail, String saleId, ChargesByCodeRequest request) {
        TransactionEntity sale = transactionRepository.findById(saleId)
                .filter(trade -> userMail.getEmail().equals(trade.getEmail()) && trade.getTransactionType() == TransactionType.SELL)
                .orElseThrow(() -> ChargesByCodeRefusal.ofSale(Reason.SALE_NOT_ON_FILE, "No sale " + saleId + " of yours"));
        if (sale.getTradeFlow() == TradeFlow.V2) {
            throw ChargesByCodeRefusal.ofSale(Reason.PRICED_BY_RATE_CARD, "The sale " + saleId + " is priced by its broker's rate card; add the card for its date and"
                    + " record the sale again");
        }
        holdingKeyLock.holdFor(HoldingKey.of(sale));
        List<TradeOutcomeEntity> rows = tradeOutcomeRepository.findByEmailAndSourceSellTransactionIdOrderById(sale.getEmail(), saleId);
        boolean enteredBefore = tradeAmendmentRepository.existsByEmailAndTransactionIdAndKind(sale.getEmail(), saleId,
                AmendmentKind.CHARGES_BY_CODE);

        List<TradeOutcomeEntity> bought = openRows(Side.BUY, rows, enteredBefore);
        List<TradeOutcomeEntity> sold = openRows(Side.SELL, rows, enteredBefore);
        if (bought.isEmpty() && sold.isEmpty()) {
            throw ChargesByCodeRefusal.ofSale(Reason.NOTHING_TO_BREAK_DOWN, "The sale " + saleId + " has no charges without a breakdown");
        }

        String before = TJsonMapper.writeValueAsString(fieldsOf(rows));
        breakDown(Side.BUY, bought, request.buyCharges());
        breakDown(Side.SELL, sold, request.sellCharges());
        tradeOutcomeRepository.saveAll(rows);
        TradeAmendmentEntity logged = tradeAmendmentService.log(sale, AmendmentKind.CHARGES_BY_CODE, before,
                TJsonMapper.writeValueAsString(fieldsOf(rows)), request.reason());
        eventPublisher.publishEvent(new HoldingCorrected(sale.getEmail(), sale.getAccountHolderId(), logged.getId(),
                List.of(FinancialYear.containing(sale.getTransactionDate()).label())));
        return tradeAmendmentService.named(List.of(TradeAmendmentResponse.from(logged, sale))).getFirst();
    }

    /** The rows whose charge on the side has no breakdown; one entered here earlier may be entered again, to correct it. */
    private static List<TradeOutcomeEntity> openRows(Side side, List<TradeOutcomeEntity> rows, boolean enteredBefore) {
        return rows.stream().filter(row -> side.charge(row) != 0 && (enteredBefore || side.breakup(row).isEmpty())).toList();
    }

    private void breakDown(Side side, List<TradeOutcomeEntity> open, Map<String, Double> entered) {
        long recorded = open.stream().mapToLong(row -> paise(side.charge(row))).sum();
        Map<String, Long> left = new TreeMap<>();
        entered.forEach((code, amount) -> left.put(requireActive(side, code), paise(requireAmount(side, code, amount))));
        long named = left.values().stream().mapToLong(Long::longValue).sum();
        if (named != recorded) {
            throw ChargesByCodeRefusal.ofTotal(side.trade, rupees(named), rupees(recorded), "The " + side.label + " charges entered add up to ₹" + rupees(named) + " and those recorded"
                    + " without a breakdown to ₹" + rupees(recorded) + "; they must be equal");
        }
        if (!open.isEmpty() && !left.containsKey(CapitalGainsSummaryService.STT)) {
            requireVenue(side, open);
            // A line at nil leaves whether the trade was chargeable to the law; no line at all would say it was not charged (D-292)
            left.put(CapitalGainsSummaryService.STT, 0L);
        }
        long remaining = recorded;
        for (TradeOutcomeEntity row : open) {
            long charge = paise(side.charge(row));
            side.setBreakup(row, shareOf(charge, remaining, left));
            remaining -= charge;
        }
    }

    private static void requireVenue(Side side, List<TradeOutcomeEntity> open) {
        if (open.stream().anyMatch(row -> !side.venueRecorded(row))) {
            throw ChargesByCodeRefusal.ofCode(Reason.STT_NEEDED, side.trade, CapitalGainsSummaryService.STT, "The exchange or segment of the " + side.label + " is not recorded, so state its STT too, 0"
                    + " where none was charged");
        }
    }

    /**
     * One row's part of what is left of each code, in proportion to its charge, adding up to that charge exactly: each share is cut
     * to the paisa and the paise over go to the codes in turn. The last row's charge is all that is left, so it takes the rest.
     */
    private static Map<String, Double> shareOf(long charge, long remaining, Map<String, Long> left) {
        Map<String, Long> shares = new LinkedHashMap<>();
        left.forEach((code, amount) -> shares.put(code, remaining == 0 ? 0L : amount * charge / remaining));
        long over = charge - shares.values().stream().mapToLong(Long::longValue).sum();
        for (String code : new ArrayList<>(shares.keySet())) {
            long added = Math.min(over, Math.min(1, left.get(code) - shares.get(code)));
            shares.merge(code, added, Long::sum);
            over -= added;
        }
        shares.forEach((code, share) -> left.merge(code, -share, Long::sum));
        Map<String, Double> breakup = new LinkedHashMap<>();
        shares.forEach((code, share) -> breakup.put(code, rupees(share).doubleValue()));
        return breakup;
    }

    private String requireActive(Side side, String code) {
        return chargeCatalogueRepository.findByCode(code).filter(charge -> charge.getStatus() == EntityStatus.ACTIVE)
                .map(ChargeCatalogueEntity::getCode)
                .orElseThrow(() -> ChargesByCodeRefusal.ofCode(Reason.CODE_NOT_KNOWN, side.trade, code, code + " is not a charge code; the codes are at GET"
                        + " /api/v1/me/charges/charge-catalogue"));
    }

    private static double requireAmount(Side side, String code, double amount) {
        if (amount < 0 || BigDecimal.valueOf(amount).stripTrailingZeros().scale() > 2) {
            throw ChargesByCodeRefusal.ofCode(Reason.AMOUNT_NOT_IN_PAISE, side.trade, code, "The amount of " + code + " must be nil or more, in rupees and paise");
        }
        return amount;
    }

    private static long paise(double rupees) {
        return Math.round(rupees * 100);
    }

    private static BigDecimal rupees(long paise) {
        return BigDecimal.valueOf(paise, 2);
    }

    private static List<Map<String, Object>> fieldsOf(List<TradeOutcomeEntity> rows) {
        return rows.stream().map(row -> Map.<String, Object>of("saleRowId", row.getId(), "buyCharges", Side.BUY.breakup(row),
                "sellCharges", Side.SELL.breakup(row))).toList();
    }

    /** The two sides of a sale row, each with its own charge and breakdown. */
    private enum Side {
        BUY(TransactionType.BUY, "purchase"),
        SELL(TransactionType.SELL, "sale");

        private final TransactionType trade;
        private final String label;

        Side(TransactionType trade, String label) {
            this.trade = trade;
            this.label = label;
        }

        double charge(TradeOutcomeEntity row) {
            return this == BUY ? row.getBuyBrokerCharges() : row.getSellBrokerCharges();
        }

        Map<String, Double> breakup(TradeOutcomeEntity row) {
            Map<String, Double> breakup = this == BUY ? row.getBuyChargeBreakup() : row.getSellChargeBreakup();
            return breakup == null ? Map.of() : breakup;
        }

        void setBreakup(TradeOutcomeEntity row, Map<String, Double> breakup) {
            if (this == BUY) {
                row.setBuyChargeBreakup(breakup);
            } else {
                row.setSellChargeBreakup(breakup);
            }
        }

        boolean venueRecorded(TradeOutcomeEntity row) {
            return this == BUY ? row.getBuyExchangeName() != null && row.getBuySegment() != null
                    : row.getSellExchangeName() != null && row.getSellSegment() != null;
        }
    }
}
