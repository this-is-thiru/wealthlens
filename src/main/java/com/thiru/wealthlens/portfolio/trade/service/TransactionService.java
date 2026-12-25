package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.service.ChargeViewAssembler;

import com.thiru.wealthlens.portfolio.trade.config.IdempotencyProperties;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.TransactionResponse;
import com.thiru.wealthlens.portfolio.trade.dto.context.TransactionRecord;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for managing TransactionEntity records. Class-level @{@link Transactional}
 * ensures that methods touching multiple collections are atomic.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class TransactionService {

    private final TransactionRepository transactionRepository;

    private final IdempotencyProperties idempotencyProperties;
    private final ChargeViewAssembler chargeViewAssembler;
    private final IntradayTradesService intradayTradesService;
    private final AccountHolders accountHolders;
    private final Clock clock;
    private final InstrumentService instrumentService;

    /**
     * Records a trade, or recognises that this submission already did.
     *
     * <p>Three de-duplication routes, in order of authority: the client's own idempotency key
     * (exact, no window), the {@code sourceTempTransactionId} of a redrive, and a derived
     * fingerprint of the trade's fields within a short window. The first two are exact; the last is
     * a heuristic and says so.
     *
     * <p>Callers <b>must</b> honour {@link TransactionRecord#replay()} and skip applying the trade.
     *
     * @param tradeFlow the flow that received the trade, stored on it so the lot shape it was given can be told later
     *     (W-283a1, D-580)
     */
    public TransactionRecord recordTransaction(UserMail userMail, AssetRequest assetRequest, TradeFlow tradeFlow) {
        String email = userMail.getEmail();

        Optional<TransactionEntity> byKey = Optional.ofNullable(assetRequest.getIdempotencyKey())
                .flatMap(key -> transactionRepository.findByEmailAndIdempotencyKey(email, key));
        if (byKey.isPresent()) {
            log.info("Idempotency key {} already recorded as transaction {}; returning it unchanged",
                    assetRequest.getIdempotencyKey(), byKey.get().getId());
            return TransactionRecord.replayOf(byKey.get().getId());
        }

        Optional<TransactionEntity> byTemp = Optional.ofNullable(assetRequest.getTempTransactionId())
                .flatMap(id -> transactionRepository.findByEmailAndSourceTempTransactionId(email, id));
        if (byTemp.isPresent()) {
            log.warn("Temporary transaction {} was already redriven as {}; not applying it again",
                    assetRequest.getTempTransactionId(), byTemp.get().getId());
            return TransactionRecord.replayOf(byTemp.get().getId());
        }

        String fingerprint = TradeFingerprint.of(email, assetRequest);
        if (assetRequest.getIdempotencyKey() == null && idempotencyProperties.fingerprintFallbackEnabled()) {
            LocalDateTime since = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).minus(idempotencyProperties.window());
            Optional<TransactionEntity> recent = transactionRepository
                    .findFirstByEmailAndTradeFingerprintAndSubmittedAtAfterOrderBySubmittedAtDesc(
                            email, fingerprint, since);
            if (recent.isPresent()) {
                log.warn("An identical trade was submitted within the last {}s and recorded as {};"
                                + " treating this as a retry. Supply an idempotencyKey to record two"
                                + " genuinely identical trades this close together",
                        idempotencyProperties.windowSeconds(), recent.get().getId());
                return TransactionRecord.replayOf(recent.get().getId());
            }
        }

        return TransactionRecord.created(create(email, assetRequest, tradeFlow, fingerprint).getId());
    }

    /** Records a broker row whose import group already checked its key under the holding lock. */
    public TransactionEntity recordNewImportTrade(UserMail userMail, AssetRequest request) {
        String email = userMail.getEmail();
        return create(email, request, TradeFlow.V2, TradeFingerprint.of(email, request));
    }

    private TransactionEntity create(String email, AssetRequest assetRequest, TradeFlow tradeFlow, String fingerprint) {
        TransactionEntity entity = assetRequest.asTransaction();
        entity.setEmail(email);
        entity.setIdempotencyKey(assetRequest.getIdempotencyKey());
        entity.setTradeFlow(tradeFlow);
        entity.setTradeFingerprint(fingerprint);
        entity.setSubmittedAt(LocalDateTime.now(clock.withZone(ZoneOffset.UTC)));
        log.info("Transaction: {}, Stock: '{}' on '{}' noted successfully for: {}", entity.getTransactionType(),
                entity.getStockName(), entity.getTransactionDate(), email);
        return transactionRepository.save(entity);
    }

    public List<TransactionEntity> testTransactionsForCorporateActions(String email, String stockCode, BrokerName brokerName, LocalDate recordDate) {
        return transactionRepository.findAppliedTradesBefore(email, stockCode, brokerName, recordDate);
    }

    public List<String> saveCorporateActionProcessedTransactions(List<TransactionEntity> transactionEntities) {
        transactionEntities.forEach(transaction -> instrumentService.requireType(transaction.getStockCode(), transaction.getAssetType()));
        List<TransactionEntity> savedTransactions = transactionRepository.saveAll(transactionEntities);
        return TCollectionUtil.map(savedTransactions, TransactionEntity::getId);
    }

    public Page<TransactionResponse> userTransactions(UserMail userMail, List<QueryFilter> queryFilters, Pageable pageable) {
        return withCharges(userMail, transactionRepository.findAll(filtersFor(userMail, queryFilters), newestFirst(pageable)));
    }

    /**
     * The trades the export writes: the caller's filters applied, as the search applies them, and held trades left out — a held
     * trade is not recorded yet and the sheet has no column to say so (W-386d). Oldest first, the id breaking a tie.
     */
    public List<TransactionEntity> exportedTransactions(UserMail userMail, List<QueryFilter> queryFilters) {
        Specification<TransactionEntity> recorded = (root, query, cb) -> cb.or(cb.isNull(root.get("status")),
                cb.notEqual(root.get("status"), TransactionStatus.TEMPORARY));
        return transactionRepository.findAll(filtersFor(userMail, queryFilters).and(recorded),
                Sort.by("transactionDate").and(Sort.by("id")));
    }

    private static Specification<TransactionEntity> filtersFor(UserMail userMail, List<QueryFilter> queryFilters) {
        return QueryBuilder.build(userMail, TransactionEntity.SEARCHABLE_FIELDS, queryFilters);
    }

    /** The user's trades, or with a search those {@link TradeSearch} matches; a blank search is none. */
    public Page<TransactionResponse> getAllUserTransactions(UserMail userMail, Optional<String> search, Pageable pageable) {
        Page<TransactionEntity> trades = search.filter(typed -> !typed.isBlank())
                .map(typed -> transactionRepository.findAll(new TradeSearch(userMail, typed).matching(), newestFirst(pageable)))
                .orElseGet(() -> transactionRepository.findByEmail(userMail.getEmail(), newestFirst(pageable)));
        return withCharges(userMail, trades);
    }

    /** A user's trades have no stored order, so a page reads newest first, the id breaking a tie (W-358c3b, D-861 C3a). */
    private static Pageable newestFirst(Pageable pageable) {
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "transactionDate").and(Sort.by("id")));
    }

    private Page<TransactionResponse> withCharges(UserMail userMail, Page<TransactionEntity> page) {
        return new PageImpl<>(withCharges(userMail, page.getContent()), page.getPageable(), page.getTotalElements());
    }

    /**
     * Maps trades to responses and hangs each one's recorded charges off it.
     *
     * <p>The charge rows are fetched for the whole page in one query rather than per row: a full
     * transaction history is hundreds of trades, and asking per trade turns one screen into
     * hundreds of round trips.
     *
     * <p>The id has to be carried across by hand. {@code TransactionEntity.id} is
     * {@code @JsonIgnore} and the mapping goes through JSON, so it does not survive the copy.
     */
    private List<TransactionResponse> withCharges(UserMail userMail, List<TransactionEntity> transactions) {
        List<String> transactionIds = TCollectionUtil.map(transactions, TransactionEntity::getId);
        ChargeViewAssembler.ChargeLookup lookup =
                chargeViewAssembler.forTransactions(userMail.getEmail(), transactionIds);

        Map<String, String> names = accountHolders.names(TCollectionUtil.map(transactions, TransactionEntity::getAccountHolderId));
        Map<String, Double> intradayProfits = intradayTradesService.dayProfits(userMail.getEmail(), transactions);
        return transactions.stream().map(transaction -> {
            TransactionResponse response = TJsonMapper.copy(transaction, TransactionResponse.class);
            response.setTransactionId(transaction.getId());
            response.setAccountHolder(names.get(transaction.getAccountHolderId()));
            response.setCharges(chargeViewAssembler.transactionNote(lookup, transaction.getId()));
            response.setIntradayProfit(intradayProfits.get(transaction.getId()));
            return response;
        }).toList();
    }

    public void deleteTransactions(UserMail userMail) {
        transactionRepository.deleteByEmail(userMail.getEmail());
    }
}
