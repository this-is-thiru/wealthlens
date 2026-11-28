package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.HeldTradeResponse;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeStatus;
import com.thiru.wealthlens.portfolio.entity.HeldTradeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.HeldTradeRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.time.TLocalDate;
import com.thiru.wealthlens.shared.util.time.TLocalDateTime;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Broker-import rows held for the owner's answer (W-440e1; D-1063 C16 C17, D-1064). The upload key matches only identical rows, so
 * a trade entered by hand and the same trade in a broker's file would both record: a row resembling one entered by hand is held
 * instead, every later row of its stock, broker and holder waits behind it, and nothing else is imported, uploaded or entered
 * through V1 until the owner answers; V2 and corporate actions are refused for that stock only.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class HeldTradeService {

    /** The owner's margin (D-1063 C17): two prices this close are one trade written twice. */
    static final double SAME_TRADE_PRICE_MARGIN_RUPEES = 0.05;

    /** Binary arithmetic's own error on a difference of prices, far below a paisa. */
    private static final double ROUNDING_SLACK = 1e-9;

    /** A broker import's key; any other row was entered by hand (V2, V1, the template upload). */
    static final String IMPORT_KEY_PREFIX = "broker-trade:";

    private static final Set<HeldTradeStatus> OPEN = EnumSet.of(HeldTradeStatus.HELD, HeldTradeStatus.WAITING);

    private static final String HELD_TRADES_ROUTE = "GET /api/v1/me/portfolio/held-trades";

    private final HeldTradeRepository heldTradeRepository;
    private final TransactionRepository transactionRepository;

    /**
     * A trade entered by hand that {@code request} may be written again: same broker, holder, stock, side, date and quantity, the
     * price within {@link #SAME_TRADE_PRICE_MARGIN_RUPEES}. A corporate action's row and an imported row never match.
     */
    @Transactional(readOnly = true)
    public Optional<TransactionEntity> resembledTrade(UserMail userMail, AssetRequest request) {
        return transactionRepository.findByEmailAndBrokerNameAndAccountHolderAndStockCodeAndTransactionTypeAndTransactionDate(
                        userMail.getEmail(), request.getBrokerName(), request.getAccountHolder(), request.getStockCode(),
                        request.getTransactionType(), request.getTransactionDate()).stream()
                .filter(trade -> trade.getCorporateActionType() == null)
                .filter(trade -> trade.getIdempotencyKey() == null || !trade.getIdempotencyKey().startsWith(IMPORT_KEY_PREFIX))
                .filter(trade -> trade.getQuantity() != null && trade.getQuantity().doubleValue() == request.getQuantity())
                .filter(trade -> Math.abs(trade.getPrice() - request.getPrice()) <= SAME_TRADE_PRICE_MARGIN_RUPEES + ROUNDING_SLACK)
                .min(Comparator.comparing(TransactionEntity::getId));
    }

    /** Whether a row with this key is already settled: recorded, or answered as a trade already recorded. */
    @Transactional(readOnly = true)
    public boolean isSettled(UserMail userMail, String idempotencyKey) {
        return transactionRepository.findByEmailAndIdempotencyKey(userMail.getEmail(), idempotencyKey).isPresent()
                || heldTradeRepository.existsByEmailAndIdempotencyKey(userMail.getEmail(), idempotencyKey);
    }

    /**
     * Where a held row came from.
     *
     * @param unitDecimals the decimals the file rounds units to, for the fund sale's rounding allowance (D-1060); null when it does
     *                     not round
     */
    public record FileRow(String fileName, int row, Integer unitDecimals) {
    }

    public void holdResembling(UserMail userMail, AssetRequest request, FileRow fileRow, TransactionEntity resembled) {
        save(userMail, request, fileRow, HeldTradeStatus.HELD, resemblance(resembled), resembled.getId());
    }

    public void holdWaiting(UserMail userMail, AssetRequest request, FileRow fileRow) {
        save(userMail, request, fileRow, HeldTradeStatus.WAITING, "Waits for the held " + request.getStockCode() + " row before it",
                null);
    }

    private void save(UserMail userMail, AssetRequest request, FileRow fileRow, HeldTradeStatus status, String reason,
                      String resemblesId) {
        HeldTradeEntity held = new HeldTradeEntity();
        held.setEmail(userMail.getEmail());
        held.setStatus(status);
        held.setReason(reason);
        held.setResemblesId(resemblesId);
        held.setFileName(fileRow.fileName());
        held.setFileRow(fileRow.row());
        held.setIdempotencyKey(request.getIdempotencyKey());
        held.setStockCode(request.getStockCode());
        held.setStockName(request.getStockName());
        held.setExchangeName(request.getExchangeName());
        held.setBrokerName(request.getBrokerName());
        held.setAccountHolder(request.getAccountHolder());
        held.setAccountType(request.getAccountType());
        held.setAssetType(request.getAssetType());
        held.setTransactionType(request.getTransactionType());
        held.setQuantity(request.getQuantity());
        held.setPrice(request.getPrice());
        held.setTransactionDate(request.getTransactionDate());
        held.setOrderId(request.getOrderId());
        held.setExecutedAt(TLocalDateTime.atUtc(request.getOrderExecutionDateTime(), request.getTimezoneId()));
        held.setUnitDecimals(fileRow.unitDecimals());
        heldTradeRepository.save(held);
        log.info("Row {} of {} held: {}", fileRow.row(), fileRow.fileName(), reason);
    }

    private static String resemblance(TransactionEntity resembled) {
        return "Resembles your " + resembled.getTransactionType() + " of " + resembled.getQuantity() + " " + resembled.getStockCode()
                + " at " + resembled.getPrice() + " on " + resembled.getTransactionDate() + " (transaction " + resembled.getId()
                + "), not entered by an import";
    }

    /** Refuses {@code action} while any row is held or waiting: what it records could take a lot out of FIFO order. */
    @Transactional(readOnly = true)
    public void requireNoneOpen(UserMail userMail, String action) {
        long open = heldTradeRepository.countByEmailAndStatusIn(userMail.getEmail(), OPEN);
        if (open > 0) {
            throw new BadRequestException(open + " imported trades are held for your answer (" + HELD_TRADES_ROUTE
                    + "); answer them before " + action);
        }
    }

    /** Refuses a V2 trade of a stock, broker and holder with rows held or waiting. */
    @Transactional(readOnly = true)
    public void requireNoneOpenFor(UserMail userMail, String stockCode, BrokerName brokerName, String accountHolder) {
        if (heldTradeRepository.existsByEmailAndStockCodeAndBrokerNameAndAccountHolderAndStatusIn(userMail.getEmail(), stockCode,
                brokerName, accountHolder, OPEN)) {
            throw new BadRequestException(stockCode + " with " + brokerName + " for " + accountHolder + " has imported trades held for"
                    + " your answer (" + HELD_TRADES_ROUTE + "); answer them before recording another");
        }
    }

    /** Refuses a corporate action on a stock and broker with rows held or waiting: a held buy would miss it for good (C13a). */
    @Transactional(readOnly = true)
    public void requireNoneOpenFor(String email, String stockCode, BrokerName brokerName) {
        if (heldTradeRepository.existsByEmailAndStockCodeAndBrokerNameAndStatusIn(email, stockCode, brokerName, OPEN)) {
            throw new BadRequestException(stockCode + " with " + brokerName + " has imported trades held for your answer ("
                    + HELD_TRADES_ROUTE + "); answer them before performing its corporate actions");
        }
    }

    /**
     * The row the owner may answer: one held, or the first one waiting when nothing of its stock, broker and holder is held any
     * more (a release cut short).
     */
    @Transactional(readOnly = true)
    public HeldTradeEntity answerable(UserMail userMail, String id) {
        HeldTradeEntity held = heldTradeRepository.findByIdAndEmail(id, userMail.getEmail())
                .orElseThrow(() -> new BadRequestException("No held trade " + id + " of yours"));
        if (held.getStatus() == HeldTradeStatus.SAME_TRADE) {
            throw new BadRequestException("Row " + held.getFileRow() + " was already answered as the same trade");
        }
        if (held.getStatus() == HeldTradeStatus.WAITING) {
            boolean firstWithNoneHeld = rowsOf(held, HeldTradeStatus.HELD).isEmpty()
                    && rowsOf(held, HeldTradeStatus.WAITING).getFirst().getId().equals(id);
            if (!firstWithNoneHeld) {
                throw new BadRequestException("Row " + held.getFileRow() + " waits behind a held " + held.getStockCode()
                        + " row; answer that one");
            }
        }
        return held;
    }

    /** The rows waiting behind {@code held}'s stock, broker and holder, in the import's execution order. */
    @Transactional(readOnly = true)
    public List<HeldTradeEntity> waitingBehind(HeldTradeEntity held) {
        return rowsOf(held, HeldTradeStatus.WAITING);
    }

    private List<HeldTradeEntity> rowsOf(HeldTradeEntity held, HeldTradeStatus status) {
        return heldTradeRepository.findByEmailAndStockCodeAndBrokerNameAndAccountHolderAndStatusOrderByExecutedAtAscFileRowAsc(
                held.getEmail(), held.getStockCode(), held.getBrokerName(), held.getAccountHolder(), status);
    }

    public void answerSameTrade(String id) {
        HeldTradeEntity held = heldTradeRepository.findById(id).orElseThrow();
        held.setStatus(HeldTradeStatus.SAME_TRADE);
        heldTradeRepository.save(held);
    }

    /** A waiting row that, on release, resembles a trade entered by hand: held, so the rows after it keep waiting. */
    public String holdOnRelease(String id, TransactionEntity resembled) {
        return holdOnRelease(id, resemblance(resembled), resembled.getId());
    }

    /** A waiting row V2 refused on release: held with V2's reason, for the owner to drop or try again. */
    public String holdRefused(String id, String refusal) {
        return holdOnRelease(id, "Not recorded on release: " + refusal, null);
    }

    private String holdOnRelease(String id, String reason, String resemblesId) {
        HeldTradeEntity held = heldTradeRepository.findById(id).orElseThrow();
        held.setStatus(HeldTradeStatus.HELD);
        held.setReason(reason);
        held.setResemblesId(resemblesId);
        heldTradeRepository.save(held);
        return "row " + held.getFileRow() + " is held: " + reason;
    }

    /** Gone once recorded; called in the transaction that records it, so a refusal keeps it. */
    public void remove(String id) {
        heldTradeRepository.deleteById(id);
    }

    /** The V2 request the row is recorded through, as the import built it. */
    public static AssetRequest asRequest(HeldTradeEntity held) {
        AssetRequest request = new AssetRequest();
        request.setStockCode(held.getStockCode());
        request.setStockName(held.getStockName());
        request.setExchangeName(held.getExchangeName());
        request.setBrokerName(held.getBrokerName());
        request.setAccountHolder(held.getAccountHolder());
        request.setAccountType(held.getAccountType());
        request.setAssetType(held.getAssetType());
        request.setTransactionType(held.getTransactionType());
        request.setQuantity(held.getQuantity());
        request.setPrice(held.getPrice());
        request.setTransactionDate(held.getTransactionDate());
        request.setOrderId(held.getOrderId());
        request.setOrderExecutionDateTime(TLocalDateTime.atGivenZone(held.getExecutedAt(), "UTC", TLocalDate.TIME_ZONE_IST));
        request.setIdempotencyKey(held.getIdempotencyKey());
        return request;
    }

    /** Open rows in the import's execution order, the order they are answered in. */
    @Transactional(readOnly = true)
    public Page<HeldTradeResponse> heldTrades(UserMail userMail, Pageable pageable) {
        Pageable inExecutionOrder = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by("executedAt", "fileRow"));
        return heldTradeRepository.findByEmailAndStatusIn(userMail.getEmail(), OPEN, inExecutionOrder).map(HeldTradeResponse::from);
    }

    /** A name or symbol change reaches held rows as it reaches recorded ones: those dated before its record date. */
    public void renameStock(String stockCode, String toStockCode, String toStockName, LocalDate recordDate) {
        List<HeldTradeEntity> held = heldTradeRepository.findByStockCodeAndTransactionDateBefore(stockCode, recordDate);
        for (HeldTradeEntity row : held) {
            row.setStockCode(toStockCode);
            row.setStockName(toStockName);
        }
        heldTradeRepository.saveAll(held);
    }

    public void deleteByEmail(String email) {
        heldTradeRepository.deleteByEmail(email);
    }
}
