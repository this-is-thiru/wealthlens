package com.thiru.wealthlens.corporate.service;
import com.thiru.wealthlens.corporate.dto.CorporateActionDto;
import com.thiru.wealthlens.corporate.dto.CorporateActionPerformDto;
import com.thiru.wealthlens.corporate.dto.CorporateActionPerformResult;
import com.thiru.wealthlens.corporate.dto.CorporateActionPerformResult.HoldingOutcome;
import com.thiru.wealthlens.corporate.dto.CorporateActionPerformResult.PerformedAction;
import com.thiru.wealthlens.corporate.dto.SplitRatio;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionPerformOutcome;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.corporate.entity.model.DemergerDetail;
import com.thiru.wealthlens.corporate.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.service.PortfolioService;
import com.thiru.wealthlens.portfolio.service.StockRenameService;
import com.thiru.wealthlens.portfolio.service.TemporaryTransactionService;
import com.thiru.wealthlens.portfolio.service.TransactionService;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuildDryRun.ActionHistory;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuildDryRun.FamilyReplay;
import com.thiru.wealthlens.portfolio.service.rebuild.ReplayedAction;
import com.thiru.wealthlens.portfolio.service.rebuild.ReplayedHolding.BonusCredit;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Log4j2
@Service
@RequiredArgsConstructor
public class CorporateActionService {

    private static final int ONE = 1;
    private static final List<Month> QUARTER_START_MONTHS = List.of(Month.JANUARY, Month.APRIL, Month.JULY, Month.OCTOBER);
    /** New shares to shares held, as the market writes a bonus or demerger (W-313, W-381b). */
    private static final String WHOLE_RATIO = "[1-9][0-9]{0,8}:[1-9][0-9]{0,8}";
    private static final String PER_CENT_RATIO = "[0-9]{1,3}(\\.[0-9]{1,2})?:[0-9]{1,3}(\\.[0-9]{1,2})?";
    private static final long WHOLE_COST_HUNDREDTHS = 10_000;

    private final PortfolioService portfolioService;
    private final TransactionService transactionService;
    private final TemporaryTransactionService temporaryTransactionService;
    private final HeldTradeService heldTradeService;
    private final StockRenameService stockRenameService;
    private final CorporateActionRepository corporateActionRepository;
    private final CorporateActionLegRepository corporateActionLegRepository;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final InstrumentAliasService instrumentAliasService;
    private final StockCodeReferences stockCodeReferences;
    private final HoldingRebuild holdingRebuild;
    private final HoldingRebuildDryRun holdingRebuildDryRun;
    private final HoldingKeyLock holdingKeyLock;


    @Transactional
    public String addCorporateAction(CorporateActionDto actionWrapper) {
        validateCorporateActionData(actionWrapper);
        if (actionWrapper.getType() == CorporateActionType.STOCK_SPLIT) {
            SplitRatio.parse(actionWrapper.getRatio());
        }

        CorporateActionEntity corporateActionEntity = actionWrapper.getAsEntity();
        List<CorporateActionEntity> actions = corporateActionRepository.findByStockCodeAndRecordDateAndOrderByPriorityAsc(actionWrapper.getStockCode(), actionWrapper.getRecordDate());
        CorporateActionEntity actionWithSamePriority = TCollectionUtil.findFirst(actions, action -> action.getPriority() == corporateActionEntity.getPriority());
        CorporateActionEntity actionForSameStock = TCollectionUtil.findFirst(actions, action -> action.getType() == corporateActionEntity.getType());

        if (actionForSameStock != null) {
            throw new IllegalArgumentException("Corporate actions is already present id: " + actionForSameStock.getId());
        }

        if (actionWithSamePriority != null) {
            List<String> actionIds = TCollectionUtil.map(actions, CorporateActionEntity::getId);
            throw new IllegalArgumentException("Update the priorities for the corporate actions with Ids: " + actionIds);
        }

        CorporateActionEntity saved = corporateActionRepository.save(corporateActionEntity);
        List<CorporateActionLegEntity> legs = CorporateActionLegShapes.resolveAndValidate(
                actionWrapper, saved.getId(), instrumentAliasService::requireValidIsin);
        if (!legs.isEmpty()) {
            corporateActionLegRepository.saveAll(legs);
        }
        updateRegistryForAction(saved);
        return "Corporate action: " + actionWrapper.getType() + " added successfully for stock: " + actionWrapper.getStockCode();
    }

    /** Moves or registers ISINs atomically when the admin records a split, demerger or ISIN change (W-523, C1a). */
    private void updateRegistryForAction(CorporateActionEntity action) {
        switch (action.getType()) {
            case STOCK_SPLIT, ISIN_CHANGE -> {
                if (StringUtils.isNotBlank(action.getToIsin())) {
                    instrumentAliasService.moveIsin(action.getStockCode(), action.getToIsin(), action.getExDate());
                }
            }
            case DEMERGER -> {
                DemergerDetail demerger = action.getDemergerDetail();
                if (StringUtils.isNotBlank(action.getToIsin())) {
                    String parentCode = demerger != null && StringUtils.isNotBlank(demerger.getMainStockCode())
                            ? demerger.getMainStockCode() : action.getStockCode();
                    instrumentAliasService.moveIsin(parentCode, action.getToIsin(), action.getExDate());
                }
                if (demerger != null && demerger.getDemergerStocks() != null) {
                    LocalDate start = action.getAllotmentDate() != null ? action.getAllotmentDate() : action.getExDate();
                    for (DemergerDetail.DemergerStock stock : demerger.getDemergerStocks()) {
                        if (StringUtils.isNotBlank(stock.getIsin())) {
                            instrumentAliasService.registerIsinFrom(stock.getStockCode(), stock.getIsin(), start);
                        }
                    }
                }
            }
            default -> {
                // NAME_OR_SYMBOL_CHANGE moves its ISIN on perform once the code moves; other types carry no ISIN.
            }
        }
    }

    public List<CorporateActionLegEntity> getLegs(String corporateActionId) {
        return corporateActionLegRepository.findByCorporateActionIdOrderByLegIndexAsc(corporateActionId);
    }

    public Map<String, List<CorporateActionLegEntity>> legsByActionIds(Collection<String> corporateActionIds) {
        if (corporateActionIds == null || corporateActionIds.isEmpty()) {
            return Map.of();
        }
        return corporateActionLegRepository.findByCorporateActionIdInOrderByCorporateActionIdAscLegIndexAsc(corporateActionIds)
                .stream()
                .collect(Collectors.groupingBy(CorporateActionLegEntity::getCorporateActionId));
    }

    public CorporateActionEntity getCorporateActionDetails(String id) {
        Optional<CorporateActionEntity> corporateAction = corporateActionRepository.findById(id);
        if (corporateAction.isEmpty()) {
            throw new IllegalArgumentException("No corporate action found with id: " + id);
        }
        return corporateAction.get();
    }

    @Transactional
    public String updateCorporateActionPriority(String id, int priority) {

        Optional<CorporateActionEntity> existingAction = corporateActionRepository.findById(id);
        if (existingAction.isEmpty()) {
            throw new IllegalArgumentException("No corporate actions found with id: " + id);
        }
        CorporateActionEntity entity = existingAction.get();
        int existingPriority = entity.getPriority();
        if (existingPriority == priority) {
            throw new IllegalArgumentException("Existing priority and new priority is same.");
        }
        entity.setPriority(priority);
        corporateActionRepository.save(entity);
        return "Priority has been updated for the action: " + id + " stock: " + entity.getStockCode() + " from: " + existingPriority + " to: " + priority;
    }

    public Page<CorporateActionEntity> getCorporateActions(List<String> ids, Pageable pageable) {
        return corporateActionRepository.findByIdIn(ids, latestRecordFirst(pageable));
    }

    @Transactional
    public void deleteCorporateActions(String id) {
        corporateActionRepository.deleteById(id);
    }

    public Page<CorporateActionEntity> getAllCorporateActions(Pageable pageable) {
        return corporateActionRepository.findAll(latestRecordFirst(pageable));
    }

    /** Corporate actions have no stored order, so a page reads the latest record date first, the id breaking a tie (D-861 C3a). */
    private static Pageable latestRecordFirst(Pageable pageable) {
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "recordDate").and(Sort.by("id")));
    }

    /**
     * Iterates over corporate actions in the current quarter and processes them.
     * Each action may write to portfolio, transactions, and the performed-CAs table — all on PostgreSQL since
     * {@code portfolio}'s own cutover (W-337e, D-949), so this runs as one
     * transaction (D-945 C3a named this the point to switch).
     */
    @Transactional
    public CorporateActionPerformResult performPendingCorporateActions(String email, CorporateActionPerformDto actionPerformDto,
                                                                       boolean allBrokers) {
        if (actionPerformDto.brokerName() == null && !allBrokers) {
            throw new IllegalArgumentException("Invalid action perform details: " + actionPerformDto);
        }

        if (actionPerformDto.brokerName() != null) {
            log.info("Performing corporate actions for broker: {}, for CA: {}", actionPerformDto.brokerName(), actionPerformDto);
            return new CorporateActionPerformResult(
                    performPendingCorporateActions(email, actionPerformDto, actionPerformDto.brokerName()));
        }

        List<PerformedAction> performed = new ArrayList<>();
        for (BrokerName value : BrokerName.values()) {
            log.info("Performing corporate actions for all brokers for CA: {}", actionPerformDto);
            performed.addAll(performPendingCorporateActions(email, actionPerformDto, value));
        }
        return new CorporateActionPerformResult(performed);
    }

    private List<PerformedAction> performPendingCorporateActions(String email, CorporateActionPerformDto actionPerformDto,
                                                                BrokerName brokerName) {

        Month quarterStart = quarterStart(actionPerformDto.month());

        LocalDate fromDate = LocalDate.of(actionPerformDto.year(), quarterStart, ONE);
        LocalDate toDate;
        if (Month.OCTOBER == quarterStart) {
            toDate = LocalDate.of(actionPerformDto.year() + 1, quarterStart.plus(3), ONE).minusDays(ONE);
        } else {
            toDate = LocalDate.of(actionPerformDto.year(), quarterStart.plus(3), ONE).minusDays(ONE);
        }

        List<CorporateActionEntity> corporateActions = getCurrentQuarterCorporateActions(fromDate, toDate);

        List<PerformedAction> performed = new ArrayList<>();
        for (CorporateActionEntity corporateAction : corporateActions) {
            if (skipPendingCorporateAction(email, corporateAction)) {
                performed.add(performedAction(corporateAction, brokerName, CorporateActionPerformOutcome.SKIPPED,
                        "a trade dated before its record date is waiting to be recorded; perform it once that trade is in"
                                + " (redrive it at POST /api/v1/me/portfolio/temporary-transactions/redrive)", List.of()));
                continue;
            }
            performed.add(performPendingCorporateAction(email, corporateAction, brokerName));
        }

        log.info("Considered {} corporate actions for broker {} in {} – {}: {}", corporateActions.size(), brokerName, fromDate, toDate,
                corporateActions.stream().map(CorporateActionEntity::getId).toList());
        return performed;
    }

    private static PerformedAction performedAction(CorporateActionEntity corporateAction, BrokerName brokerName,
                                                   CorporateActionPerformOutcome outcome, String reason,
                                                   List<HoldingOutcome> holdings) {
        return new PerformedAction(corporateAction.getId(), corporateAction.getType(), corporateAction.getStockCode(),
                corporateAction.getRecordDate(), brokerName, outcome, reason, holdings);
    }

    /** The month a quarter starts in, by its name; anything else is refused naming the four (W-315). */
    private static Month quarterStart(String month) {
        return QUARTER_START_MONTHS.stream()
                .filter(start -> start.name().equals(month))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("A quarter starts in one of " + QUARTER_START_MONTHS
                        + ", but the month was '" + month + "'"));
    }

    private List<CorporateActionEntity> getCurrentQuarterCorporateActions(LocalDate start, LocalDate transactionDate) {
        return corporateActionRepository.findByTypeInAndRecordDateBetween(CorporateActionType.FILTERABLE_CORPORATE_ACTIONS, start, transactionDate);
    }

    /**
     * Whether a trade dated before this action's record date is still waiting, so the action must not be applied yet (W-289):
     * such a trade, recorded afterwards, would get a lot that misses the action. The broker-import route refuses the same
     * trade by name ({@code BrokerTradebookImport.requireNoPerformedActionAfter}); this is the perform's own guard, and the
     * waiting flow retires in W-540d3c.
     */
    private boolean skipPendingCorporateAction(String email, CorporateActionEntity corporateAction) {

        String stockCode = corporateAction.getStockCode();
        AssetType assetType = corporateAction.getAssetType();
        LocalDate recordDate = corporateAction.getRecordDate();

        List<TransactionEntity> beforeTemporaryTransactions = temporaryTransactionService
                .findTempTransactionsBefore(email, stockCode, assetType, recordDate);

        return !beforeTemporaryTransactions.isEmpty();
    }

    /** Applies one action for one broker in the caller's transaction or a new transaction for a direct call. */
    @Transactional
    public PerformedAction performPendingCorporateAction(String email, CorporateActionEntity corporateAction, BrokerName brokerName) {

        String stockCode = corporateAction.getStockCode();
        heldTradeService.requireNoneOpenFor(email, stockCode, brokerName);
        CorporateActionType corporateActionType = corporateAction.getType();
        if (corporateActionType == CorporateActionType.STOCK_SPLIT || corporateActionType == CorporateActionType.BONUS) {
            return applyFromHistory(email, corporateAction, brokerName);
        }
        if (corporateActionType != CorporateActionType.DEMERGER) {
            throw new IllegalArgumentException("Invalid action type " + corporateActionType);
        }
        LocalDate recordDate = corporateAction.getRecordDate();

        if (appliedCorporateActionRepository.existsByCorporateActionIdAndEmailAndBrokerName(
                corporateAction.getId(), email, brokerName)) {
            log.warn("Corporate action: {} for stock: {}, and broker: {} is already performed with record date: {}",
                    corporateActionType, stockCode, brokerName, recordDate);
            return performedAction(corporateAction, brokerName, CorporateActionPerformOutcome.ALREADY_PERFORMED,
                    "already performed for this broker", List.of());
        }

        // Captured before the apply renames or adds lots, so a demerger's parent key is still one the family resolves from.
        List<HoldingKey> reached = keysReached(email, corporateAction, brokerName);
        reached.forEach(holdingKeyLock::holdFor);

        processDemergerOfShares(email, corporateAction, brokerName);

        List<HoldingOutcome> holdings = new ArrayList<>();
        for (HoldingKey key : reached) {
            HoldingRebuildResult rebuild = holdingRebuild.rebuild(UserMail.from(email), key);
            holdings.add(new HoldingOutcome(key.stockCode(), key.brokerName(), key.accountHolderId(), rebuild.status(),
                    rebuild.reason()));
        }

        log.info("Corporate action: {} noted successfully for stock: {}", corporateActionType, corporateAction.getStockCode());
        return performedAction(corporateAction, brokerName, CorporateActionPerformOutcome.PERFORMED, null, holdings);
    }

    private PerformedAction applyFromHistory(String email, CorporateActionEntity action, BrokerName broker) {
        requireAllotmentDate(action);
        if (action.getExDate() == null) {
            return performedAction(action, broker, CorporateActionPerformOutcome.SKIPPED,
                    action.getType() + " on " + action.getStockCode() + " has no ex-date", List.of());
        }
        if (!isBonus(action)) {
            SplitRatio.parse(action.getRatio());
        }
        holdingKeyLock.holdForAction(email, broker, action.getId());
        List<AppliedCorporateActionEntity> recorded = appliedCorporateActionRepository.findByEmail(email).stream()
                .filter(row -> action.getId().equals(row.getCorporateActionId()) && broker == row.getBrokerName()).toList();
        List<PreparedHolding> prepared;
        try {
            prepared = prepareHoldings(email, action, broker, recorded);
        } catch (EntitlementRefused refusal) {
            return performedAction(action, broker, CorporateActionPerformOutcome.SKIPPED, refusal.getMessage(), List.of());
        }
        if (prepared.isEmpty()) {
            if (!recorded.isEmpty()) {
                return performedAction(action, broker, CorporateActionPerformOutcome.ALREADY_PERFORMED,
                        "already performed for this broker", List.of());
            }
            saveAppliedRow(email, action, broker, null);
        }
        List<HoldingOutcome> holdings = prepared.stream().map(holding -> writeEntitlement(action, holding)).toList();
        return performedAction(action, broker, CorporateActionPerformOutcome.PERFORMED, null, holdings);
    }

    private List<PreparedHolding> prepareHoldings(String email, CorporateActionEntity action, BrokerName broker,
                                                   List<AppliedCorporateActionEntity> recorded) {
        List<HoldingKey> candidates = historyCandidates(email, action, broker, recorded);
        if (candidates.isEmpty()) {
            return List.of();
        }
        List<HoldingKey> locked = holdingRebuildDryRun.familyKeys(email, candidates);
        locked.forEach(holdingKeyLock::holdFor);
        List<ActionHistory> histories = holdingRebuildDryRun.actionHistories(email, candidates);
        for (ActionHistory history : histories) {
            if (!locked.containsAll(history.current().family())) {
                throw new EntitlementRefused(history.key(), "holding family changed while taking its locks; try applying again");
            }
        }
        return histories.stream().flatMap(history -> prepareHolding(action, history).stream()).toList();
    }

    private List<HoldingKey> historyCandidates(String email, CorporateActionEntity action, BrokerName broker,
                                               List<AppliedCorporateActionEntity> recorded) {
        String stock = action.getStockCode();
        LocalDate through = action.getExDate();
        if (!recorded.isEmpty() && action.getRecordDate() != null && action.getRecordDate().isAfter(through)) {
            through = action.getRecordDate();
        }
        Stream<HoldingKey> lots = portfolioService.stocksForCorporateActions(email, stock, through).stream()
                .filter(lot -> broker == lot.getBrokerName() && action.getAssetType() == lot.getAssetType()).map(HoldingKey::of);
        Stream<HoldingKey> buys = transactionService.testTransactionsForCorporateActions(email, stock, broker, through).stream()
                .filter(trade -> trade.getTransactionType() == TransactionType.BUY && action.getAssetType() == trade.getAssetType())
                .map(HoldingKey::of);
        Stream<HoldingKey> applied = recorded.stream().filter(row -> row.getAccountHolderId() != null)
                .map(row -> new HoldingKey(email, stock, broker, row.getAccountHolderId()));
        return Stream.concat(Stream.concat(lots, buys), applied).distinct().sorted(HoldingKey.READING_ORDER).toList();
    }

    private Optional<PreparedHolding> prepareHolding(CorporateActionEntity action, ActionHistory history) {
        FamilyReplay current = history.current();
        current.notReplayed().ifPresent(reason -> {
            throw new EntitlementRefused(history.key(), reason);
        });
        boolean applied = history.entries().actions().stream().anyMatch(entry -> action.getId().equals(entry.action().getId()));
        List<ReplayedAction> laterActions = history.actionsAfter(action);
        boolean intervening = history.hasInterveningTrades(action.getExDate()) || !laterActions.isEmpty();
        if (current.hasV1OrFlowlessTrade() || current.replayed().lots().isEmpty() && !current.storedLots().isEmpty()) {
            return prepareLegacy(action, history, applied, intervening);
        }
        return prepareRebuild(action, history, applied, applied || intervening, laterActions);
    }

    private Optional<PreparedHolding> prepareRebuild(CorporateActionEntity action, ActionHistory history, boolean applied,
                                                      boolean historical, List<ReplayedAction> laterActions) {
        HoldingKey key = history.key();
        if (!historical && !history.current().differences().isEmpty()) {
            throw new EntitlementRefused(key, "the stored opening holding differs from its recorded history");
        }

        List<TransactionEntity> recorded = isBonus(action) ? history.bonusTransactions(action) : List.of();
        FamilyReplay preview = history.preview(action, recorded);
        requireReplayable(key, preview);
        Optional<CreditChange> credit = prepareCredit(action, key, recorded, preview);
        if (credit.isPresent() && recorded.isEmpty()) {
            preview = history.preview(action, List.of(credit.get().transaction()));
            requireReplayable(key, preview);
        }
        boolean reached = reached(action, preview);
        if (applied ? credit.isEmpty() && preview.differences().isEmpty() : !reached) {
            return Optional.empty();
        }
        validateDownstream(action, history, preview, laterActions);
        return Optional.of(new PreparedHolding(key, Optional.of(preview), List.of(), credit, !applied, historical));
    }

    private static void requireReplayable(HoldingKey key, FamilyReplay preview) {
        HoldingRebuild.refusalOf(preview).ifPresent(refusal -> {
            throw new EntitlementRefused(key, refusal.reason());
        });
    }

    private Optional<PreparedHolding> prepareLegacy(CorporateActionEntity action, ActionHistory history, boolean applied,
                                                     boolean interveningActivity) {
        if (applied) {
            return Optional.empty();
        }
        HoldingKey key = history.key();
        if (interveningActivity) {
            throw new EntitlementRefused(key, "the legacy opening holding cannot be established after intervening activity");
        }
        List<AssetEntity> opening = history.current().storedLots().stream().filter(lot -> key.equals(HoldingKey.of(lot)))
                .filter(lot -> action.getAssetType() == lot.getAssetType() && isOpeningLot(lot, action.getExDate())).toList();
        if (opening.isEmpty()) {
            return Optional.empty();
        }
        if (isBonus(action) && CorporateActionEffects.bonusQuantity(action, opening) > 0 && !hasOpeningBuy(history, action.getExDate())) {
            throw new EntitlementRefused(key, "the legacy bonus has no recorded opening buy");
        }
        return Optional.of(new PreparedHolding(key, Optional.empty(), opening, Optional.empty(), true, false));
    }

    private static boolean isOpeningLot(AssetEntity lot, LocalDate exDate) {
        return lot.getTransactionDate() != null && lot.getTransactionDate().isBefore(exDate)
                && lot.getQuantity() != null && lot.getQuantity() > 0;
    }

    private static boolean hasOpeningBuy(ActionHistory history, LocalDate exDate) {
        return history.entries().trades().stream().anyMatch(trade -> history.key().equals(HoldingKey.of(trade))
                && trade.getTransactionType() == TransactionType.BUY && trade.getTransactionDate() != null
                && trade.getTransactionDate().isBefore(exDate));
    }

    private Optional<CreditChange> prepareCredit(CorporateActionEntity action, HoldingKey key, List<TransactionEntity> recorded,
                                                 FamilyReplay preview) {
        if (recorded.size() > 1) {
            throw new EntitlementRefused(key, "duplicate bonus credits " + recorded.stream().map(TransactionEntity::getId).toList());
        }
        Optional<BonusCredit> projected = preview.replayed().bonusCredits().stream()
                .filter(credit -> action.getId().equals(credit.corporateActionId()) && key.equals(credit.key())).findFirst();
        int quantity = projected.map(BonusCredit::quantity).orElse(0);
        if (recorded.isEmpty()) {
            return projected.filter(credit -> credit.quantity() > 0)
                    .map(credit -> new CreditChange(newBonusTransaction(action, credit), credit.quantity()));
        }
        TransactionEntity old = recorded.getFirst();
        if (!action.getAllotmentDate().equals(old.getTransactionDate()) || bonusOwners(old) > 1) {
            throw new EntitlementRefused(key, "bonus credit " + old.getId() + " has no unique match to the action's allotment");
        }
        Double previous = old.getQuantity();
        if (previous != null && DoubleUtil.equal(previous, quantity)) {
            return Optional.empty();
        }
        if (previous == null || previous <= 0 || quantity <= 0) {
            throw new EntitlementRefused(key, "bonus credit " + old.getId() + " cannot be reconciled to " + quantity + " shares");
        }
        return Optional.of(new CreditChange(old, quantity));
    }

    private static long bonusOwners(TransactionEntity transaction) {
        return transaction.getCorporateActions().stream().filter(copy -> isBonus(copy)
                && Objects.equals(copy.getAllotmentDate(), transaction.getTransactionDate()))
                .map(CorporateActionEntity::getId).distinct().count();
    }

    private TransactionEntity newBonusTransaction(CorporateActionEntity action, BonusCredit credit) {
        HoldingKey key = credit.key();
        TransactionEntity transaction = new TransactionEntity();
        transaction.setId(UUID.randomUUID().toString());
        transaction.setEmail(key.email());
        transaction.setStockCode(key.stockCode());
        transaction.setStockName(action.getStockName());
        transaction.setBrokerName(key.brokerName());
        transaction.setAccountHolderId(key.accountHolderId());
        transaction.setAssetType(action.getAssetType());
        transaction.setSegment(credit.segment());
        transaction.setExchangeName(credit.exchangeName());
        transaction.setTransactionType(TransactionType.BUY);
        transaction.setStatus(TransactionStatus.PROCESSED);
        transaction.setQuantity((double) credit.quantity());
        transaction.setTransactionDate(credit.creditDate());
        transaction.setCorporateActionType(CorporateActionType.BONUS);
        transaction.setIsin(instrumentAliasService.tradedIsin(key.stockCode(), credit.creditDate(), Optional.empty()));
        transaction.getCorporateActions().add(TJsonMapper.copy(action, CorporateActionEntity.class));
        return transaction;
    }

    private static boolean reached(CorporateActionEntity action, FamilyReplay preview) {
        return isBonus(action) ? preview.replayed().bonusCredits().stream().anyMatch(credit -> action.getId().equals(credit.corporateActionId()))
                : preview.replayed().lots().stream().flatMap(lot -> lot.getCorporateActions().stream())
                        .anyMatch(copy -> action.getId().equals(copy.getId()));
    }

    private static void validateDownstream(CorporateActionEntity action, ActionHistory history, FamilyReplay preview,
                                           List<ReplayedAction> laterActions) {
        List<BonusCredit> before = history.current().replayed().bonusCredits().stream()
                .filter(credit -> !action.getId().equals(credit.corporateActionId())).toList();
        List<BonusCredit> after = preview.replayed().bonusCredits().stream()
                .filter(credit -> !action.getId().equals(credit.corporateActionId())).toList();
        boolean laterDemerger = laterActions.stream().anyMatch(entry -> entry.action().getType() == CorporateActionType.DEMERGER);
        boolean laterBonusDiffers = laterActions.stream().map(ReplayedAction::action).filter(CorporateActionService::isBonus)
                .anyMatch(later -> !creditsAgree(later, history.bonusTransactions(later), after));
        if (!before.equals(after) || laterBonusDiffers || laterDemerger && !preview.differences().isEmpty()) {
            throw new EntitlementRefused(history.key(), "applying " + action.getId() + " requires reconciling another action's allotment");
        }
    }

    private static boolean creditsAgree(CorporateActionEntity action, List<TransactionEntity> recorded, List<BonusCredit> projected) {
        int quantity = projected.stream().filter(credit -> action.getId().equals(credit.corporateActionId()))
                .mapToInt(BonusCredit::quantity).sum();
        if (recorded.isEmpty()) {
            return quantity == 0;
        }
        return recorded.size() == 1 && recorded.getFirst().getQuantity() != null
                && DoubleUtil.equal(recorded.getFirst().getQuantity(), quantity);
    }

    private HoldingOutcome writeEntitlement(CorporateActionEntity action, PreparedHolding holding) {
        HoldingKey key = holding.key();
        holding.credit().ifPresent(change -> {
            change.transaction().setQuantity((double) change.quantity());
            transactionService.saveCorporateActionProcessedTransactions(List.of(change.transaction()));
        });
        if (holding.writeLedger()) {
            saveAppliedRow(key.email(), action, key.brokerName(), key.accountHolderId());
        }
        HoldingRebuildStatus status = HoldingRebuildStatus.UNCHANGED;
        if (holding.replay().isPresent()) {
            HoldingRebuildResult result = holdingRebuild.applyPrepared(key, holding.replay().get(), holding.historical());
            if (result.reason() != null) {
                throw new IllegalStateException(result.reason());
            }
            if (holding.historical()) {
                status = result.status();
            }
        } else if (!isBonus(action)) {
            applySplit(action, SplitRatio.parse(action.getRatio()), holding.legacyLots());
        } else if (CorporateActionEffects.bonusQuantity(action, holding.legacyLots()) > 0) {
            allotBonus(key.email(), action, key.brokerName(), new Holder(key.accountHolderId()),
                    new ArrayList<>(holding.legacyLots()), action.getExDate());
        }
        return new HoldingOutcome(key.stockCode(), key.brokerName(), key.accountHolderId(), status, null);
    }

    private static boolean isBonus(CorporateActionEntity action) {
        return action.getType() == CorporateActionType.BONUS;
    }

    private record CreditChange(TransactionEntity transaction, int quantity) {
    }

    private record PreparedHolding(HoldingKey key, Optional<FamilyReplay> replay, List<AssetEntity> legacyLots,
                                   Optional<CreditChange> credit, boolean writeLedger, boolean historical) {
    }

    private static final class EntitlementRefused extends IllegalArgumentException {
        private EntitlementRefused(HoldingKey key, String reason) {
            super(key.stockCode() + " at " + key.brokerName() + " for holder " + key.accountHolderId() + ": " + reason);
        }
    }

    /**
     * The holding keys an action reaches for one broker: one per account holder with a lot dated before its record date, in
     * reading order so the locks are always taken in one order.
     */
    private List<HoldingKey> keysReached(String email, CorporateActionEntity corporateAction, BrokerName brokerName) {
        return portfolioService.stocksForCorporateActions(email, corporateAction.getStockCode(), corporateAction.getRecordDate())
                .stream().filter(lot -> brokerName.equals(lot.getBrokerName()))
                .map(lot -> new HoldingKey(email, lot.getStockCode(), lot.getBrokerName(), lot.getAccountHolderId()))
                .distinct().sorted(HoldingKey.READING_ORDER).toList();
    }

    /**
     * Applies a recorded name or symbol change for every user at once (W-356, D-1174): a symbol is the same for every holder.
     * Every row keyed on the old code moves to the new one whatever its date; the stored action keeps the old code as the fact.
     * A second run finds nothing under the old code and changes nothing.
     */
    @Transactional
    public String performCorporateAction(String id) {
        CorporateActionEntity action = getCorporateActionDetails(id);
        switch (action.getType()) {
            case NAME_OR_SYMBOL_CHANGE -> renameStock(action);
            case BONUS, STOCK_SPLIT, DEMERGER -> throw new IllegalArgumentException("A " + action.getType()
                    + " applies per user and broker, through PUT /api/v1/me/corporate-actions/perform");
            default -> throw new IllegalArgumentException("A " + action.getType() + " is recorded, not performed");
        }
        return "Corporate action: " + action.getType() + " noted successfully for stock: " + action.getStockCode();
    }

    private void renameStock(CorporateActionEntity rename) {
        validateRenameData(rename.getToStockCode(), rename.getToStockName());
        stockRenameService.rename(rename);
        if (StringUtils.isNotBlank(rename.getToIsin())) {
            instrumentAliasService.moveIsin(rename.getToStockCode(), rename.getToIsin(), rename.getExDate());
        }
        stockCodeReferences.move(rename.getStockCode(), rename.getToStockCode(), rename.getToStockName());
        log.info("Processed name or symbol change for stock: {} to: {}", rename.getStockCode(), rename.getToStockCode());
    }

    public void processBonusShares(String email, CorporateActionEntity corporateAction, BrokerName brokerName) {

        requireAllotmentDate(corporateAction);
        String stockCode = corporateAction.getStockCode();
        LocalDate recordDate = corporateAction.getRecordDate();

        List<AssetEntity> stockEntities = portfolioService.stocksForCorporateActions(email, stockCode, recordDate);
        if (stockEntities.isEmpty()) {
            handleEmptyAssetsForCorporateAction(email, corporateAction, brokerName);
            return;
        }

        Map<BrokerName, List<AssetEntity>> brokerNameAndStocksMap = TCollectionUtil.groupingBy(stockEntities, AssetEntity::getBrokerName);
        for (Map.Entry<BrokerName, List<AssetEntity>> entry : brokerNameAndStocksMap.entrySet()) {
            if (!brokerName.equals(entry.getKey())) {
                log.info("CA skipping for broker name {} and stock {}", entry.getKey(), stockCode);
                continue;
            }
            processBonusShares(email, corporateAction, entry.getKey(), entry.getValue());
            recordApplied(email, corporateAction, entry.getKey(), entry.getValue());
        }

    }

    /**
     * Refuses a bonus with no allotment date (W-088k4a): the holding period runs from the allotment, so the action cannot be
     * performed. Shared by {@link #applyFromHistory} and {@link #processBonusShares}, so the legal reason exists once.
     */
    private static void requireAllotmentDate(CorporateActionEntity corporateAction) {
        if (isBonus(corporateAction) && corporateAction.getAllotmentDate() == null) {
            throw new IllegalArgumentException("The bonus on " + corporateAction.getStockCode() + " (record date "
                    + corporateAction.getRecordDate() + ") has no"
                    + " allotment date; a bonus share's holding period runs from its allotment (Income-tax Act, 1961"
                    + " Explanation 1(i)(f) to s.2(42A); Income-tax Act, 2025 s.2(101)(c)(C)(IV)) — add it before"
                    + " performing");
        }
    }

    /**
     * Allots a bonus to each account holder at the broker from their own lots, as a depository credits each demat
     * account: one holder's entitlement is never another's (W-312).
     */
    public void processBonusShares(String email, CorporateActionEntity corporateAction, BrokerName brokerName, List<AssetEntity> stockEntities) {
        Map<Holder, List<AssetEntity>> lotsByHolder = TCollectionUtil.groupingBy(stockEntities, Holder::of);
        for (Map.Entry<Holder, List<AssetEntity>> holderLots : lotsByHolder.entrySet()) {
            allotBonus(email, corporateAction, brokerName, holderLots.getKey(), new ArrayList<>(holderLots.getValue()),
                    corporateAction.getRecordDate());
        }
    }

    /** One account holder's lots at a broker, as a depository keeps them. */
    private record Holder(String accountHolderId) {
        static Holder of(AssetEntity lot) {
            return new Holder(lot.getAccountHolderId());
        }

        boolean holds(TransactionEntity transaction) {
            return Objects.equals(accountHolderId, transaction.getAccountHolderId());
        }
    }

    private void allotBonus(String email, CorporateActionEntity corporateAction, BrokerName brokerName, Holder holder,
                            List<AssetEntity> stockEntities, LocalDate cutOff) {
        String stockCode = corporateAction.getStockCode();

        int bonusSharesCount = CorporateActionEffects.bonusQuantity(corporateAction, stockEntities);

        // An allotment carries the ISIN in force on its day, not the copied lot's (W-522 C2a): a bonus can land on a new ISIN's first day
        String bonusIsin = instrumentAliasService.tradedIsin(stockCode, corporateAction.getAllotmentDate(), Optional.empty());
        List<String> newTransactionIds = processBonusSharesTxns(email, bonusSharesCount, corporateAction, brokerName, holder, bonusIsin, cutOff);
        if (newTransactionIds.size() != 1) {
            log.warn("Bonus shares txns: {} added for symbol: {} in Broker: {} with multiple transactions", newTransactionIds, stockCode, brokerName);
            throw new IllegalArgumentException("Multiple transactions added for bonus shares: " + newTransactionIds);
        }

        AssetEntity bonusSharesEntity = CorporateActionEffects.bonusLot(stockEntities.getFirst(), corporateAction, bonusSharesCount,
                bonusIsin, newTransactionIds);
        stockEntities.add(bonusSharesEntity);

        for (AssetEntity assetEntity : stockEntities) {

            CorporateActionEntity action = TJsonMapper.copy(corporateAction, CorporateActionEntity.class);
            assetEntity.getCorporateActions().add(action);
        }
        portfolioService.saveCorporateActionProcessedStocks(stockEntities);

        log.info("Bonus shares: {} added for symbol: {} in Broker: {}", newTransactionIds.getFirst(), stockCode, brokerName);
    }

    private List<String> processBonusSharesTxns(String email, int bonusSharesCount, CorporateActionEntity corporateAction, BrokerName brokerName,
                                                Holder holder, String bonusIsin, LocalDate cutOff) {

        String stockCode = corporateAction.getStockCode();

        // Transaction update
        List<TransactionEntity> transactionEntities = TCollectionUtil.filter(
                transactionService.testTransactionsForCorporateActions(email, stockCode, brokerName, cutOff), holder::holds);
        List<String> existingTransactionIds = TCollectionUtil.map(transactionEntities, TransactionEntity::getId);

        TransactionEntity first = TCollectionUtil.filter(transactionEntities, transaction -> TransactionType.BUY.equals(transaction.getTransactionType())).getFirst();
        TransactionEntity bonusSharesTransaction = TJsonMapper.copy(first, TransactionEntity.class);
        bonusSharesTransaction.setId(null);
        // A copy of the buy, but no trade flow received it (W-283a1 C1a, D-580).
        bonusSharesTransaction.setTradeFlow(null);
        bonusSharesTransaction.setPrice(0);
        bonusSharesTransaction.setQuantity((double) bonusSharesCount);
        bonusSharesTransaction.setTotalValue(0);
        bonusSharesTransaction.setTransactionDate(corporateAction.getAllotmentDate());
        bonusSharesTransaction.setCorporateActionType(CorporateActionType.BONUS);
        bonusSharesTransaction.setIsin(bonusIsin);
        // Allotted, not ordered or submitted: nothing of the buy's cost or identity is the bonus's (W-291 C1a). The key
        // and the redrive link are unique indexes, so copying them refused the bonus outright.
        bonusSharesTransaction.setBrokerCharges(0);
        bonusSharesTransaction.setMiscCharges(0);
        bonusSharesTransaction.setOrderId(null);
        bonusSharesTransaction.setOrderExecutionTime(null);
        bonusSharesTransaction.setIdempotencyKey(null);
        bonusSharesTransaction.setTradeFingerprint(null);
        bonusSharesTransaction.setSubmittedAt(null);
        bonusSharesTransaction.setSourceTempTransactionId(null);
        transactionEntities.add(bonusSharesTransaction);

        for (TransactionEntity transactionEntity : transactionEntities) {
            CorporateActionEntity action = TJsonMapper.copy(corporateAction, CorporateActionEntity.class);
            transactionEntity.getCorporateActions().add(action);
        }
        List<String> newTransactionIds = transactionService.saveCorporateActionProcessedTransactions(transactionEntities);
        newTransactionIds.removeAll(existingTransactionIds);

        return newTransactionIds;
    }

    private void recordApplied(String email, CorporateActionEntity corporateAction, BrokerName brokerName, List<AssetEntity> lots) {
        List<String> holderIds = lots.stream().map(AssetEntity::getAccountHolderId).distinct().toList();
        if (holderIds.isEmpty()) {
            saveAppliedRow(email, corporateAction, brokerName, null);
            return;
        }
        for (String holderId : holderIds) {
            saveAppliedRow(email, corporateAction, brokerName, holderId);
        }
    }

    private void saveAppliedRow(String email, CorporateActionEntity corporateAction, BrokerName brokerName, String holderId) {
        if (appliedCorporateActionRepository.existsByCorporateActionIdAndEmailAndBrokerNameAndAccountHolderId(
                corporateAction.getId(), email, brokerName, holderId)) {
            return;
        }
        appliedCorporateActionRepository.save(AppliedCorporateActionEntity.builder()
                .corporateActionId(corporateAction.getId())
                .email(email)
                .stockCode(corporateAction.getStockCode())
                .brokerName(brokerName)
                .accountHolderId(holderId)
                .appliedAt(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC))
                .build());
    }

    public void processDemergerOfShares(String email, CorporateActionEntity corporateAction, BrokerName brokerName) {

        String stockCode = corporateAction.getStockCode();
        LocalDate recordDate = corporateAction.getRecordDate();

        List<AssetEntity> stockEntities = portfolioService.stocksForCorporateActions(email, stockCode, recordDate);
        if (stockEntities.isEmpty()) {
            handleEmptyAssetsForCorporateAction(email, corporateAction, brokerName);
            return;
        }

        Map<BrokerName, List<AssetEntity>> brokerNameAndStocksMap = TCollectionUtil.groupingBy(stockEntities, AssetEntity::getBrokerName);
        for (Map.Entry<BrokerName, List<AssetEntity>> entry : brokerNameAndStocksMap.entrySet()) {
            if (!brokerName.equals(entry.getKey())) {
                log.info("CA skipping for broker name {} and stock {}", entry.getKey(), stockCode);
                continue;
            }
            processDemergerOfShares(corporateAction, entry.getKey(), entry.getValue());
            recordApplied(email, corporateAction, entry.getKey(), entry.getValue());
        }
    }

    /**
     * Applies a split to this user's lots with this broker held before the record date, then records it as performed. A
     * lot's cost, date and charges do not change, and transactions stay the record of what was traded (W-213, D-438). The
     * ratio is read first, so a malformed one stored before W-216 refuses rather than lifting the block on trades.
     */
    public void processStockSplit(String email, CorporateActionEntity corporateAction, BrokerName brokerName) {

        SplitRatio ratio = SplitRatio.parse(corporateAction.getRatio());
        String stockCode = corporateAction.getStockCode();
        LocalDate recordDate = corporateAction.getRecordDate();

        List<AssetEntity> stockEntities = portfolioService.stocksForCorporateActions(email, stockCode, recordDate);
        if (stockEntities.isEmpty()) {
            handleEmptyAssetsForCorporateAction(email, corporateAction, brokerName);
            return;
        }

        Map<BrokerName, List<AssetEntity>> brokerNameAndStocksMap = TCollectionUtil.groupingBy(stockEntities, AssetEntity::getBrokerName);
        for (Map.Entry<BrokerName, List<AssetEntity>> entry : brokerNameAndStocksMap.entrySet()) {
            if (!brokerName.equals(entry.getKey())) {
                log.info("CA skipping for broker name {} and stock {}", entry.getKey(), stockCode);
                continue;
            }
            applySplit(corporateAction, ratio, entry.getValue());
            recordApplied(email, corporateAction, entry.getKey(), entry.getValue());
        }
    }

    private void applySplit(CorporateActionEntity corporateAction, SplitRatio ratio, List<AssetEntity> lots) {
        CorporateActionEffects.split(corporateAction, ratio, lots);
        portfolioService.saveCorporateActionProcessedStocks(lots);
    }

    private void processDemergerOfShares(CorporateActionEntity corporateAction, BrokerName brokerName, List<AssetEntity> stockEntities) {
        List<AssetEntity> children = CorporateActionEffects.demerge(corporateAction, stockEntities,
                portfolioService::splitBuyChargesForDemerger);
        children.forEach(child -> recordAllotment(child, corporateAction));
        List<AssetEntity> demerged = new ArrayList<>(children);
        demerged.addAll(stockEntities);
        portfolioService.saveCorporateActionProcessedStocks(demerged);
        log.info("Demerger of shares added for symbol: {} in Broker: {}", corporateAction.getStockCode(), brokerName);
    }

    /** One new lot's allotment of the demerged company: the allotment transaction saved and linked to it. */
    private void recordAllotment(AssetEntity child, CorporateActionEntity corporateAction) {
        TransactionEntity allotmentTxn = demergerAllotmentTransaction(child, corporateAction);
        // The new company's own ISIN on the allotment day, never the parent's (W-522 C2a)
        String allottedIsin = instrumentAliasService.tradedIsin(child.getStockCode(), allotmentTxn.getTransactionDate(), Optional.empty());
        child.setIsin(allottedIsin);
        allotmentTxn.setIsin(allottedIsin);
        List<String> savedIds = transactionService.saveCorporateActionProcessedTransactions(List.of(allotmentTxn));
        child.setBuyTransactionIds(new ArrayList<>(savedIds));
    }

    /**
     * Records a demerger allotment as a processed BUY transaction linked to the new lot (W-476), matching the bonus
     * allotment's non-trade shape (null tradeFlow, no order/idempotency/fingerprint keys).
     */
    private static TransactionEntity demergerAllotmentTransaction(AssetEntity child, CorporateActionEntity corporateAction) {
        TransactionEntity txn = new TransactionEntity();
        txn.setEmail(child.getEmail());
        txn.setStockCode(child.getStockCode());
        txn.setStockName(child.getStockName());
        txn.setExchangeName(child.getExchangeName());
        txn.setBrokerName(child.getBrokerName());
        txn.setAssetType(child.getAssetType());
        txn.setSegment(child.getSegment());
        txn.setAccountHolderId(child.getAccountHolderId());
        txn.setTransactionType(TransactionType.BUY);
        txn.setStatus(TransactionStatus.PROCESSED);
        txn.setTradeFlow(null);
        txn.setQuantity(child.getQuantity());
        txn.setPrice(child.getPrice());
        txn.setTotalValue(TMoney.scale(child.getQuantity() * child.getPrice()));
        txn.setBrokerCharges(child.getBrokerCharges());
        txn.setMiscCharges(child.getMiscCharges());
        LocalDate allotmentDate = corporateAction.getAllotmentDate() != null ? corporateAction.getAllotmentDate()
                : (corporateAction.getExDate() != null ? corporateAction.getExDate() : child.getTransactionDate());
        txn.setTransactionDate(allotmentDate);
        txn.setCorporateActionType(CorporateActionType.DEMERGER);
        txn.getCorporateActions().add(TJsonMapper.copy(corporateAction, CorporateActionEntity.class));
        return txn;
    }

    /** Codes match exactly everywhere, so a spaced one would name a stock apart from its clean twin (W-345). */
    private static void refuseOuterSpace(String stockCode) {
        if (stockCode != null && !stockCode.equals(stockCode.strip())) {
            throw new IllegalArgumentException("Stock code \"" + stockCode + "\" has a leading or trailing space; it would name a "
                    + "stock apart from \"" + stockCode.strip() + "\"");
        }
    }

    private void validateCorporateActionData(CorporateActionDto actionWrapper) {
        if (actionWrapper == null) {
            throw new IllegalArgumentException("Corporate action data is missing");
        }
        if (StringUtils.isBlank(actionWrapper.getStockCode())) {
            throw new IllegalArgumentException("Stock code is missing");
        }
        refuseOuterSpace(actionWrapper.getStockCode());
        refuseOuterSpace(actionWrapper.getToStockCode());
        CorporateActionDto.DemergerDetailDto demerger = actionWrapper.getDemergerDetail();
        if (demerger != null) {
            refuseOuterSpace(demerger.mainStockCode());
            if (demerger.demergerStocks() != null) {
                demerger.demergerStocks().forEach(stock -> refuseOuterSpace(stock.stockCode()));
            }
        }
        if (actionWrapper.getType() == null) {
            throw new IllegalArgumentException("Invalid corporate action type");
        }
        if (actionWrapper.getRecordDate() == null) {
            throw new IllegalArgumentException("Record date is invalid");
        }
        if (actionWrapper.getExDate() == null) {
            throw new IllegalArgumentException("Ex date is invalid");
        }

        switch (actionWrapper.getType()) {
            case DEMERGER -> validateDemergerData(actionWrapper.getDemergerDetail());
            case BONUS -> validateBonusData(actionWrapper);
            case NAME_OR_SYMBOL_CHANGE -> validateRenameData(actionWrapper.getToStockCode(), actionWrapper.getToStockName());
            case ISIN_CHANGE -> validateIsinChangeData(actionWrapper.getToIsin());
            default -> {
                // Other types need no type-specific fields here.
            }
        }
        validateToIsin(actionWrapper.getType(), actionWrapper.getToIsin());
    }

    private void validateIsinChangeData(String toIsin) {
        if (StringUtils.isBlank(toIsin)) {
            throw new IllegalArgumentException("An ISIN change names the stock's new ISIN (toIsin), but none was given");
        }
    }

    /** Only split, demerger, rename and ISIN_CHANGE may name a new ISIN (W-523, C2a); shape is checked before saving. */
    private void validateToIsin(CorporateActionType type, String toIsin) {
        if (toIsin == null) {
            return;
        }
        if (StringUtils.isBlank(toIsin)) {
            throw new IllegalArgumentException("toIsin is blank; omit it when the action does not issue a new ISIN");
        }
        switch (type) {
            case STOCK_SPLIT, DEMERGER, NAME_OR_SYMBOL_CHANGE, ISIN_CHANGE -> instrumentAliasService.requireValidIsin(toIsin);
            default -> throw new IllegalArgumentException("A " + type + " does not issue a new ISIN (toIsin)");
        }
    }

    /** A rename's new code and name are what every row moves to; a missing one would leave rows with no code or name. */
    private static void validateRenameData(String toStockCode, String toStockName) {
        if (StringUtils.isBlank(toStockCode)) {
            throw new IllegalArgumentException("A name or symbol change names the stock's new code, but none was given");
        }
        if (StringUtils.isBlank(toStockName)) {
            throw new IllegalArgumentException("A name or symbol change names the stock's new name, but none was given");
        }
    }

    private void validateDemergerData(CorporateActionDto.DemergerDetailDto demergerDetail) {
        if (demergerDetail == null) {
            throw new IllegalArgumentException("Demerger data is missing");
        }
        String demergerRatio = demergerDetail.demergerRatio();
        if (demergerRatio == null || !demergerRatio.matches(WHOLE_RATIO)) {
            throw new IllegalArgumentException("A demerger's ratio is new shares to shares held, two whole numbers above nil"
                    + " such as 1:10, but it was " + Objects.requireNonNullElse(demergerRatio, "missing"));
        }
        if (demergerDetail.demergerStocks() == null || demergerDetail.demergerStocks().isEmpty()) {
            throw new IllegalArgumentException("A demerger names the stock it allots, but none was given");
        }
        if (demergerRatio.split(":").length != demergerDetail.demergerStocks().size() + 1) {
            throw new IllegalArgumentException("Demerger ratios must have one more element than the number of demerger stocks");
        }
        String demergerPriceRatio = demergerDetail.demergerPriceRatio();
        if (demergerPriceRatio == null) {
            throw priceRatioRefused("missing");
        }
        if (demergerPriceRatio.split(":").length != demergerRatio.split(":").length) {
            throw new IllegalArgumentException("Demerger ratios and price ratios must have the same length");
        }
        requireWholeCost(demergerPriceRatio);
        for (CorporateActionDto.DemergerStockDto stock : demergerDetail.demergerStocks()) {
            if (stock.isin() != null) {
                if (StringUtils.isBlank(stock.isin())) {
                    throw new IllegalArgumentException("Demerged stock " + stock.stockCode()
                            + " has a blank isin; omit it when unknown");
                }
                instrumentAliasService.requireValidIsin(stock.isin());
            }
        }
    }

    /**
     * The price ratio is read as the per cent of cost each company keeps, main first ({@code demergeLots}), so the parts must be above nil
     * and apportion the whole cost: compared in hundredths, so 86.49:13.51 passes and 80:20.01 does not (W-381b).
     */
    private static void requireWholeCost(String demergerPriceRatio) {
        if (!demergerPriceRatio.matches(PER_CENT_RATIO)) {
            throw priceRatioRefused(demergerPriceRatio);
        }
        String[] parts = demergerPriceRatio.split(":");
        long mainHundredths = Math.round(Double.parseDouble(parts[0]) * 100);
        long demergedHundredths = Math.round(Double.parseDouble(parts[1]) * 100);
        if (mainHundredths == 0 || demergedHundredths == 0 || mainHundredths + demergedHundredths != WHOLE_COST_HUNDREDTHS) {
            throw priceRatioRefused(demergerPriceRatio);
        }
    }

    private static IllegalArgumentException priceRatioRefused(String given) {
        return new IllegalArgumentException("A demerger's price ratio is the per cent of cost each company keeps, main first, such as"
                + " 86.49:13.51, adding up to 100, but it was " + given);
    }

    private void validateBonusData(CorporateActionDto corporateActionDto) {
        String ratio = corporateActionDto.getRatio();
        if (ratio == null || !ratio.matches(WHOLE_RATIO)) {
            throw new IllegalArgumentException("A bonus ratio is new shares to shares held, two whole numbers above nil such as 1:1,"
                    + " but it was " + Objects.requireNonNullElse(ratio, "missing"));
        }
    }

    private void handleEmptyAssetsForCorporateAction(String email, CorporateActionEntity corporateAction, BrokerName brokerName) {
        String stockCode = corporateAction.getStockCode();
        LocalDate recordDate = corporateAction.getRecordDate();

        log.info("No stock found for corporate action: {} for stock: {} on record date: {}", corporateAction.getType(), stockCode, recordDate);
        recordApplied(email, corporateAction, brokerName, List.of());
    }
}
