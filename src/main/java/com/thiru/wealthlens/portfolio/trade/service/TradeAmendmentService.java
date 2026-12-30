package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.dto.EntryRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrectionFilter;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.CorrectionEffect;
import com.thiru.wealthlens.portfolio.trade.dto.TradeAmendmentRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TradeAmendmentResponse;
import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.entity.TradeAmendmentEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeAmendmentRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.web.RequestIdFilter;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Correcting a trade (W-540k K1): {@code VOID} marks it voided, {@code AMEND} changes its quantity, price or date, each recorded
 * in the append-only {@code trade_amendments} log, and the key is rebuilt in the same transaction under its lock. A correction
 * that makes the replay refuse writes nothing. An intraday trade makes no lot, so its charges, its year's charge summary and the
 * tax drafts are corrected by {@link IntradayTradeCorrection} (W-624); a delivery trade is priced again by
 * {@link DeliveryTradeCorrection} before the rebuild, which reads the recorded charges (W-618).
 */
@Service
@Transactional
@RequiredArgsConstructor
public class TradeAmendmentService {

    private final TransactionRepository transactionRepository;
    private final TradeAmendmentRepository tradeAmendmentRepository;
    private final HoldingKeyLock holdingKeyLock;
    private final HoldingRebuild holdingRebuild;
    private final IntradayTradeCorrection intradayTradeCorrection;
    private final DeliveryTradeCorrection deliveryTradeCorrection;
    private final InstrumentService instrumentService;
    private final AccountHolders accountHolders;
    private final Clock clock;

    public TradeAmendmentResponse amend(UserMail userMail, String transactionId, TradeAmendmentRequest request) {
        TransactionEntity trade = transactionRepository.findById(transactionId)
                .filter(row -> userMail.getEmail().equals(row.getEmail()))
                .orElseThrow(() -> EntryRefusal.of(EntryRefusalReason.NOT_ON_FILE, "No trade " + transactionId + " of yours"));
        if (trade.getCorporateActionType() != null) {
            throw EntryRefusal.of(EntryRefusalReason.MADE_BY_CORPORATE_ACTION, "Trade " + transactionId
                    + " was derived from a corporate action; correct it through its action");
        }
        if (trade.getVoidedAt() != null) {
            throw EntryRefusal.of(EntryRefusalReason.ALREADY_VOIDED, "Trade " + transactionId + " is already voided");
        }
        HoldingKey key = new HoldingKey(trade.getEmail(), trade.getStockCode(), trade.getBrokerName(),
                trade.getAccountHolderId());
        holdingKeyLock.holdFor(key);

        String before = TJsonMapper.writeValueAsString(fieldsOf(trade));
        LocalDate tradedOnBefore = trade.getTransactionDate();
        if (request.kind() == AmendmentKind.VOID) {
            trade.setVoidedAt(LocalDateTime.now(ZoneOffset.UTC));
        } else {
            applyAmendment(trade, request);
        }
        transactionRepository.save(trade);
        String after = TJsonMapper.writeValueAsString(fieldsOf(trade));

        TradeAmendmentEntity saved = log(trade, request.kind(), before, after, request.reason());

        boolean intraday = trade.getTradeNature() == TradeNature.INTRADAY;
        if (!intraday) {
            deliveryTradeCorrection.priceAgain(userMail, key, trade, tradedOnBefore);
        }
        HoldingRebuildResult result = holdingRebuild.rebuild(userMail, key);
        if (result.status() != HoldingRebuildStatus.REBUILT && result.status() != HoldingRebuildStatus.UNCHANGED) {
            throw EntryRefusal.of(result, "Trade " + transactionId + " not corrected: " + result.reason());
        }
        if (intraday) {
            intradayTradeCorrection.apply(userMail, trade, tradedOnBefore, saved.getId());
        }
        return named(List.of(TradeAmendmentResponse.of(saved, trade,
                CorrectionEffect.of(result, instrumentService.labelsOf(CorrectionEffect.stocksOf(result)))))).getFirst();
    }

    /** Adds one correction of {@code trade} to the log. */
    public TradeAmendmentEntity log(TransactionEntity trade, AmendmentKind kind, String before, String after, String reason) {
        TradeAmendmentEntity amendment = new TradeAmendmentEntity();
        amendment.setEmail(trade.getEmail());
        amendment.setTransactionId(trade.getId());
        amendment.setKind(kind);
        amendment.setBeforeJson(before);
        amendment.setAfterJson(after);
        amendment.setReason(reason);
        // The app's own id for this request (RequestIdFilter), never one the caller sends, so the audit row cannot be forged
        RequestIdFilter.current().ifPresent(amendment::setRequestId);
        return tradeAmendmentRepository.save(amendment);
    }

    @Transactional(readOnly = true)
    public Page<TradeAmendmentResponse> amendments(UserMail userMail, HoldingCorrectionFilter filter, Pageable pageable) {
        Page<TradeAmendmentEntity> page = tradeAmendmentRepository.pageForEmail(userMail.getEmail(), filter.stockCode(), filter.brokerName(),
                filter.accountHolderId(), pageable);
        Map<String, TransactionEntity> trades = transactionRepository.findAllById(page.stream().map(TradeAmendmentEntity::getTransactionId).toList())
                .stream().collect(Collectors.toMap(TransactionEntity::getId, Function.identity()));
        List<TradeAmendmentResponse> answers = page.getContent().stream()
                .map(row -> TradeAmendmentResponse.from(row, trades.get(row.getTransactionId()))).toList();
        return new PageImpl<>(named(answers), page.getPageable(), page.getTotalElements());
    }

    /** The answers with their holders' names, all read together (W-929). */
    @Transactional(readOnly = true)
    public List<TradeAmendmentResponse> named(List<TradeAmendmentResponse> amendments) {
        Map<String, String> holders = accountHolders.names(amendments.stream().map(TradeAmendmentResponse::accountHolderId).collect(Collectors.toSet()));
        return amendments.stream().map(amendment -> amendment.withAccountHolderName(holders.get(amendment.accountHolderId()))).toList();
    }

    /** Erases the user's amendment log, with the rest of their records (W-540k F1). */
    public void deleteByEmail(String email) {
        tradeAmendmentRepository.deleteByEmail(email);
    }

    private void applyAmendment(TransactionEntity trade, TradeAmendmentRequest request) {
        if (request.quantity() != null) {
            if (request.quantity() <= 0) {
                throw EntryRefusal.of(EntryRefusalReason.QUANTITY_NOT_ABOVE_NIL, "An amended quantity must be above zero");
            }
            trade.setQuantity(request.quantity());
        }
        if (request.price() != null) {
            if (request.price() < 0) {
                throw EntryRefusal.of(EntryRefusalReason.PRICE_BELOW_NIL, "An amended price cannot be negative");
            }
            trade.setPrice(request.price());
        }
        if (request.transactionDate() != null) {
            if (request.transactionDate().isAfter(LocalDate.now(clock))) {
                throw EntryRefusal.of(EntryRefusalReason.DATED_IN_THE_FUTURE, "A trade cannot be dated in the future: " + request.transactionDate());
            }
            trade.setTransactionDate(request.transactionDate());
        }
    }

    static Map<String, Object> fieldsOf(TransactionEntity trade) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("quantity", trade.getQuantity());
        fields.put("price", trade.getPrice());
        fields.put("transactionDate", trade.getTransactionDate());
        fields.put("tradeNature", trade.getTradeNature());
        fields.put("voidedAt", trade.getVoidedAt());
        return fields;
    }
}
