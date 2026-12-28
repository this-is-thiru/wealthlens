package com.thiru.wealthlens.portfolio.importing.service;

import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.SecurityMovementService;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerCredit;
import com.thiru.wealthlens.portfolio.importing.dto.ImportRefusal;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.StockRenameService;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TradeRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeResolution;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeRefusalReason;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService.HeldTradeAttempt;
import com.thiru.wealthlens.portfolio.trade.service.TradeFingerprint;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The IPO credits of a broker's file (W-540l2, W-540q8): each is recorded through {@link SecurityMovementService#record} on its stated
 * depository credit date, and a repeat is found from the holder's live IPO credits rather than a key. A credit of a stock not on file is
 * held as every other such row is (W-650d), and recorded here once the stock is.
 */
@Component
@RequiredArgsConstructor
public class BrokerCreditImport {

    private static final double PRICE_ROUNDING_SLACK = 1e-9;

    /** A safe upper bound for the database's date column when every trade of a stock is asked for. */
    private static final LocalDate LAST_TRADE_DATE = LocalDate.of(9999, 12, 31);

    private final InstrumentAliasService instrumentAliasService;
    private final StockRenameService stockRenameService;
    private final HeldTradeService heldTradeService;
    private final SecurityMovementService securityMovementService;
    private final SecurityMovementRepository securityMovementRepository;
    private final TransactionRepository transactionRepository;
    private final HoldingKeyLock holdingKeyLock;

    /** One credit of the file, checked. @param stockCode empty while the instrument it names is not on file */
    record CreditRow(BrokerCredit credit, BrokerName brokerName, String holderId, LocalDate creditDate, Optional<String> stockCode) {

        private HoldingKey key(String email) {
            return new HoldingKey(email, stockCode.orElseThrow(), brokerName, holderId);
        }

        private String notes() {
            return "Dated " + credit.statementDate() + " in the broker's tradebook";
        }
    }

    record CreditOutcome(int recorded, int repeated, int held) {

        static final CreditOutcome NONE = new CreditOutcome(0, 0, 0);

        boolean wroteRows() {
            return recorded + held > 0;
        }
    }

    private record CreditKey(String stockCode, double quantity, double unitCost) {
    }

    /** Checks every credit before anything is recorded: each has its date, each date its row, and each known stock its ISIN and code. */
    List<CreditRow> rows(BrokerName brokerName, AccountHolderEntity holder, List<BrokerCredit> credits, Map<String, LocalDate> creditDates) {
        if (credits.isEmpty()) {
            if (!creditDates.isEmpty()) {
                String symbol = creditDates.keySet().iterator().next();
                throw ImportRefusal.ofStock(ImportRefusal.Reason.IPO_CREDIT_DATE_NOT_USED, symbol,
                        "ipoCreditDate names \"" + symbol + "\", but the file has no IPO row");
            }
            return List.of();
        }
        Set<String> creditSymbols = new LinkedHashSet<>();
        for (BrokerCredit credit : credits) {
            creditSymbols.add(credit.instrument());
        }
        for (String symbol : creditDates.keySet()) {
            if (!creditSymbols.contains(symbol)) {
                throw ImportRefusal.ofStock(ImportRefusal.Reason.IPO_CREDIT_DATE_NOT_USED, symbol,
                        "ipoCreditDate names \"" + symbol + "\", which no IPO row in the file has");
            }
        }
        List<CreditRow> rows = new ArrayList<>();
        for (BrokerCredit credit : credits) {
            LocalDate creditDate = creditDates.get(credit.instrument());
            if (creditDate == null) {
                throw ImportRefusal.atRow(ImportRefusal.Reason.IPO_CREDIT_DATE_MISSING, credit.row(), credit.instrument(),
                        credit.statementDate(), "Row " + credit.row() + ", \"" + credit.instrument()
                        + "\": no IPO credit date for the file's date " + credit.statementDate()
                        + "; send ipoCreditDate=" + credit.instrument() + ":yyyy-MM-dd");
            }
            Optional<String> stockCode = instrumentAliasService.stockCodeOf(credit.instrumentKind(), brokerName, credit.instrument());
            if (stockCode.isPresent()) {
                requireCurrentCode(credit.row(), stockCode.get());
                requireIsin(credit.row(), stockCode.get(), creditDate);
            }
            rows.add(new CreditRow(credit, brokerName, holder.getId(), creditDate, stockCode));
        }
        return rows;
    }

    /** A retired code is refused before any row is recorded, as the file's other checks are (W-356b Q3a). */
    void requireCurrentCode(int row, String stockCode) {
        try {
            stockRenameService.requireCurrentCode(stockCode);
        } catch (IllegalArgumentException retired) {
            String message = "Row " + row + ": " + retired.getMessage();
            throw TradeRefusal.reasonOf(retired) == TradeRefusalReason.STOCK_RENAMED
                    ? ImportRefusal.atRow(ImportRefusal.Reason.STOCK_RENAMED, row, stockCode, message) : new BadRequestException(message);
        }
    }

    private void requireIsin(int row, String stockCode, LocalDate creditDate) {
        try {
            instrumentAliasService.tradedIsin(stockCode, creditDate, Optional.empty());
        } catch (BadRequestException refused) {
            throw ImportRefusal.atRow(ImportRefusal.Reason.ISIN_NOT_ON_FILE, row, stockCode, creditDate, "Row " + row + ": " + refused.getMessage());
        }
    }

    /** Records the credits in the caller's transaction, holding those whose stock is not on file. */
    CreditOutcome recordUnderLock(UserMail userMail, String fileName, List<CreditRow> rows) {
        String email = userMail.getEmail();
        List<CreditRow> known = rows.stream().filter(row -> row.stockCode().isPresent()).toList();
        known.stream().map(row -> row.key(email)).distinct().sorted(HoldingKey.READING_ORDER).forEach(holdingKeyLock::holdFor);
        Map<String, List<SecurityMovementEntity>> storedByStock = new LinkedHashMap<>();
        for (CreditRow row : known) {
            storedByStock.computeIfAbsent(row.stockCode().orElseThrow(), stockCode ->
                    securityMovementRepository.findByEmailAndAccountHolderIdAndStockCodeAndReasonCodeAndVoidedFalse(
                            email, row.holderId(), stockCode, MovementReasonCode.IPO_CREDIT));
        }
        known.forEach(row -> refuseUnmatchedAndHandEnteredBuy(email, row, known, storedByStock.get(row.stockCode().orElseThrow())));
        int recorded = 0;
        int repeated = 0;
        int held = 0;
        Map<CreditKey, Integer> occurrences = new HashMap<>();
        for (CreditRow row : rows) {
            BrokerCredit credit = row.credit();
            CreditKey key = new CreditKey(row.stockCode().orElse(credit.instrument()), credit.quantity(), credit.unitPrice());
            int occurrence = occurrences.merge(key, 1, Integer::sum);
            boolean settled;
            if (row.stockCode().isEmpty()) {
                settled = !hold(userMail, fileName, row, occurrence);
                held += settled ? 0 : 1;
            } else {
                settled = storedByStock.get(key.stockCode()).stream().filter(stored -> isSameCredit(stored, row)).count() >= occurrence;
                if (!settled) {
                    record(userMail, row);
                    recorded++;
                }
            }
            repeated += settled ? 1 : 0;
        }
        return new CreditOutcome(recorded, repeated, held);
    }

    private void record(UserMail userMail, CreditRow row) {
        BrokerCredit credit = row.credit();
        try {
            securityMovementService.record(userMail, movement(row.holderId(), row.brokerName(), row.stockCode().orElseThrow(), row.creditDate(),
                    credit.reasonCode(), asRequest(row)));
        } catch (BadRequestException refused) {
            throw ExplainedRefusalException.reworded(refused, "Row " + credit.row() + ": " + refused.getMessage());
        }
    }

    private SecurityMovementRequest movement(String holderId, BrokerName brokerName, String stockCode, LocalDate creditDate,
                                             MovementReasonCode reasonCode, AssetRequest credit) {
        String isin = instrumentAliasService.tradedIsin(stockCode, creditDate, Optional.empty());
        return new SecurityMovementRequest(holderId, brokerName, credit.getAssetType(), stockCode, credit.getStockName(), isin,
                MovementDirection.CREDIT, reasonCode, credit.getQuantity(), creditDate, credit.getPrice(), null, 0.0, credit.getComment(),
                null, null, null, null, null, null, null, null, null);
    }

    /** The credit as the held rows keep every trade: a purchase at the issue price on the credit date. */
    private static AssetRequest asRequest(CreditRow row) {
        BrokerCredit credit = row.credit();
        AssetRequest request = new AssetRequest();
        request.setStockCode(row.stockCode().orElse(credit.instrument()));
        request.setStockName(credit.symbol());
        request.setBrokerName(row.brokerName());
        request.setAccountHolderId(row.holderId());
        request.setAssetType(credit.assetType());
        request.setTransactionType(TransactionType.BUY);
        request.setQuantity(credit.quantity());
        request.setPrice(credit.unitPrice());
        request.setTransactionDate(row.creditDate());
        request.setOrderExecutionDateTime(row.creditDate().atStartOfDay());
        request.setComment(row.notes());
        return request;
    }

    /** Whether the credit is newly held; one held before, or answered as no trade, is not held again. */
    private boolean hold(UserMail userMail, String fileName, CreditRow row, int occurrence) {
        AssetRequest request = asRequest(row);
        request.setIdempotencyKey(HeldTradeService.IMPORT_KEY_PREFIX + row.credit().reasonCode() + ":"
                + TradeFingerprint.ofRow(userMail.getEmail(), request, row.holderId()) + ":" + occurrence);
        if (heldTradeService.isSettled(userMail, request.getIdempotencyKey())) {
            return false;
        }
        heldTradeService.holdUnknownCredit(userMail, request, new HeldTradeService.Origin(HeldTradeSource.BROKER_IMPORT, TradeFlow.V2,
                new HeldTradeService.FileRow(fileName, row.credit().row(), null)), row.credit().instrumentKind(), row.credit().reasonCode());
        return true;
    }

    /** Records a held credit whose stock is now on file, and closes its row, in one transaction. */
    @Transactional
    public HeldTradeAttempt recordHeld(UserMail userMail, PendingTradeEntity row) {
        if (!heldTradeService.markRecordedIfPending(row, PendingTradeResolution.RECORD, null, null)) {
            return new HeldTradeAttempt("Pending trade " + row.getId() + " was already answered", false, Optional.empty());
        }
        AssetRequest credit = HeldTradeService.asRequest(row);
        handEnteredBuy(row.getEmail(), HoldingKey.of(row), credit.getQuantity(), credit.getPrice()).ifPresent(buy -> {
            throw TradeRefusal.of(TradeRefusalReason.ENTERED_BY_HAND, handEnteredBuyRefusal(row.getStockCode(), buy));
        });
        securityMovementService.record(userMail, movement(row.getAccountHolderId(), row.getBrokerName(), row.getStockCode(),
                row.getTransactionDate(), row.getMovementReason(), credit));
        return new HeldTradeAttempt("Recorded the " + row.getMovementReason() + " of " + row.getStockCode(), true, Optional.empty());
    }

    private void refuseUnmatchedAndHandEnteredBuy(String email, CreditRow credit, List<CreditRow> credits, List<SecurityMovementEntity> stored) {
        String stockCode = credit.stockCode().orElseThrow();
        List<CreditRow> fileRows = credits.stream().filter(row -> row.stockCode().equals(credit.stockCode())).toList();
        for (SecurityMovementEntity movement : stored) {
            if (fileRows.stream().noneMatch(row -> isSameCredit(movement, row))) {
                throw ImportRefusal.atRow(ImportRefusal.Reason.IPO_CREDIT_NOT_IN_FILE, credit.credit().row(), stockCode, movement.getMovementDate(),
                        "Row " + credit.credit().row() + ": the holder already has an IPO credit of " + stockCode + " with id " + movement.getId() + " that no row of this file matches");
            }
        }
        handEnteredBuy(email, credit.key(email), credit.credit().quantity(), credit.credit().unitPrice()).ifPresent(buy -> {
            throw ImportRefusal.atRow(ImportRefusal.Reason.IPO_ENTERED_BY_HAND, credit.credit().row(), stockCode, buy.getTransactionDate(),
                    "Row " + credit.credit().row() + ": " + handEnteredBuyRefusal(stockCode, buy));
        });
    }

    private static String handEnteredBuyRefusal(String stockCode, TransactionEntity buy) {
        return "the holder already has a BUY of " + stockCode + " with id " + buy.getId() + " at " + buy.getPrice() + ", within "
                + HeldTradeService.SAME_TRADE_PRICE_MARGIN_RUPEES
                + " of this IPO's price; an IPO entered by hand as a trade is not imported again";
    }

    private Optional<TransactionEntity> handEnteredBuy(String email, HoldingKey key, double quantity, double unitPrice) {
        return transactionRepository.findByEmailAndStockCodeAndTransactionDateBefore(email, key.stockCode(), LAST_TRADE_DATE)
                .stream()
                .filter(trade -> Objects.equals(trade.getAccountHolderId(), key.accountHolderId()))
                .filter(trade -> trade.getBrokerName() == key.brokerName())
                .filter(trade -> trade.getTransactionType() == TransactionType.BUY)
                .filter(trade -> trade.getCorporateActionType() == null)
                .filter(trade -> !HeldTradeService.isImported(trade))
                .filter(trade -> trade.getVoidedAt() == null)
                .filter(trade -> trade.getQuantity() != null && DoubleUtil.equal(trade.getQuantity(), quantity))
                .filter(trade -> Math.abs(trade.getPrice() - unitPrice)
                        <= HeldTradeService.SAME_TRADE_PRICE_MARGIN_RUPEES + PRICE_ROUNDING_SLACK)
                .findFirst();
    }

    private static boolean isSameCredit(SecurityMovementEntity stored, CreditRow row) {
        return stored.getDirection() == MovementDirection.CREDIT
                && stored.getReasonCode() == MovementReasonCode.IPO_CREDIT
                && Objects.equals(stored.getAccountHolderId(), row.holderId())
                && stored.getBrokerName() == row.brokerName()
                && Objects.equals(stored.getStockCode(), row.stockCode().orElseThrow())
                && DoubleUtil.equal(stored.getQuantity(), row.credit().quantity())
                && stored.statedUnitCost().filter(cost -> DoubleUtil.equal(cost, row.credit().unitPrice())).isPresent();
    }
}
