package com.thiru.wealthlens.portfolio.event.service;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionApplyRefusal;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionEntryRefusal;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionEntryRefusal.Reason;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionFilter;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformResult;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformResult.HoldingOutcome;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPerformResult.PerformedAction;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionRefusal;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionResponse;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionUseResponse;
import com.thiru.wealthlens.portfolio.event.dto.SplitRatio;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionPerformOutcome;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionRefusalReason;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionSkipReason;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.event.entity.model.DemergerDetail;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.holding.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun.ActionHistory;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun.FamilyReplay;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.ReplayedAction;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.ReplayedHolding.BonusCredit;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.ReplayedHolding.ConversionCredit;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.StockRenameService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.trade.service.PortfolioService;
import com.thiru.wealthlens.portfolio.trade.service.TransactionService;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Log4j2
@Service
@RequiredArgsConstructor
public class CorporateActionService {

    private static final int ONE = 1;
    private static final List<Month> QUARTER_START_MONTHS = List.of(Month.JANUARY, Month.APRIL, Month.JULY, Month.OCTOBER);
    /** New shares to shares held, as the market writes a bonus or demerger (W-313, W-381b). */
    private static final String WHOLE_RATIO = "[1-9][0-9]{0,8}:[1-9][0-9]{0,8}";
    private static final String PER_CENT_RATIO = "[0-9]{1,3}(\\.[0-9]{1,2})?:[0-9]{1,3}(\\.[0-9]{1,2})?";
    private static final String DEMERGED_CODE = "demergerDetail.demergerStocks.stockCode";
    private static final long WHOLE_COST_HUNDREDTHS = 10_000;

    private final PortfolioService portfolioService;
    private final TransactionService transactionService;
    private final HeldTradeService heldTradeService;
    private final StockRenameService stockRenameService;
    private final CorporateActionRepository corporateActionRepository;
    private final CorporateActionLegRepository corporateActionLegRepository;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final InstrumentAliasService instrumentAliasService;
    private final InstrumentService instrumentService;
    private final DemergedStocks demergedStocks;
    private final StockCodeReferences stockCodeReferences;
    private final CorporateActionUse corporateActionUse;
    private final HoldingRebuild holdingRebuild;
    private final HoldingRebuildDryRun holdingRebuildDryRun;
    private final HoldingKeyLock holdingKeyLock;
    private final PerformedActionNames performedActionNames;
    private final Clock clock;


    @Transactional
    public String addCorporateAction(CorporateActionDto actionWrapper) {
        record(actionWrapper);
        return "Corporate action: " + actionWrapper.getType() + " added successfully for stock: " + actionWrapper.getStockCode();
    }

    /** {@link #addCorporateAction}, answering the action on file with its id (W-934). */
    @Transactional
    public CorporateActionResponse record(CorporateActionDto actionWrapper) {
        validateCorporateActionData(actionWrapper);

        CorporateActionEntity corporateActionEntity = actionWrapper.getAsEntity();
        refuseClash(corporateActionEntity);

        CorporateActionEntity saved = corporateActionRepository.save(corporateActionEntity);
        List<CorporateActionLegEntity> legs = CorporateActionLegShapes.resolveAndValidate(
                actionWrapper, saved.getId(), instrumentAliasService::requireValidIsin);
        if (!legs.isEmpty()) {
            corporateActionLegRepository.saveAll(legs);
        }
        List<IssuedIsin> issued = IssuedIsin.of(saved);
        demergedStocks.putOnFile(actionWrapper, issued);
        issued.forEach(this::putOnFile);
        return CorporateActionResponse.from(saved, legs);
    }

    /**
     * Replaces a recorded action with the corrected one, under the checks of adding it (W-655). Its stock and type never change, nor an
     * ISIN it put on file; once used, only the stock's name, the description and the announcement date do, since the holdings were
     * computed from the rest.
     */
    @Transactional
    public String correctCorporateAction(String id, CorporateActionDto correction) {
        CorporateActionResponse corrected = correct(id, correction);
        return "Corporate action: " + corrected.type() + " corrected for stock: " + corrected.stockCode();
    }

    /** {@link #correctCorporateAction}, answering the action as it now stands (W-934). */
    @Transactional
    public CorporateActionResponse correct(String id, CorporateActionDto correction) {
        CorporateActionEntity recorded = getCorporateActionDetails(id);
        validateCorporateActionData(correction);
        CorporateActionEntity corrected = correction.getAsEntity();
        corrected.setId(id);
        CorporateActionCorrection.refuseAnotherEvent(recorded, corrected);
        refuseClash(corrected);
        List<CorporateActionLegEntity> legs = CorporateActionLegShapes.resolveAndValidate(
                correction, id, instrumentAliasService::requireValidIsin);
        if (corporateActionUse.isUsed(recorded)) {
            CorporateActionCorrection.refuseChangeOfUsedFacts(recorded, getLegs(id), corrected, legs);
        }
        List<IssuedIsin> added = CorporateActionCorrection.addedIsins(recorded, corrected);

        // The loaded action is written when the transaction ends; saving it here would merge it into itself, emptying its demerged stocks.
        BeanUtils.copyProperties(corrected, recorded, "id");
        corporateActionLegRepository.deleteByCorporateActionId(id);
        // Hibernate writes inserts before deletes, and a leg's index is unique within its action.
        corporateActionLegRepository.flush();
        corporateActionLegRepository.saveAll(legs);
        demergedStocks.putOnFile(correction, IssuedIsin.of(corrected));
        added.forEach(this::putOnFile);
        return CorporateActionResponse.from(recorded, legs);
    }

    private void refuseClash(CorporateActionEntity corporateActionEntity) {
        List<CorporateActionEntity> actions = othersOfItsDay(corporateActionEntity);
        CorporateActionEntity actionForSameStock = TCollectionUtil.findFirst(actions, action -> action.getType() == corporateActionEntity.getType());

        if (actionForSameStock != null) {
            throw CorporateActionRefusal.ofOthers(CorporateActionRefusalReason.ALREADY_RECORDED, List.of(actionForSameStock.getId()),
                    "Corporate actions is already present id: " + actionForSameStock.getId());
        }

        refuseTakenPriority(actions, corporateActionEntity.getPriority());
    }

    /** The other actions on the action's stock with its record date. */
    private List<CorporateActionEntity> othersOfItsDay(CorporateActionEntity action) {
        return corporateActionRepository.findByStockCodeAndRecordDateAndOrderByPriorityAsc(action.getStockCode(), action.getRecordDate())
                .stream().filter(other -> !other.getId().equals(action.getId())).toList();
    }

    private static void refuseTakenPriority(List<CorporateActionEntity> actions, int priority) {
        List<String> holdingIt = actions.stream().filter(action -> action.getPriority() == priority).map(CorporateActionEntity::getId).toList();
        if (!holdingIt.isEmpty()) {
            List<String> actionIds = TCollectionUtil.map(actions, CorporateActionEntity::getId);
            throw CorporateActionRefusal.ofOthers(CorporateActionRefusalReason.ORDER_TAKEN, holdingIt,
                    "Update the priorities for the corporate actions with Ids: " + actionIds);
        }
    }

    private void putOnFile(IssuedIsin issued) {
        if (issued.replacesEarlier()) {
            instrumentAliasService.moveIsin(issued.stockCode(), issued.isin(), issued.from());
        } else {
            instrumentAliasService.registerIsinFrom(issued.stockCode(), issued.isin(), issued.from());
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
            throw CorporateActionRefusal.of(CorporateActionRefusalReason.NOT_ON_FILE, "No corporate action found with id: " + id);
        }
        return corporateAction.get();
    }

    /**
     * Moves an action among those of its stock and day. Refused once used, since a rebuild replays actions in this order and would change
     * holdings already computed (W-812), and where another action of the day has the number.
     */
    @Transactional
    public String updateCorporateActionPriority(String id, int priority) {

        Optional<CorporateActionEntity> existingAction = corporateActionRepository.findById(id);
        if (existingAction.isEmpty()) {
            throw CorporateActionRefusal.of(CorporateActionRefusalReason.NOT_ON_FILE, "No corporate actions found with id: " + id);
        }
        CorporateActionEntity entity = existingAction.get();
        int existingPriority = entity.getPriority();
        if (existingPriority == priority) {
            throw CorporateActionRefusal.of(CorporateActionRefusalReason.ORDER_UNCHANGED, "Existing priority and new priority is same.");
        }
        if (corporateActionUse.isUsed(entity)) {
            throw CorporateActionRefusal.of(CorporateActionRefusalReason.ALREADY_USED, "The " + entity.getType() + " on " + entity.getStockCode()
                    + " has been performed or is on a recorded trade, so its priority cannot be changed");
        }
        refuseTakenPriority(othersOfItsDay(entity), priority);
        entity.setPriority(priority);
        corporateActionRepository.save(entity);
        return "Priority has been updated for the action: " + id + " stock: " + entity.getStockCode() + " from: " + existingPriority + " to: " + priority;
    }

    /** The recorded actions the filter keeps, of every stock or of those {@code ids} alone. */
    public Page<CorporateActionEntity> getCorporateActions(Optional<List<String>> ids, CorporateActionFilter filter, Pageable pageable) {
        Specification<CorporateActionEntity> matching = filter.matching();
        return corporateActionRepository.findAll(
                ids.map(named -> matching.and((action, _, _) -> action.get("id").in(named))).orElse(matching), latestRecordFirst(pageable));
    }

    /** What rests on a recorded action, so an admin knows before a delete or a correction is refused (W-811). */
    @Transactional(readOnly = true)
    public CorporateActionUseResponse useOf(String id) {
        CorporateActionEntity action = getCorporateActionDetails(id);
        return new CorporateActionUseResponse(corporateActionUse.isUsed(action), IssuedIsin.of(action).stream()
                .map(IssuedIsin::putOnFile).toList());
    }

    /** Removes an action recorded by mistake; refused once holdings, trades or the ISINs on file rest on it (W-656). */
    @Transactional
    public void deleteCorporateActions(String id) {
        CorporateActionEntity action = getCorporateActionDetails(id);
        String named = "The " + action.getType() + " on " + action.getStockCode() + " (record date " + action.getRecordDate() + ")";
        if (corporateActionUse.isUsed(action)) {
            throw CorporateActionRefusal.of(CorporateActionRefusalReason.ALREADY_USED,
                    named + " has been performed or is on a recorded trade, so it cannot be deleted");
        }
        List<IssuedIsin> issued = IssuedIsin.of(action);
        if (!issued.isEmpty()) {
            throw CorporateActionRefusal.ofIsins(issued.stream().map(IssuedIsin::putOnFile).toList(), named + " put on file "
                    + issued.stream().map(IssuedIsin::describe).collect(Collectors.joining(", "))
                    + ", so it cannot be deleted");
        }
        corporateActionRepository.delete(action);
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
            throw CorporateActionApplyRefusal.ofRequest(CorporateActionApplyRefusal.Reason.BROKER_MISSING, "Invalid action perform details: " + actionPerformDto);
        }

        if (actionPerformDto.brokerName() != null) {
            log.info("Performing corporate actions for broker: {}, for CA: {}", actionPerformDto.brokerName(), actionPerformDto);
            return new CorporateActionPerformResult(performedActionNames.named(
                    performPendingCorporateActions(email, actionPerformDto, actionPerformDto.brokerName())));
        }

        List<PerformedAction> performed = new ArrayList<>();
        for (BrokerName value : BrokerName.values()) {
            log.info("Performing corporate actions for all brokers for CA: {}", actionPerformDto);
            performed.addAll(performPendingCorporateActions(email, actionPerformDto, value));
        }
        return new CorporateActionPerformResult(performedActionNames.named(performed));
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
                corporateAction.getRecordDate(), brokerName, outcome, reason, holdings, null, null);
    }

    private static PerformedAction skipped(CorporateActionEntity action, BrokerName broker, CorporateActionSkipReason why, String reason) {
        return new PerformedAction(action.getId(), action.getType(), action.getStockCode(), action.getRecordDate(), broker,
                CorporateActionPerformOutcome.SKIPPED, reason, List.of(), why, null);
    }

    /** The month a quarter starts in, by its name; anything else is refused naming the four (W-315). */
    private static Month quarterStart(String month) {
        return QUARTER_START_MONTHS.stream()
                .filter(start -> start.name().equals(month))
                .findFirst()
                .orElseThrow(() -> CorporateActionApplyRefusal.ofRequest(CorporateActionApplyRefusal.Reason.NOT_A_QUARTERS_START, "A quarter starts in one of " + QUARTER_START_MONTHS
                        + ", but the month was '" + month + "'"));
    }

    private List<CorporateActionEntity> getCurrentQuarterCorporateActions(LocalDate start, LocalDate transactionDate) {
        return corporateActionRepository.findByTypeInAndRecordDateBetween(CorporateActionType.FILTERABLE_CORPORATE_ACTIONS, start, transactionDate);
    }

    /** Applies the one action a user chose at one broker, as the quarter's run applies it there (W-735). */
    @Transactional
    public PerformedAction performForBroker(String email, String id, BrokerName brokerName) {
        CorporateActionEntity action = getCorporateActionDetails(id);
        if (!CorporateActionType.FILTERABLE_CORPORATE_ACTIONS.contains(action.getType())) {
            throw CorporateActionApplyRefusal.ofEvent(CorporateActionApplyRefusal.Reason.RECORDED_ONLY, action, "A " + action.getType() + " is not applied to a holding");
        }
        return performedActionNames.named(List.of(performPendingCorporateAction(email, action, brokerName))).getFirst();
    }

    /** Applies one action for one broker in the caller's transaction or a new transaction for a direct call. */
    @Transactional
    public PerformedAction performPendingCorporateAction(String email, CorporateActionEntity corporateAction, BrokerName brokerName) {

        Optional<String> waiting = heldTradeService.whyActionsWaitFor(email, corporateAction.getStockCode(), brokerName);
        if (waiting.isPresent()) {
            return skipped(corporateAction, brokerName, CorporateActionSkipReason.TRADES_WAITING, waiting.get());
        }
        CorporateActionType corporateActionType = corporateAction.getType();
        if (CorporateActionType.FILTERABLE_CORPORATE_ACTIONS.contains(corporateActionType)) {
            if (corporateAction.getExDate() != null && corporateAction.getExDate().isAfter(LocalDate.now(clock))) {
                return skipped(corporateAction, brokerName, CorporateActionSkipReason.NOT_YET_DUE, "action ex-date has not arrived");
            }
            return applyFromHistory(email, corporateAction, brokerName);
        }
        throw new IllegalArgumentException("Invalid action type " + corporateActionType);
    }

    private PerformedAction applyFromHistory(String email, CorporateActionEntity action, BrokerName broker) {
        requireAllotmentDate(action);
        if (action.getExDate() == null) {
            return skipped(action, broker, CorporateActionSkipReason.EX_DATE_MISSING,
                    action.getType() + " on " + action.getStockCode() + " has no ex-date");
        }
        if (action.getType() == CorporateActionType.STOCK_SPLIT) {
            requireReadRatio(action);
        }
        holdingKeyLock.holdForAction(email, broker, action.getId());
        List<AppliedCorporateActionEntity> recorded = appliedCorporateActionRepository.findByEmail(email).stream()
                .filter(row -> action.getId().equals(row.getCorporateActionId()) && broker == row.getBrokerName()).toList();
        List<PreparedHolding> prepared;
        try {
            prepared = prepareHoldings(email, action, broker, recorded);
        } catch (EntitlementRefused refusal) {
            return skipped(action, broker, CorporateActionSkipReason.HOLDING_NOT_RECONCILED, refusal.getMessage());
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
        List<CorporateActionLegEntity> legs = corporateActionLegRepository.findByCorporateActionIdOrderByLegIndexAsc(action.getId());
        requireTargetIsinsMatchRegistry(action, legs, candidates.getFirst());
        List<HoldingKey> locked = holdingRebuildDryRun.actionFamilyKeys(email, candidates, action, legs);
        locked.forEach(holdingKeyLock::holdFor);
        List<ActionHistory> histories = holdingRebuildDryRun.actionHistories(email, candidates, action, legs);
        for (ActionHistory history : histories) {
            if (!locked.containsAll(history.current().family())) {
                throw new EntitlementRefused(history.key(), "holding family changed while taking its locks; try applying again");
            }
        }
        return histories.stream().flatMap(history -> prepareHolding(action, history).stream()).toList();
    }

    /** A conversion leg naming a target ISIN must agree with the registry's for that code on the ex-date (W-573). */
    private void requireTargetIsinsMatchRegistry(CorporateActionEntity action, List<CorporateActionLegEntity> legs,
                                                 HoldingKey key) {
        if (!CorporateActionType.CONVERSION_ACTIONS.contains(action.getType()) || action.getExDate() == null) {
            return;
        }
        for (CorporateActionLegEntity leg : legs) {
            if (leg.getKind() != CorporateActionLegKind.TO_INSTRUMENT || !StringUtils.hasText(leg.getTargetIsin())) {
                continue;
            }
            Optional<String> registered = instrumentAliasService.isinOn(leg.getTargetStockCode(), action.getExDate());
            if (registered.isPresent() && !registered.get().equals(leg.getTargetIsin())) {
                throw new EntitlementRefused(key, "the " + action.getType() + " target leg for " + leg.getTargetStockCode()
                        + " names ISIN " + leg.getTargetIsin() + " but the registry holds " + registered.get()
                        + " on " + action.getExDate());
            }
        }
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

        List<TransactionEntity> recorded = recordedCredits(action, history);
        List<CorporateActionLegEntity> legs = corporateActionLegRepository.findByCorporateActionIdOrderByLegIndexAsc(action.getId());
        FamilyReplay preview = history.preview(action, recorded, legs);
        requireReplayable(key, preview);
        List<CreditChange> credits = prepareCredits(action, key, recorded, preview);
        if (!credits.isEmpty() && recorded.isEmpty()) {
            preview = history.preview(action, credits.stream().map(CreditChange::transaction).toList(), legs);
            requireReplayable(key, preview);
        }
        boolean reached = reached(action, preview);
        if (applied ? credits.isEmpty() && preview.differences().isEmpty() : !reached) {
            return Optional.empty();
        }
        validateDownstream(action, history, preview, laterActions);
        return Optional.of(new PreparedHolding(key, Optional.of(preview), List.of(), credits, !applied, historical));
    }

    /** The credits a stored action already wrote to this family: bonus credits on the parent, conversion credits on the target lots. */
    private static List<TransactionEntity> recordedCredits(CorporateActionEntity action, ActionHistory history) {
        return switch (action.getType()) {
            case BONUS -> history.bonusTransactions(action);
            case DEMERGER, MERGER, CONSOLIDATION_WITH_CASH, SCHEME_MERGER, SEGREGATED_PORTFOLIO,
                    RIGHTS_ENTITLEMENT, PARTLY_PAID_CALL ->
                    history.conversionTransactions(action);
            default -> List.of();
        };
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
        if (CorporateActionType.CONVERSION_ACTIONS.contains(action.getType())
                || action.getType() == CorporateActionType.RIGHTS_ENTITLEMENT_LAPSE
                || action.getType() == CorporateActionType.BOND_FACE_VALUE_REDUCTION) {
            throw new EntitlementRefused(key, "a " + action.getType() + " cannot be applied to a holding with a removed-flow trade");
        }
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
        return Optional.of(new PreparedHolding(key, Optional.empty(), opening, List.of(), true, false));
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

    /** The credits this action's apply would write: one bonus credit, or one conversion credit per source lot it converts. */
    private List<CreditChange> prepareCredits(CorporateActionEntity action, HoldingKey key, List<TransactionEntity> recorded,
                                              FamilyReplay preview) {
        if (action.getType() == CorporateActionType.DEMERGER || CorporateActionType.CONVERSION_ACTIONS.contains(action.getType())) {
            return prepareConversionCredits(action, key, recorded, preview);
        }
        return prepareBonusCredit(action, key, recorded, preview).map(List::of).orElseGet(List::of);
    }

    /**
     * Each conversion credit, matched to the stored credit of the same source lot (W-540e2b2, W-540i1): a new credit is minted with
     * the target stock's allotment-day ISIN, an existing one is corrected in place under its id and given its adopted source link, and
     * a stored positive credit no target lot owns is refused.
     */
    private List<CreditChange> prepareConversionCredits(CorporateActionEntity action, HoldingKey key,
                                                        List<TransactionEntity> recorded, FamilyReplay preview) {
        List<ConversionCredit> projected = preview.replayed().conversionCredits().stream()
                .filter(credit -> action.getId().equals(credit.corporateActionId())).toList();
        List<CreditChange> changes = new ArrayList<>();
        Set<String> matched = new HashSet<>();
        for (ConversionCredit credit : projected) {
            if (credit.quantity() <= 0) {
                continue;
            }
            if (credit.existingTransactionId().isPresent()) {
                TransactionEntity old = recorded.stream()
                        .filter(row -> credit.existingTransactionId().get().equals(row.getId())).findFirst()
                        .orElseThrow(() -> new EntitlementRefused(key, "conversion credit "
                                + credit.existingTransactionId().get() + " is not a credit of this holding"));
                matched.add(old.getId());
                if (old.getQuantity() == null || old.getQuantity() <= 0) {
                    throw new EntitlementRefused(key, "demerger credit " + old.getId()
                            + " cannot be reconciled to " + credit.quantity() + " shares");
                }
                correctedCredit(old, credit).ifPresent(changes::add);
            } else {
                changes.add(new CreditChange(newConversionTransaction(action, credit), credit.quantity()));
            }
        }
        List<String> orphaned = recorded.stream().filter(row -> !matched.contains(row.getId()))
                .filter(row -> row.getQuantity() != null && row.getQuantity() > 0)
                .map(TransactionEntity::getId).sorted().toList();
        if (!orphaned.isEmpty()) {
            throw new EntitlementRefused(key, "conversion credit " + orphaned + " cannot be reconciled to a target lot");
        }
        return changes;
    }

    /** The change a stored credit needs to take its captured cost, charges and source link (W-540e2b F3); empty when it already has. */
    private static Optional<CreditChange> correctedCredit(TransactionEntity old, ConversionCredit credit) {
        double totalValue = TMoney.scale(credit.quantity() * credit.price());
        if (DoubleUtil.equal(old.getQuantity(), credit.quantity())
                && DoubleUtil.equal(old.getPrice(), credit.price())
                && DoubleUtil.equal(old.getTotalValue(), totalValue)
                && DoubleUtil.equal(old.getBrokerCharges(), credit.brokerCharges())
                && DoubleUtil.equal(old.getMiscCharges(), credit.miscCharges())
                && Objects.equals(old.getSourceLotId(), credit.sourceLotId())
                && Objects.equals(old.getIsin(), credit.isin())) {
            return Optional.empty();
        }
        old.setPrice(credit.price());
        old.setTotalValue(totalValue);
        old.setBrokerCharges(credit.brokerCharges());
        old.setMiscCharges(credit.miscCharges());
        old.setSourceLotId(credit.sourceLotId());
        old.setIsin(credit.isin());
        return Optional.of(new CreditChange(old, credit.quantity()));
    }

    private TransactionEntity newConversionTransaction(CorporateActionEntity action, ConversionCredit credit) {
        TransactionEntity transaction = conversionCreditShape(credit, action);
        transaction.setId(UUID.randomUUID().toString());
        transaction.setIsin(credit.isin() != null ? credit.isin()
                : instrumentAliasService.tradedIsin(credit.key().stockCode(), credit.creditDate(), Optional.empty()));
        return transaction;
    }

    private Optional<CreditChange> prepareBonusCredit(CorporateActionEntity action, HoldingKey key, List<TransactionEntity> recorded,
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
        transaction.setQuantity((double) credit.quantity());
        transaction.setTransactionDate(credit.creditDate());
        transaction.setCorporateActionType(CorporateActionType.BONUS);
        transaction.setIsin(instrumentAliasService.tradedIsin(key.stockCode(), credit.creditDate(), Optional.empty()));
        transaction.getCorporateActions().add(TJsonMapper.copy(action, CorporateActionEntity.class));
        return transaction;
    }

    private static boolean reached(CorporateActionEntity action, FamilyReplay preview) {
        return switch (action.getType()) {
            case BONUS -> preview.replayed().bonusCredits().stream()
                    .anyMatch(credit -> action.getId().equals(credit.corporateActionId()));
            // A split or demerger reaches its lots directly, so the action's copy on any replayed lot counts (W-475, W-555):
            // a demerger with no child share still reprices and stamps its parent.
            default -> preview.replayed().lots().stream().flatMap(lot -> lot.getCorporateActions().stream())
                    .anyMatch(copy -> action.getId().equals(copy.getId()));
        };
    }

    private static void validateDownstream(CorporateActionEntity action, ActionHistory history, FamilyReplay preview,
                                           List<ReplayedAction> laterActions) {
        List<BonusCredit> before = history.current().replayed().bonusCredits().stream()
                .filter(credit -> !action.getId().equals(credit.corporateActionId())).toList();
        List<BonusCredit> after = preview.replayed().bonusCredits().stream()
                .filter(credit -> !action.getId().equals(credit.corporateActionId())).toList();
        boolean laterBonusDiffers = laterActions.stream().map(ReplayedAction::action).filter(CorporateActionService::isBonus)
                .anyMatch(later -> !creditsAgree(later, history.bonusTransactions(later), after));
        boolean laterConversionDiffers = laterActions.stream().map(ReplayedAction::action)
                .filter(later -> later.getType() == CorporateActionType.DEMERGER
                        || CorporateActionType.CONVERSION_ACTIONS.contains(later.getType()))
                .anyMatch(later -> !conversionCreditsAgree(later, history.conversionTransactions(later),
                        preview.replayed().conversionCredits()));
        if (!before.equals(after) || laterBonusDiffers || laterConversionDiffers) {
            throw new EntitlementRefused(history.key(), "applying " + action.getId() + " requires reconciling another action's allotment");
        }
    }

    /** Whether a later demerger's or conversion's stored credits agree with the preview's, by source lot (W-540e2b2 step 7, W-540i1). */
    private static boolean conversionCreditsAgree(CorporateActionEntity action, List<TransactionEntity> recorded,
                                                  List<ConversionCredit> projected) {
        Map<String, Double> stored = new TreeMap<>();
        for (TransactionEntity row : recorded) {
            if (row.getQuantity() != null && row.getQuantity() > 0) {
                stored.merge(Objects.requireNonNullElse(row.getSourceLotId(), ""), row.getQuantity(), Double::sum);
            }
        }
        Map<String, Double> expected = new TreeMap<>();
        projected.stream().filter(credit -> action.getId().equals(credit.corporateActionId()))
                .forEach(credit -> expected.merge(Objects.requireNonNullElse(credit.sourceLotId(), ""), credit.quantity(), Double::sum));
        return stored.equals(expected);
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
        if (action.getType() == CorporateActionType.DEMERGER) {
            requireStocksOf(action);
        }
        for (CreditChange change : holding.credits()) {
            change.transaction().setQuantity(change.quantity());
            transactionService.saveCorporateActionProcessedTransactions(List.of(change.transaction()));
        }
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
        } else if (action.getType() == CorporateActionType.DEMERGER) {
            processDemergerOfShares(action, key.brokerName(), new ArrayList<>(holding.legacyLots()));
        } else if (!isBonus(action)) {
            applySplit(action, SplitRatio.parse(action.getRatio()), holding.legacyLots());
        } else if (CorporateActionEffects.bonusQuantity(action, holding.legacyLots()) > 0) {
            allotBonus(key.email(), action, key.brokerName(), new Holder(key.accountHolderId()),
                    new ArrayList<>(holding.legacyLots()), action.getExDate());
        }
        return new HoldingOutcome(key.stockCode(), key.brokerName(), key.accountHolderId(), status, null, null, null);
    }

    private static boolean isBonus(CorporateActionEntity action) {
        return action.getType() == CorporateActionType.BONUS;
    }

    private record CreditChange(TransactionEntity transaction, double quantity) {
    }

    private record PreparedHolding(HoldingKey key, Optional<FamilyReplay> replay, List<AssetEntity> legacyLots,
                                   List<CreditChange> credits, boolean writeLedger, boolean historical) {
    }

    private static final class EntitlementRefused extends IllegalArgumentException {
        private EntitlementRefused(HoldingKey key, String reason) {
            super(key.stockCode() + " at " + key.brokerName() + " for holder " + key.accountHolderId() + ": " + reason);
        }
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
            case BONUS, STOCK_SPLIT, DEMERGER, MERGER, CONSOLIDATION_WITH_CASH, SCHEME_MERGER, SEGREGATED_PORTFOLIO ->
                    throw CorporateActionApplyRefusal.ofEvent(CorporateActionApplyRefusal.Reason.APPLIED_BY_EACH_USER, action, "A " + action.getType()
                            + " applies per user and broker, through PUT /api/v1/me/corporate-actions/perform");
            default -> throw CorporateActionApplyRefusal.ofEvent(CorporateActionApplyRefusal.Reason.RECORDED_ONLY, action, "A " + action.getType() + " is recorded, not performed");
        }
        return "Corporate action: " + action.getType() + " noted successfully for stock: " + action.getStockCode();
    }

    private void renameStock(CorporateActionEntity rename) {
        validateRenameData(rename.getToStockCode(), rename.getToStockName());
        stockRenameService.rename(rename);
        if (StringUtils.hasText(rename.getToIsin())) {
            instrumentAliasService.moveIsin(rename.getToStockCode(), rename.getToIsin(), rename.getExDate());
        }
        stockCodeReferences.move(rename.getStockCode(), rename.getToStockCode(), rename.getToStockName());
        log.info("Processed name or symbol change for stock: {} to: {}", rename.getStockCode(), rename.getToStockCode());
    }

    /**
     * Refuses a bonus with no allotment date (W-088k4a): the holding period runs from the allotment, so the action cannot be
     * performed. Called before the action lock in {@link #applyFromHistory}, so the legal reason exists once.
     */
    private static void requireAllotmentDate(CorporateActionEntity corporateAction) {
        if (isBonus(corporateAction) && corporateAction.getAllotmentDate() == null) {
            throw CorporateActionApplyRefusal.ofEvent(CorporateActionApplyRefusal.Reason.ALLOTMENT_DATE_MISSING, corporateAction, "The bonus on " + corporateAction.getStockCode() + " (record date "
                    + corporateAction.getRecordDate() + ") has no"
                    + " allotment date; a bonus share's holding period runs from its allotment (Income-tax Act, 1961"
                    + " Explanation 1(i)(f) to s.2(42A); Income-tax Act, 2025 s.2(101)(c)(C)(IV)) — add it before"
                    + " performing");
        }
    }

    private static void requireReadRatio(CorporateActionEntity split) {
        try {
            SplitRatio.parse(split.getRatio());
        } catch (IllegalArgumentException notRead) {
            throw CorporateActionApplyRefusal.ofEvent(CorporateActionApplyRefusal.Reason.RATIO_NOT_READ, split, notRead.getMessage());
        }
    }

    /** One account holder's lots at a broker, as a depository keeps them. */
    private record Holder(String accountHolderId) {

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
            log.warn("Corporate action {} added several bonus transactions: {}", corporateAction.getId(), newTransactionIds);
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

        log.info("Corporate action {} added bonus transaction {}", corporateAction.getId(), newTransactionIds.getFirst());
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
                .appliedAt(LocalDateTime.now(ZoneOffset.UTC))
                .build());
    }

    private void applySplit(CorporateActionEntity corporateAction, SplitRatio ratio, List<AssetEntity> lots) {
        CorporateActionEffects.split(corporateAction, ratio, lots);
        portfolioService.saveCorporateActionProcessedStocks(lots);
    }

    private void processDemergerOfShares(CorporateActionEntity corporateAction, BrokerName brokerName, List<AssetEntity> stockEntities) {
        List<CorporateActionEffects.ConvertedLot> children = CorporateActionEffects.demerge(corporateAction, stockEntities,
                portfolioService::splitBuyChargesForDemerger);
        children.forEach(child -> recordAllotment(child, corporateAction));
        List<AssetEntity> demerged = new ArrayList<>(children.stream().map(CorporateActionEffects.ConvertedLot::lot).toList());
        demerged.addAll(stockEntities);
        portfolioService.saveCorporateActionProcessedStocks(demerged);
        log.info("Corporate action {} added the demerged lots", corporateAction.getId());
    }

    /** Every stock the demerger gives is on file under its type before a lot moves to it, so an unknown one is refused with nothing changed. */
    private void requireStocksOf(CorporateActionEntity demerger) {
        DemergerDetail detail = demerger.getDemergerDetail();
        Stream.concat(Stream.of(StringUtils.hasText(detail.getMainStockCode()) ? detail.getMainStockCode() : demerger.getStockCode()),
                        detail.getDemergerStocks().stream().map(DemergerDetail.DemergerStock::getStockCode))
                .forEach(stockCode -> instrumentService.requireType(stockCode, demerger.getAssetType()));
    }

    /** One new lot's allotment of the demerged company: the allotment transaction saved and linked to it and to its parent lot. */
    private void recordAllotment(CorporateActionEffects.ConvertedLot child, CorporateActionEntity corporateAction) {
        TransactionEntity allotmentTxn = conversionAllotmentTransaction(child, corporateAction);
        AssetEntity lot = child.lot();
        // The new company's own ISIN on the allotment day, never the parent's (W-522 C2a)
        String allottedIsin = instrumentAliasService.tradedIsin(lot.getStockCode(), allotmentTxn.getTransactionDate(), Optional.empty());
        lot.setIsin(allottedIsin);
        allotmentTxn.setIsin(allottedIsin);
        List<String> savedIds = transactionService.saveCorporateActionProcessedTransactions(List.of(allotmentTxn));
        lot.setBuyTransactionIds(new ArrayList<>(savedIds));
    }

    /**
     * Records a demerger allotment as a processed BUY transaction linked to the new lot (W-476), matching the bonus
     * allotment's non-trade shape (null tradeFlow, no order/idempotency/fingerprint keys).
     */
    private static TransactionEntity conversionAllotmentTransaction(CorporateActionEffects.ConvertedLot child,
                                                                    CorporateActionEntity corporateAction) {
        AssetEntity lot = child.lot();
        LocalDate allotmentDate = corporateAction.getAllotmentDate() != null ? corporateAction.getAllotmentDate()
                : (corporateAction.getExDate() != null ? corporateAction.getExDate() : lot.getTransactionDate());
        ConversionCredit credit = new ConversionCredit(HoldingKey.of(lot), corporateAction.getId(), child.sourceLotId(),
                allotmentDate, lot.getQuantity(), Optional.empty(), lot.getSegment(), lot.getExchangeName(),
                lot.getStockName(), lot.getPrice(), lot.getBrokerCharges(), lot.getMiscCharges(), lot.getIsin());
        return conversionCreditShape(credit, corporateAction);
    }

    /**
     * The allotment shape a conversion credit carries, from the credit's captured facts and its action: the target lot's apportioned
     * cost, quantity and charges as a stored fact (s.49(2C), W-540 §A9; W-476, W-540e2b, W-540i1). The caller sets the id and the ISIN.
     */
    private static TransactionEntity conversionCreditShape(ConversionCredit credit, CorporateActionEntity corporateAction) {
        HoldingKey key = credit.key();
        TransactionEntity txn = new TransactionEntity();
        txn.setEmail(key.email());
        txn.setStockCode(key.stockCode());
        txn.setStockName(credit.stockName());
        txn.setExchangeName(credit.exchangeName());
        txn.setBrokerName(key.brokerName());
        txn.setAssetType(corporateAction.getAssetType());
        txn.setSegment(credit.segment());
        txn.setAccountHolderId(key.accountHolderId());
        txn.setTransactionType(TransactionType.BUY);
        txn.setTradeFlow(null);
        txn.setQuantity(credit.quantity());
        txn.setPrice(credit.price());
        txn.setTotalValue(TMoney.scale(credit.quantity() * credit.price()));
        txn.setBrokerCharges(credit.brokerCharges());
        txn.setMiscCharges(credit.miscCharges());
        txn.setTransactionDate(credit.creditDate());
        txn.setSourceLotId(credit.sourceLotId());
        txn.setCorporateActionType(corporateAction.getType());
        txn.getCorporateActions().add(TJsonMapper.copy(corporateAction, CorporateActionEntity.class));
        return txn;
    }

    /** Codes match exactly everywhere, so a spaced one would name a stock apart from its clean twin (W-345). */
    private static void refuseOuterSpace(String field, String stockCode) {
        if (stockCode != null && !stockCode.equals(stockCode.strip())) {
            throw CorporateActionEntryRefusal.of(Reason.OUTER_SPACE, field, "Stock code \"" + stockCode + "\" has a leading or trailing space; it would name a "
                    + "stock apart from \"" + stockCode.strip() + "\"");
        }
    }

    /** A tender (buyback) is bounded by its record date and window, and its Letter of Offer may give no ex-date (W-561). */
    private static void requireExDateUnlessTender(CorporateActionDto actionWrapper) {
        if (actionWrapper.getExDate() == null && !CorporateActionType.TENDER_ACTIONS.contains(actionWrapper.getType())) {
            throw CorporateActionEntryRefusal.of(Reason.MISSING, "exDate", "Ex date is invalid");
        }
    }

    private void validateCorporateActionData(CorporateActionDto actionWrapper) {
        if (actionWrapper == null) {
            throw CorporateActionEntryRefusal.of(Reason.MISSING, "corporateAction", "Corporate action data is missing");
        }
        if (!StringUtils.hasText(actionWrapper.getStockCode())) {
            throw CorporateActionEntryRefusal.of(Reason.MISSING, "stockCode", "Stock code is missing");
        }
        refuseOuterSpace("stockCode", actionWrapper.getStockCode());
        refuseOuterSpace("toStockCode", actionWrapper.getToStockCode());
        CorporateActionDto.DemergerDetailDto demerger = actionWrapper.getDemergerDetail();
        if (demerger != null) {
            refuseOuterSpace("demergerDetail.mainStockCode", demerger.mainStockCode());
            if (demerger.demergerStocks() != null) {
                demerger.demergerStocks().forEach(stock -> refuseOuterSpace(DEMERGED_CODE, stock.stockCode()));
            }
        }
        if (actionWrapper.getType() == null) {
            throw CorporateActionEntryRefusal.of(Reason.MISSING, "type", "Invalid corporate action type");
        }
        if (actionWrapper.getRecordDate() == null) {
            throw CorporateActionEntryRefusal.of(Reason.MISSING, "recordDate", "Record date is invalid");
        }
        requireExDateUnlessTender(actionWrapper);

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
        if (actionWrapper.getType() == CorporateActionType.STOCK_SPLIT) {
            CorporateActionLegShapes.requireSplitRatio(actionWrapper.getRatio(), Optional.empty());
        }
    }

    private void validateIsinChangeData(String toIsin) {
        if (!StringUtils.hasText(toIsin)) {
            throw CorporateActionEntryRefusal.of(Reason.MISSING, "toIsin", "An ISIN change names the stock's new ISIN (toIsin), but none was given");
        }
    }

    /** Only split, demerger, rename and ISIN_CHANGE may name a new ISIN (W-523, C2a); shape is checked before saving. */
    private void validateToIsin(CorporateActionType type, String toIsin) {
        if (toIsin == null) {
            return;
        }
        if (!StringUtils.hasText(toIsin)) {
            throw CorporateActionEntryRefusal.of(Reason.BLANK, "toIsin", "toIsin is blank; omit it when the action does not issue a new ISIN");
        }
        switch (type) {
            case STOCK_SPLIT, DEMERGER, NAME_OR_SYMBOL_CHANGE, ISIN_CHANGE -> instrumentAliasService.requireValidIsin(toIsin);
            default -> throw CorporateActionEntryRefusal.of(Reason.NOT_FOR_THIS_TYPE, "toIsin", "A " + type + " does not issue a new ISIN (toIsin)");
        }
    }

    /** A rename's new code and name are what every row moves to; a missing one would leave rows with no code or name. */
    private static void validateRenameData(String toStockCode, String toStockName) {
        if (!StringUtils.hasText(toStockCode)) {
            throw CorporateActionEntryRefusal.of(Reason.MISSING, "toStockCode",
                    "A name or symbol change names the stock's new code, but none was given");
        }
        if (!StringUtils.hasText(toStockName)) {
            throw CorporateActionEntryRefusal.of(Reason.MISSING, "toStockName",
                    "A name or symbol change names the stock's new name, but none was given");
        }
    }

    private void validateDemergerData(CorporateActionDto.DemergerDetailDto demergerDetail) {
        if (demergerDetail == null) {
            throw CorporateActionEntryRefusal.of(Reason.MISSING, "demergerDetail", "Demerger data is missing");
        }
        String demergerRatio = demergerDetail.demergerRatio();
        requireDemergerRatio(demergerRatio);
        if (demergerDetail.demergerStocks() == null || demergerDetail.demergerStocks().isEmpty()) {
            throw CorporateActionEntryRefusal.of(Reason.MISSING, "demergerDetail.demergerStocks", "A demerger names the stock it allots, but none was given");
        }
        if (demergerRatio.split(":").length != demergerDetail.demergerStocks().size() + 1) {
            throw CorporateActionEntryRefusal.of(Reason.RATIO_PARTS_DIFFER, "demergerDetail.demergerRatio",
                    "Demerger ratios must have one more element than the number of demerger stocks");
        }
        String demergerPriceRatio = demergerDetail.demergerPriceRatio();
        if (demergerPriceRatio == null) {
            throw priceRatioRefused(Reason.MISSING, "missing");
        }
        if (demergerPriceRatio.split(":").length != demergerRatio.split(":").length) {
            throw CorporateActionEntryRefusal.of(Reason.RATIO_PARTS_DIFFER, "demergerDetail.demergerPriceRatio",
                    "Demerger ratios and price ratios must have the same length");
        }
        requireWholeCost(demergerPriceRatio);
        for (CorporateActionDto.DemergerStockDto stock : demergerDetail.demergerStocks()) {
            if (stock.isin() != null) {
                if (!StringUtils.hasText(stock.isin())) {
                    throw CorporateActionEntryRefusal.of(Reason.BLANK, "demergerDetail.demergerStocks.isin", "Demerged stock " + stock.stockCode()
                            + " has a blank isin; omit it when unknown");
                }
                instrumentAliasService.requireValidIsin(stock.isin());
            }
        }
    }

    private static void requireDemergerRatio(String demergerRatio) {
        if (demergerRatio == null || !demergerRatio.matches(WHOLE_RATIO)) {
            throw CorporateActionEntryRefusal.of(demergerRatio == null ? Reason.MISSING : Reason.RATIO_NOT_READ, "demergerDetail.demergerRatio",
                    "A demerger's ratio is new shares to shares held, two whole numbers above nil"
                    + " such as 1:10, but it was " + Objects.requireNonNullElse(demergerRatio, "missing"));
        }
    }

    /**
     * The price ratio is read as the per cent of cost each company keeps, main first ({@code demergeLots}), so the parts must be above nil
     * and apportion the whole cost: compared in hundredths, so 86.49:13.51 passes and 80:20.01 does not (W-381b).
     */
    private static void requireWholeCost(String demergerPriceRatio) {
        if (!demergerPriceRatio.matches(PER_CENT_RATIO)) {
            throw priceRatioRefused(Reason.COST_NOT_WHOLE, demergerPriceRatio);
        }
        String[] parts = demergerPriceRatio.split(":");
        long mainHundredths = Math.round(Double.parseDouble(parts[0]) * 100);
        long demergedHundredths = Math.round(Double.parseDouble(parts[1]) * 100);
        if (mainHundredths == 0 || demergedHundredths == 0 || mainHundredths + demergedHundredths != WHOLE_COST_HUNDREDTHS) {
            throw priceRatioRefused(Reason.COST_NOT_WHOLE, demergerPriceRatio);
        }
    }

    private static ExplainedRefusalException priceRatioRefused(Reason reason, String given) {
        return CorporateActionEntryRefusal.of(reason, "demergerDetail.demergerPriceRatio",
                "A demerger's price ratio is the per cent of cost each company keeps, main first, such as"
                + " 86.49:13.51, adding up to 100, but it was " + given);
    }

    private void validateBonusData(CorporateActionDto corporateActionDto) {
        String ratio = corporateActionDto.getRatio();
        if (ratio == null || !ratio.matches(WHOLE_RATIO)) {
            throw CorporateActionEntryRefusal.of(ratio == null ? Reason.MISSING : Reason.RATIO_NOT_READ, "ratio",
                    "A bonus ratio is new shares to shares held, two whole numbers above nil such as 1:1,"
                    + " but it was " + Objects.requireNonNullElse(ratio, "missing"));
        }
    }
}
