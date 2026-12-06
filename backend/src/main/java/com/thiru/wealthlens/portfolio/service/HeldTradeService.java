package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.HeldTradeResponse;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.entity.HeldTradeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.HeldTradeRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.time.TLocalDateTime;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trades held for the owner's answer (W-440e1, W-440e2; D-1063 C16 C17, D-1064, D-1065). The upload key matches only identical rows,
 * so a trade entered by hand and the same trade in a broker's file would both record: whichever comes second is held instead — an
 * import row resembling a trade entered by hand, or a trade entered by hand (V2, V1, the template upload) resembling an imported
 * one — every later row of its stock, broker and holder in its file waits behind it, and nothing else is imported, uploaded or
 * entered through V1 until the owner answers; V2 and corporate actions are refused for that stock only.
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
    private final AccountHolders accountHolders;
    private final TransactionRepository transactionRepository;

    /**
     * A trade entered by hand that the imported {@code request} may be written again: same broker, holder, stock, side, date and
     * quantity, the price within {@link #SAME_TRADE_PRICE_MARGIN_RUPEES}. A corporate action's row and an imported row never match.
     */
    @Transactional(readOnly = true)
    public Optional<TransactionEntity> resembledByHand(UserMail userMail, AssetRequest request) {
        return candidates(userMail, request).filter(trade -> !isImported(trade)).min(Comparator.comparing(TransactionEntity::getId));
    }

    /** An imported trade that {@code request}, entered by hand, may be written again: as {@link #resembledByHand}, the other way. */
    @Transactional(readOnly = true)
    public Optional<TransactionEntity> resembledImport(UserMail userMail, AssetRequest request) {
        return candidates(userMail, request).filter(HeldTradeService::isImported).min(Comparator.comparing(TransactionEntity::getId));
    }

    private Stream<TransactionEntity> candidates(UserMail userMail, AssetRequest request) {
        return transactionRepository.findByEmailAndBrokerNameAndAccountHolderIdAndStockCodeAndTransactionTypeAndTransactionDate(
                        userMail.getEmail(), request.getBrokerName(), request.getAccountHolderId(), request.getStockCode(),
                        request.getTransactionType(), request.getTransactionDate()).stream()
                .filter(trade -> trade.getCorporateActionType() == null)
                .filter(trade -> trade.getQuantity() != null && trade.getQuantity().doubleValue() == request.getQuantity())
                .filter(trade -> Math.abs(trade.getPrice() - request.getPrice()) <= SAME_TRADE_PRICE_MARGIN_RUPEES + ROUNDING_SLACK);
    }

    private static boolean isImported(TransactionEntity trade) {
        return trade.getIdempotencyKey() != null && trade.getIdempotencyKey().startsWith(IMPORT_KEY_PREFIX);
    }

    /** What a held row resembles now, from the other source than its own: on release, a waiting row is matched in its turn. */
    @Transactional(readOnly = true)
    public Optional<TransactionEntity> resembled(UserMail userMail, HeldTradeEntity held) {
        AssetRequest request = asRequest(held);
        return held.getSource() == HeldTradeSource.BROKER_IMPORT ? resembledByHand(userMail, request)
                : resembledImport(userMail, request);
    }

    /** Whether a row with this key is already settled: recorded, or answered as a trade already recorded. */
    @Transactional(readOnly = true)
    public boolean isSettled(UserMail userMail, String idempotencyKey) {
        return isRecorded(userMail, idempotencyKey) || isAnsweredSameTrade(userMail, idempotencyKey);
    }

    /**
     * The key a row is known by: {@code key} if it is settled, else the first of {@code earlierKeys} — the keys the same row was
     * given before W-505b (C2a) — that is, so a file recorded then is still recognised; {@code key} for a row not seen before.
     */
    @Transactional(readOnly = true)
    public String keyKnownBy(UserMail userMail, String key, List<String> earlierKeys) {
        if (isSettled(userMail, key)) {
            return key;
        }
        return earlierKeys.stream().filter(earlier -> isSettled(userMail, earlier)).findFirst().orElse(key);
    }

    @Transactional(readOnly = true)
    public boolean isRecorded(UserMail userMail, String idempotencyKey) {
        return idempotencyKey != null && transactionRepository.findByEmailAndIdempotencyKey(userMail.getEmail(), idempotencyKey).isPresent();
    }

    /** Whether this key is held, or was answered as a trade already recorded: a row sent again with it is not held twice. */
    @Transactional(readOnly = true)
    public boolean isAnsweredSameTrade(UserMail userMail, String idempotencyKey) {
        return idempotencyKey != null && heldTradeRepository.existsByEmailAndIdempotencyKey(userMail.getEmail(), idempotencyKey);
    }

    /**
     * A trade entered by hand through V2 or V1 held when it resembles an imported one (W-440e2); empty when it does not, when its key
     * is already recorded (the flow answers the repeat) and when it is the request of a held row being recorded.
     *
     * @return the answer to its caller
     */
    public Optional<String> holdIfImported(UserMail userMail, AssetRequest request, TradeFlow tradeFlow) {
        if (isRecorded(userMail, request.getIdempotencyKey())) {
            return Optional.empty();
        }
        if (isAnsweredSameTrade(userMail, request.getIdempotencyKey())) {
            return Optional.of("Already held for your answer, or answered as a trade already recorded (" + HELD_TRADES_ROUTE + ")");
        }
        return resembledImport(userMail, request).map(imported -> {
            String id = save(userMail, request, new Origin(HeldTradeSource.BY_HAND, tradeFlow, null), HeldTradeStatus.HELD,
                    resemblance(imported, HeldTradeSource.BY_HAND), imported.getId());
            return "Held for your answer, not recorded: " + resemblance(imported, HeldTradeSource.BY_HAND) + "; answer it at POST"
                    + " /api/v1/me/portfolio/held-trades/" + id + "/answers";
        });
    }

    /**
     * Where a held row came from.
     *
     * @param unitDecimals the decimals the file rounds units to, for the fund sale's rounding allowance (D-1060); null when it does
     *                     not round
     */
    public record FileRow(String fileName, int row, Integer unitDecimals) {
    }

    /**
     * Where a held trade came from and the flow it is recorded through.
     *
     * @param fileRow none for a trade entered through V2 or V1
     */
    public record Origin(HeldTradeSource source, TradeFlow tradeFlow, FileRow fileRow) {
    }

    public void holdResembling(UserMail userMail, AssetRequest request, Origin origin, TransactionEntity resembled) {
        save(userMail, request, origin, HeldTradeStatus.HELD, resemblance(resembled, origin.source()), resembled.getId());
    }

    public void holdWaiting(UserMail userMail, AssetRequest request, Origin origin) {
        save(userMail, request, origin, HeldTradeStatus.WAITING, "Waits for the held " + request.getStockCode() + " row before it",
                null);
    }

    private String save(UserMail userMail, AssetRequest request, Origin origin, HeldTradeStatus status, String reason,
                        String resemblesId) {
        FileRow fileRow = origin.fileRow();
        HeldTradeEntity held = new HeldTradeEntity();
        held.setEmail(userMail.getEmail());
        held.setStatus(status);
        held.setReason(reason);
        held.setResemblesId(resemblesId);
        held.setSource(origin.source());
        held.setTradeFlow(origin.tradeFlow());
        held.setIdempotencyKey(request.getIdempotencyKey());
        held.setStockCode(request.getStockCode());
        held.setStockName(request.getStockName());
        held.setBrokerName(request.getBrokerName());
        held.setAccountHolderId(request.getAccountHolderId());
        held.setTransactionType(request.getTransactionType());
        held.setQuantity(request.getQuantity());
        held.setPrice(request.getPrice());
        held.setTransactionDate(request.getTransactionDate());
        held.setAssetRequest(request);
        if (fileRow != null) {
            held.setFileName(fileRow.fileName());
            held.setFileRow(fileRow.row());
            held.setUnitDecimals(fileRow.unitDecimals());
        }
        if (origin.source() == HeldTradeSource.BROKER_IMPORT) {
            held.setExecutedAt(TLocalDateTime.atUtc(request.getOrderExecutionDateTime(), request.getTimezoneId()));
        }
        String id = heldTradeRepository.save(held).getId();
        log.info("{} trade held: {}", origin.source(), reason);
        return id;
    }

    private static String resemblance(TransactionEntity resembled, HeldTradeSource heldSource) {
        return "Resembles your " + resembled.getTransactionType() + " of " + resembled.getQuantity() + " " + resembled.getStockCode()
                + " at " + resembled.getPrice() + " on " + resembled.getTransactionDate() + " (transaction " + resembled.getId() + "), "
                + (heldSource == HeldTradeSource.BROKER_IMPORT ? "entered by hand" : "imported from a broker's file");
    }

    /** How many of this user's trades are held or waiting (W-440e3): holdings, P&L and tax read without them until answered. */
    @Transactional(readOnly = true)
    public long openCount(UserMail userMail) {
        return heldTradeRepository.countByEmailAndStatusIn(userMail.getEmail(), OPEN);
    }

    /** Refuses {@code action} while any row is held or waiting: what it records could take a lot out of FIFO order. */
    @Transactional(readOnly = true)
    public void requireNoneOpen(UserMail userMail, String action) {
        long open = openCount(userMail);
        if (open > 0) {
            throw new BadRequestException(open + " trades are held for your answer (" + HELD_TRADES_ROUTE
                    + "); answer them before " + action);
        }
    }

    /** Refuses a V2 trade of a stock, broker and holder with rows held or waiting. */
    @Transactional(readOnly = true)
    public void requireNoneOpenFor(UserMail userMail, String stockCode, BrokerName brokerName, String accountHolderId) {
        if (heldTradeRepository.existsByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusIn(userMail.getEmail(), stockCode,
                brokerName, accountHolderId, OPEN)) {
            throw new BadRequestException(stockCode + " with " + brokerName + " for this account holder has trades held for"
                    + " your answer (" + HELD_TRADES_ROUTE + "); answer them before recording another");
        }
    }

    /** Refuses a corporate action on a stock and broker with rows held or waiting: a held buy would miss it for good (C13a). */
    @Transactional(readOnly = true)
    public void requireNoneOpenFor(String email, String stockCode, BrokerName brokerName) {
        if (heldTradeRepository.existsByEmailAndStockCodeAndBrokerNameAndStatusIn(email, stockCode, brokerName, OPEN)) {
            throw new BadRequestException(stockCode + " with " + brokerName + " has trades held for your answer ("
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
            throw new BadRequestException("Held trade " + id + " was already answered as the same trade");
        }
        if (held.getStatus() == HeldTradeStatus.WAITING) {
            boolean firstWithNoneHeld = rowsOf(held, HeldTradeStatus.HELD).isEmpty()
                    && rowsOf(held, HeldTradeStatus.WAITING).getFirst().getId().equals(id);
            if (!firstWithNoneHeld) {
                throw new BadRequestException("Held trade " + id + " waits behind a held " + held.getStockCode()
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
        return heldTradeRepository.findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusOrderByExecutedAtAscFileRowAsc(
                held.getEmail(), held.getStockCode(), held.getBrokerName(), held.getAccountHolderId(), status);
    }

    public void answerSameTrade(String id) {
        HeldTradeEntity held = heldTradeRepository.findById(id).orElseThrow();
        held.setStatus(HeldTradeStatus.SAME_TRADE);
        heldTradeRepository.save(held);
    }

    /** A waiting row that, on release, resembles a trade entered by hand: held, so the rows after it keep waiting. */
    public String holdOnRelease(String id, TransactionEntity resembled) {
        HeldTradeEntity held = heldTradeRepository.findById(id).orElseThrow();
        return holdOnRelease(id, resemblance(resembled, held.getSource()), resembled.getId());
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
        return describe(held) + " is held: " + reason;
    }

    /** Gone once recorded; called in the transaction that records it, so a refusal keeps it. */
    public void remove(String id) {
        heldTradeRepository.deleteById(id);
    }

    /** The request the row is recorded through, as received; its stock as a name change since left it. */
    public static AssetRequest asRequest(HeldTradeEntity held) {
        AssetRequest request = held.getAssetRequest();
        request.setStockCode(held.getStockCode());
        request.setStockName(held.getStockName());
        request.setAccountHolderId(held.getAccountHolderId());
        return request;
    }

    /** The row as the owner finds it: its file and row, or the route it came by. */
    public static String describe(HeldTradeEntity held) {
        return held.getFileRow() == null ? "the " + held.getTradeFlow() + " trade " + held.getId()
                : "row " + held.getFileRow() + " of " + held.getFileName();
    }

    /** Open rows in the import's execution order, the order they are answered in. */
    @Transactional(readOnly = true)
    public Page<HeldTradeResponse> heldTrades(UserMail userMail, Pageable pageable) {
        Pageable inExecutionOrder = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by("executedAt", "fileRow"));
        Page<HeldTradeEntity> held = heldTradeRepository.findByEmailAndStatusIn(userMail.getEmail(), OPEN, inExecutionOrder);
        Map<String, String> names = accountHolders.names(held.map(HeldTradeEntity::getAccountHolderId).getContent());
        return held.map(trade -> HeldTradeResponse.from(trade, names));
    }

    public void deleteByEmail(String email) {
        heldTradeRepository.deleteByEmail(email);
    }
}
