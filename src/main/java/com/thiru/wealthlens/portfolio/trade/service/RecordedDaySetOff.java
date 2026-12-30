package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.EntryRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.SameDaySetOffRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.SameDaySetOffRefusal.Reason;
import com.thiru.wealthlens.portfolio.trade.dto.SameDaySetOffRequest;
import com.thiru.wealthlens.portfolio.trade.dto.SameDaySetOffResponse;
import com.thiru.wealthlens.portfolio.trade.dto.TradeAmendmentResponse;
import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeAmendmentEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.intake.InsideTenderWindow;
import com.thiru.wealthlens.portfolio.trade.service.intake.SameDaySetOff;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sets off one day's purchases of a share against its sales where they are already recorded as deliveries (W-641), as
 * {@link SameDaySetOff} does for a file being imported. The owner names the day: a share in the trade-for-trade segment is always
 * delivered, and no recorded field says a share was in it. All or nothing, and a second run finds nothing left to set off.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class RecordedDaySetOff {

    private final TransactionRepository transactionRepository;
    private final TradeAmendmentService tradeAmendmentService;
    private final HoldingKeyLock holdingKeyLock;
    private final HoldingRebuild holdingRebuild;
    private final DeliveryTradeCorrection deliveryTradeCorrection;
    private final IntradayTradeCorrection intradayTradeCorrection;
    private final ImportFileReads importFileReads;

    /** A trade that is now intraday, with the log row that says so. */
    private record Changed(TransactionEntity intraday, TradeAmendmentEntity logged) {
    }

    /** @throws BadRequestException where the day cannot be set off; nothing is then changed */
    public SameDaySetOffResponse setOff(UserMail userMail, SameDaySetOffRequest request) {
        HoldingKey key = new HoldingKey(userMail.getEmail(), request.stockCode(), request.brokerName(), request.accountHolderId());
        holdingKeyLock.holdFor(key);
        List<TransactionEntity> day = deliveriesOf(key, request);
        double matched = Math.min(quantity(day, TransactionType.BUY), quantity(day, TransactionType.SELL));
        if (matched <= 0) {
            return new SameDaySetOffResponse(0, List.of());
        }
        requireNoTender(request);

        List<Changed> changed = new ArrayList<>(turnIntraday(day, TransactionType.BUY, matched, request.reason()));
        changed.addAll(turnIntraday(day, TransactionType.SELL, matched, request.reason()));
        transactionRepository.flush();
        Set<String> becameIntraday = changed.stream().map(change -> change.intraday().getId()).collect(Collectors.toSet());
        deliveryTradeCorrection.priceDayAgain(userMail, key, request.transactionDate(), becameIntraday);
        HoldingRebuildResult result = holdingRebuild.rebuild(userMail, key);
        if (result.status() != HoldingRebuildStatus.REBUILT && result.status() != HoldingRebuildStatus.UNCHANGED) {
            throw EntryRefusal.of(result, named(request) + " not set off: " + result.reason());
        }
        changed.forEach(change -> intradayTradeCorrection.apply(userMail, change.intraday(), request.transactionDate(),
                change.logged().getId()));
        return new SameDaySetOffResponse(matched, tradeAmendmentService.named(changed.stream()
                .map(change -> TradeAmendmentResponse.from(change.logged(), change.intraday())).toList()));
    }

    /** The day's live deliveries, earliest first. */
    private List<TransactionEntity> deliveriesOf(HoldingKey key, SameDaySetOffRequest request) {
        List<TransactionEntity> day = transactionRepository.findRecordedInTradeOrder(key.email(), Set.of(key.stockCode())).stream()
                .filter(trade -> key.equals(HoldingKey.of(trade)) && request.exchangeName().equals(trade.getExchangeName())
                        && request.transactionDate().equals(trade.getTransactionDate()) && trade.getVoidedAt() == null)
                .toList();
        if (day.isEmpty()) {
            throw SameDaySetOffRefusal.of(Reason.NO_TRADE_THAT_DAY, "No trade of " + named(request) + " at " + request.brokerName() + " on "
                    + request.exchangeName() + " for this holder");
        }
        if (day.stream().anyMatch(trade -> trade.getAssetType() != AssetType.EQUITY || trade.getCorporateActionType() != null)) {
            throw SameDaySetOffRefusal.of(Reason.NOT_ONLY_SHARES_TRADED, named(request) + " not set off: only bought and sold shares are, and this day holds an entry"
                    + " that is not one");
        }
        return day.stream().filter(trade -> trade.getTradeNature() != TradeNature.INTRADAY).toList();
    }

    /** A sale into a buyback and its returned shares also read as a sale and a buy of one day. */
    private void requireNoTender(SameDaySetOffRequest request) {
        if (importFileReads.actions(request.stockCode(), CorporateActionType.TENDER_ACTIONS).stream()
                .anyMatch(action -> InsideTenderWindow.windowCovers(action, request.transactionDate()))) {
            throw SameDaySetOffRefusal.of(Reason.BUYBACK_OPEN, named(request) + " not set off: a buyback or open offer was open that day, so the sale may be"
                    + " into it");
        }
    }

    private List<Changed> turnIntraday(List<TransactionEntity> day, TransactionType side, double matched, String reason) {
        List<Changed> changed = new ArrayList<>();
        double left = matched;
        for (TransactionEntity trade : day) {
            if (trade.getTransactionType() == side && left > 0) {
                double taken = Math.min(left, trade.getQuantity());
                changed.add(turnIntraday(trade, taken, reason));
                left -= taken;
            }
        }
        return changed;
    }

    private Changed turnIntraday(TransactionEntity trade, double taken, String reason) {
        Map<String, Object> before = TradeAmendmentService.fieldsOf(trade);
        TransactionEntity intraday = DoubleUtil.equal(taken, trade.getQuantity()) ? trade : splitOff(trade, taken);
        intraday.setTradeNature(TradeNature.INTRADAY);
        transactionRepository.save(intraday);
        transactionRepository.save(trade);
        Map<String, Object> after = TradeAmendmentService.fieldsOf(trade);
        if (intraday != trade) {
            after.put("intradayPart", Map.of("transactionId", intraday.getId(), "quantity", taken));
        }
        return new Changed(intraday, tradeAmendmentService.log(trade, AmendmentKind.SAME_DAY_SET_OFF,
                TJsonMapper.writeValueAsString(before), TJsonMapper.writeValueAsString(after), reason));
    }

    /** The recorded trade keeps its id, its key and the delivered part, so the same file sent again still finds it settled. */
    private static TransactionEntity splitOff(TransactionEntity trade, double taken) {
        TransactionEntity part = new TransactionEntity();
        BeanUtils.copyProperties(trade, part, "id", "corporateActions", "sourceTempTransactionId", "tradeFingerprint");
        if (trade.getIdempotencyKey() != null) {
            part.setIdempotencyKey(trade.getIdempotencyKey() + SameDaySetOff.INTRADAY_KEY_SUFFIX);
        }
        double share = taken / trade.getQuantity();
        part.setBrokerCharges(TMoney.scale(trade.getBrokerCharges() * share));
        part.setMiscCharges(TMoney.scale(trade.getMiscCharges() * share));
        trade.setBrokerCharges(TMoney.scale(trade.getBrokerCharges() - part.getBrokerCharges()));
        trade.setMiscCharges(TMoney.scale(trade.getMiscCharges() - part.getMiscCharges()));
        resize(part, taken);
        resize(trade, trade.getQuantity() - taken);
        return part;
    }

    private static void resize(TransactionEntity trade, double quantity) {
        trade.setQuantity(quantity);
        trade.setTotalValue(trade.getPrice() * quantity);
    }

    private static double quantity(List<TransactionEntity> day, TransactionType side) {
        return day.stream().filter(trade -> trade.getTransactionType() == side).mapToDouble(TransactionEntity::getQuantity).sum();
    }

    private static String named(SameDaySetOffRequest request) {
        return request.stockCode() + " on " + request.transactionDate();
    }
}
