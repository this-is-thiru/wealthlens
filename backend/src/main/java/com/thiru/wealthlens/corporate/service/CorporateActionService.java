package com.thiru.wealthlens.corporate.service;
import com.thiru.wealthlens.corporate.dto.CorporateActionDto;
import com.thiru.wealthlens.corporate.dto.CorporateActionPerformDto;
import com.thiru.wealthlens.corporate.dto.SplitRatio;
import com.thiru.wealthlens.corporate.dto.context.DemergedStockContext;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.LastlyPerformedCorporateAction;
import com.thiru.wealthlens.corporate.entity.model.DemergerDetail;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.LastlyPerformedCorporateActionRepo;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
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
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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
    private final LastlyPerformedCorporateActionRepo lastlyPerformedCorporateActionRepo;
    private final InstrumentAliasService instrumentAliasService;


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

        corporateActionRepository.save(corporateActionEntity);
        updateRegistryForAction(corporateActionEntity);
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
    public void performPendingCorporateActions(String email, CorporateActionPerformDto actionPerformDto, boolean allBrokers) {
        if (actionPerformDto.brokerName() == null && !allBrokers) {
            throw new IllegalArgumentException("Invalid action perform details: " + actionPerformDto);
        }

        if (actionPerformDto.brokerName() != null) {
            log.info("Performing corporate actions for broker: {}, for CA: {}", actionPerformDto.brokerName(), actionPerformDto);
            performPendingCorporateActions(email, actionPerformDto, actionPerformDto.brokerName());
            return;
        }

        for (BrokerName value : BrokerName.values()) {
            log.info("Performing corporate actions for all brokers for CA: {}", actionPerformDto);
            performPendingCorporateActions(email, actionPerformDto, value);
        }
    }

    private void performPendingCorporateActions(String email, CorporateActionPerformDto actionPerformDto, BrokerName brokerName) {

        Month quarterStart = quarterStart(actionPerformDto.month());

        LocalDate fromDate = LocalDate.of(actionPerformDto.year(), quarterStart, ONE);
        LocalDate toDate;
        if (Month.OCTOBER == quarterStart) {
            toDate = LocalDate.of(actionPerformDto.year() + 1, quarterStart.plus(3), ONE).minusDays(ONE);
        } else {
            toDate = LocalDate.of(actionPerformDto.year(), quarterStart.plus(3), ONE).minusDays(ONE);
        }

        List<CorporateActionEntity> corporateActions = getCurrentQuarterCorporateActions(fromDate, toDate);

        for (CorporateActionEntity corporateAction : corporateActions) {
            if (skipPendingCorporateAction(email, corporateAction)) {
                continue;
            }
            performPendingCorporateAction(email, corporateAction, brokerName);
        }

        log.info("Considered {} corporate actions for broker {} in {} – {}: {}", corporateActions.size(), brokerName, fromDate, toDate,
                corporateActions.stream().map(CorporateActionEntity::getId).toList());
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

    private boolean skipPendingCorporateAction(String email, CorporateActionEntity corporateAction) {

        String stockCode = corporateAction.getStockCode();
        AssetType assetType = corporateAction.getAssetType();
        LocalDate recordDate = corporateAction.getRecordDate();

        List<TransactionEntity> beforeTemporaryTransactions = temporaryTransactionService
                .findTempTransactionsBefore(email, stockCode, assetType, recordDate);

        return !beforeTemporaryTransactions.isEmpty();
    }

    public void performPendingCorporateAction(String email, CorporateActionEntity corporateAction, BrokerName brokerName) {

        String stockCode = corporateAction.getStockCode();
        heldTradeService.requireNoneOpenFor(email, stockCode, brokerName);
        CorporateActionType corporateActionType = corporateAction.getType();
        AssetType assetType = corporateAction.getAssetType();
        LocalDate recordDate = corporateAction.getRecordDate();

        var lastlyPerformedCA = lastlyPerformedCorporateActionRepo.findLastPerformedCA(email, stockCode, assetType, corporateActionType, brokerName);

        if (lastlyPerformedCA.isPresent()) {
            LastlyPerformedCorporateAction lastlyPerformedCorporateAction = lastlyPerformedCA.get();
            // The guard holds the ex-date of the last action performed; read against the record date, an ex-date before it re-applied the action (W-381a)
            if (lastlyPerformedCorporateAction.getActionDate().isAfter(corporateAction.getExDate().minusDays(ONE))) {
                log.warn("Corporate action: {} for stock: {}, and broker: {} is already performed with record date: {}", corporateActionType, stockCode, brokerName, recordDate);
                return;
            }
        }

        CorporateActionType action = corporateAction.getType();

        switch (action) {
            case BONUS -> processBonusShares(email, corporateAction, brokerName);
            case DEMERGER -> processDemergerOfShares(email, corporateAction, brokerName);
            case STOCK_SPLIT -> processStockSplit(email, corporateAction, brokerName);
            default -> throw new IllegalArgumentException("Invalid action type" + action);
        }

        log.info("Corporate action: {} noted successfully for stock: {}", action, corporateAction.getStockCode());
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
        renameInActions(rename);
        renameInGuards(rename.getStockCode(), rename.getToStockCode());
        log.info("Processed name or symbol change for stock: {} to: {}", rename.getStockCode(), rename.getToStockCode());
    }

    /** Earlier splits, bonuses and demergers name the stock by its code; a rename's own row is the fact and stays. */
    private void renameInActions(CorporateActionEntity rename) {
        String stockCode = rename.getStockCode();
        List<CorporateActionEntity> naming = corporateActionRepository.findNaming(stockCode).stream()
                .filter(action -> action.getType() != CorporateActionType.NAME_OR_SYMBOL_CHANGE)
                .toList();
        for (CorporateActionEntity action : naming) {
            if (stockCode.equals(action.getStockCode())) {
                action.setStockCode(rename.getToStockCode());
                action.setStockName(rename.getToStockName());
            }
            DemergerDetail demerger = action.getDemergerDetail();
            if (demerger != null) {
                if (stockCode.equals(demerger.getMainStockCode())) {
                    demerger.setMainStockCode(rename.getToStockCode());
                    demerger.setMainStockName(rename.getToStockName());
                }
                demerger.getDemergerStocks().stream().filter(stock -> stockCode.equals(stock.getStockCode())).forEach(stock -> {
                    stock.setStockCode(rename.getToStockCode());
                    stock.setStockName(rename.getToStockName());
                });
            }
        }
        corporateActionRepository.saveAll(naming);
    }

    /**
     * A guard row moves with its stock. Where the new code already has one for the same user, broker and action, the later
     * date is kept in one row, since the guard is read as one row per key.
     */
    private void renameInGuards(String stockCode, String toStockCode) {
        if (stockCode.equals(toStockCode)) {
            return;
        }
        for (LastlyPerformedCorporateAction guard : lastlyPerformedCorporateActionRepo.findByStockCode(stockCode)) {
            Optional<LastlyPerformedCorporateAction> onNewCode = lastlyPerformedCorporateActionRepo.findLastPerformedCA(guard.getEmail(),
                    toStockCode, guard.getAssetType(), guard.getActionType(), guard.getBrokerName());
            if (onNewCode.isEmpty()) {
                guard.setStockCode(toStockCode);
                lastlyPerformedCorporateActionRepo.save(guard);
                continue;
            }
            LastlyPerformedCorporateAction kept = onNewCode.get();
            if (guard.getActionDate().isAfter(kept.getActionDate())) {
                kept.setActionDate(guard.getActionDate());
                lastlyPerformedCorporateActionRepo.save(kept);
            }
            lastlyPerformedCorporateActionRepo.delete(guard);
        }
    }

    public void processBonusShares(String email, CorporateActionEntity corporateAction, BrokerName brokerName) {

        String stockCode = corporateAction.getStockCode();
        LocalDate recordDate = corporateAction.getRecordDate();
        if (corporateAction.getAllotmentDate() == null) {
            throw new IllegalArgumentException("The bonus on " + stockCode + " (record date " + recordDate + ") has no"
                    + " allotment date; a bonus share's holding period runs from its allotment (Income-tax Act, 1961"
                    + " Explanation 1(i)(f) to s.2(42A); Income-tax Act, 2025 s.2(101)(c)(C)(IV)) — add it before"
                    + " performing");
        }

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
            updateLastlyPerformedCorporateAction(email, stockCode, corporateAction.getAssetType(), corporateAction.getType(), corporateAction.getExDate(), entry.getKey());
        }

    }

    /**
     * Allots a bonus to each account holder at the broker from their own lots, as a depository credits each demat
     * account: one holder's entitlement is never another's (W-312).
     */
    public void processBonusShares(String email, CorporateActionEntity corporateAction, BrokerName brokerName, List<AssetEntity> stockEntities) {
        Map<Holder, List<AssetEntity>> lotsByHolder = TCollectionUtil.groupingBy(stockEntities, Holder::of);
        for (Map.Entry<Holder, List<AssetEntity>> holderLots : lotsByHolder.entrySet()) {
            allotBonus(email, corporateAction, brokerName, holderLots.getKey(), new ArrayList<>(holderLots.getValue()));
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
                            List<AssetEntity> stockEntities) {
        String stockCode = corporateAction.getStockCode();

        int totalShares = TCollectionUtil.map(stockEntities, assetEntity -> assetEntity.getQuantity().intValue()).stream().reduce(0, Integer::sum);
        String[] splitRatio = corporateAction.getRatio().split(":");
        int numerator = Integer.parseInt(splitRatio[0]);
        int denominator = Integer.parseInt(splitRatio[1]);
        int bonusSharesCount = totalShares * numerator / denominator;

        // An allotment carries the ISIN in force on its day, not the copied lot's (W-522 C2a): a bonus can land on a new ISIN's first day
        String bonusIsin = instrumentAliasService.tradedIsin(stockCode, corporateAction.getAllotmentDate(), Optional.empty());
        List<String> newTransactionIds = processBonusSharesTxns(email, bonusSharesCount, corporateAction, brokerName, holder, bonusIsin);
        if (newTransactionIds.size() != 1) {
            log.warn("Bonus shares txns: {} added for symbol: {} in Broker: {} with multiple transactions", newTransactionIds, stockCode, brokerName);
            throw new IllegalArgumentException("Multiple transactions added for bonus shares: " + newTransactionIds);
        }

        // Portfolio stock
        AssetEntity firstAsset = stockEntities.getFirst();
        AssetEntity bonusSharesEntity = TJsonMapper.copy(firstAsset, AssetEntity.class);
        bonusSharesEntity.setId(null);
        bonusSharesEntity.setQuantity((double) bonusSharesCount);
        bonusSharesEntity.setPrice(0);
        bonusSharesEntity.setTransactionDate(corporateAction.getAllotmentDate());
        bonusSharesEntity.setOrderTimeQuantities(List.of());
        bonusSharesEntity.setCorporateActionType(CorporateActionType.BONUS);
        bonusSharesEntity.setIsin(bonusIsin);
        bonusSharesEntity.setBuyTransactionIds(newTransactionIds);
        asAllotment(bonusSharesEntity);
        stockEntities.add(bonusSharesEntity);

        for (AssetEntity assetEntity : stockEntities) {

            CorporateActionEntity action = TJsonMapper.copy(corporateAction, CorporateActionEntity.class);
            assetEntity.getCorporateActions().add(action);
        }
        portfolioService.saveCorporateActionProcessedStocks(stockEntities);

        log.info("Bonus shares: {} added for symbol: {} in Broker: {}", newTransactionIds.getFirst(), stockCode, brokerName);
    }

    /**
     * A bonus lot copied from a held lot keeps only what an allotment is: it cost nothing, was never sold from, and has
     * been through this bonus alone (W-291, D-589). Copied charges were charged again on every sale of bonus shares.
     */
    private static void asAllotment(AssetEntity bonusLot) {
        bonusLot.setBrokerCharges(0);
        bonusLot.setMiscCharges(0);
        bonusLot.setAllocatedBuyCharges(0);
        bonusLot.setAllocatedBuyMiscCharges(0);
        bonusLot.setSellTransactionIds(new ArrayList<>());
        bonusLot.setCorporateActions(new ArrayList<>());
    }

    private List<String> processBonusSharesTxns(String email, int bonusSharesCount, CorporateActionEntity corporateAction, BrokerName brokerName,
                                                Holder holder, String bonusIsin) {

        String stockCode = corporateAction.getStockCode();
        LocalDate recordDate = corporateAction.getRecordDate();

        // Transaction update
        List<TransactionEntity> transactionEntities = TCollectionUtil.filter(
                transactionService.testTransactionsForCorporateActions(email, stockCode, brokerName, recordDate), holder::holds);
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

    private void updateLastlyPerformedCorporateAction(String email, String stockCode, AssetType assetType, CorporateActionType actionType, LocalDate exDate, BrokerName brokerName) {

        Optional<LastlyPerformedCorporateAction> lpcaOptional = lastlyPerformedCorporateActionRepo
                .findLastPerformedCA(email, stockCode, assetType, actionType, brokerName);
        LastlyPerformedCorporateAction lastlyPerformedCorporateAction = lpcaOptional.orElse(LastlyPerformedCorporateAction.builder()
                .email(email).stockCode(stockCode).assetType(assetType).actionType(actionType).brokerName(brokerName).actionDate(exDate).build());

        lastlyPerformedCorporateAction.setActionDate(exDate);
        lastlyPerformedCorporateActionRepo.save(lastlyPerformedCorporateAction);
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
            updateLastlyPerformedCorporateAction(email, stockCode, corporateAction.getAssetType(), corporateAction.getType(), corporateAction.getExDate(), entry.getKey());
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
            updateLastlyPerformedCorporateAction(email, stockCode, corporateAction.getAssetType(), corporateAction.getType(), corporateAction.getExDate(), entry.getKey());
        }
    }

    private void applySplit(CorporateActionEntity corporateAction, SplitRatio ratio, List<AssetEntity> lots) {
        splitLots(corporateAction, ratio, lots);
        portfolioService.saveCorporateActionProcessedStocks(lots);
    }

    /**
     * A split's effect on lots, nothing saved (W-283a2, D-582).
     */
    private static void splitLots(CorporateActionEntity corporateAction, SplitRatio ratio, List<AssetEntity> lots) {
        for (AssetEntity lot : lots) {
            lot.setQuantity(ratio.quantityAfter(lot.getQuantity()));
            lot.setPrice(ratio.priceAfter(lot.getPrice()));
            lot.getCorporateActions().add(TJsonMapper.copy(corporateAction, CorporateActionEntity.class));
        }
    }

    private void processDemergerOfShares(CorporateActionEntity corporateAction, BrokerName brokerName, List<AssetEntity> stockEntities) {
        portfolioService.saveCorporateActionProcessedStocks(demergeLots(corporateAction, stockEntities));
        log.info("Demerger of shares added for symbol: {} in Broker: {}", corporateAction.getStockCode(), brokerName);
    }

    /**
     * A demerger's effect on lots, nothing saved: each lot repriced and renamed to the main stock, and a new lot per
     * demerged stock; returns them all (W-283a2, D-582).
     *
     * @throws IllegalArgumentException if the demerger names other than one demerged stock
     */
    private List<AssetEntity> demergeLots(CorporateActionEntity corporateAction, List<AssetEntity> stockEntities) {
        var demergerDetail = corporateAction.getDemergerDetail();
        // new:held, as the market writes it (W-313): "1:10" allots one new share for every ten held
        String[] demergerRatio = demergerDetail.getDemergerRatio().split(":");
        int newShares = Integer.parseInt(demergerRatio[0]);
        int heldShares = Integer.parseInt(demergerRatio[1]);

        String[] demergerPriceRatio = demergerDetail.getDemergerPriceRatio().split(":");
        double mainStockPriceRatio = Double.parseDouble(demergerPriceRatio[0]);
        double secondaryStockPriceRatio = Double.parseDouble(demergerPriceRatio[1]);

        if (demergerDetail.getDemergerStocks().size() != 1) {
            throw new IllegalArgumentException("A demerger names exactly one demerged stock; this one names "
                    + demergerDetail.getDemergerStocks().size());
        }

        var newDemergerStock = demergerDetail.getDemergerStocks().getFirst();
        var demergedStockContext = new DemergedStockContext(newDemergerStock.getStockCode(), newDemergerStock.getStockName(), secondaryStockPriceRatio, newShares, heldShares);

        // Whole shares per holder, as a depository credits them and as a bonus does (W-475, W-312):
        // within each holder's lots in FIFO order, each lot takes the running-total floor minus what was already allotted.
        Map<Holder, List<AssetEntity>> lotsByHolder = new LinkedHashMap<>();
        for (AssetEntity lot : stockEntities) {
            lotsByHolder.computeIfAbsent(Holder.of(lot), ignored -> new ArrayList<>()).add(lot);
        }

        List<AssetEntity> finalDemergedStocks = new ArrayList<>();
        for (List<AssetEntity> holderLots : lotsByHolder.values()) {
            holderLots.sort(Comparator.comparing(AssetEntity::getTransactionDate, Comparator.nullsFirst(Comparator.naturalOrder()))
                    .thenComparing(AssetEntity::getId, Comparator.nullsFirst(Comparator.naturalOrder())));
            double cumulativeHeld = 0.0;
            long allottedSoFar = 0L;
            for (AssetEntity assetEntity : holderLots) {
                cumulativeHeld += assetEntity.getQuantity();
                long upToHere = (long) Math.floor(cumulativeHeld * newShares / heldShares);
                long lotAllotted = upToHere - allottedSoFar;
                allottedSoFar = upToHere;

                if (lotAllotted > 0) {
                    finalDemergedStocks.add(allotDemerged(demergedStockContext, assetEntity, lotAllotted, secondaryStockPriceRatio,
                            corporateAction));
                }

                assetEntity.setPrice(assetEntity.getPrice() * (mainStockPriceRatio / 100));
                assetEntity.setStockCode(demergerDetail.getMainStockCode());
                assetEntity.setStockName(demergerDetail.getMainStockName());
                assetEntity.getCorporateActions().add(TJsonMapper.copy(corporateAction, CorporateActionEntity.class));
                finalDemergedStocks.add(assetEntity);
            }
        }
        return finalDemergedStocks;
    }

    /** One lot's allotment of the demerged company: its new lot, and the allotment transaction saved and linked to it. */
    private AssetEntity allotDemerged(DemergedStockContext demergedStockContext, AssetEntity parentLot, long allotted,
                                      double secondaryStockPriceRatio, CorporateActionEntity corporateAction) {
        AssetEntity child = asNewEntity(demergedStockContext, parentLot, (double) allotted);
        portfolioService.splitBuyChargesForDemerger(parentLot, child, secondaryStockPriceRatio);
        child.getCorporateActions().add(TJsonMapper.copy(corporateAction, CorporateActionEntity.class));
        TransactionEntity allotmentTxn = demergerAllotmentTransaction(child, corporateAction);
        // The new company's own ISIN on the allotment day, never the parent's (W-522 C2a)
        String allottedIsin = instrumentAliasService.tradedIsin(child.getStockCode(), allotmentTxn.getTransactionDate(), Optional.empty());
        child.setIsin(allottedIsin);
        allotmentTxn.setIsin(allottedIsin);
        List<String> savedIds = transactionService.saveCorporateActionProcessedTransactions(List.of(allotmentTxn));
        child.setBuyTransactionIds(new ArrayList<>(savedIds));
        return child;
    }

    private static AssetEntity asNewEntity(DemergedStockContext demergerContext, AssetEntity entity, double allottedQuantity) {
        var newEntity = new AssetEntity();
        newEntity.setEmail(entity.getEmail());
        newEntity.setExchangeName(entity.getExchangeName());
        newEntity.setBrokerName(entity.getBrokerName());
        newEntity.setAssetType(entity.getAssetType());
        newEntity.setTransactionDate(entity.getTransactionDate());
        newEntity.setOrderTimeQuantities(entity.getOrderTimeQuantities());
        newEntity.setAccountHolderId(entity.getAccountHolderId());
        newEntity.setTransactionType(TransactionType.BUY);

        newEntity.setStockCode(demergerContext.stockCode());
        newEntity.setStockName(demergerContext.stockName());
        newEntity.setQuantity(allottedQuantity);
        newEntity.setPrice(entity.getPrice() * demergerContext.pricePercentage() / 100
                * demergerContext.heldShares() / demergerContext.newShares());
        newEntity.setCorporateActionType(CorporateActionType.DEMERGER);
        return newEntity;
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
        updateLastlyPerformedCorporateAction(email, stockCode, corporateAction.getAssetType(), corporateAction.getType(), corporateAction.getExDate(), brokerName);
    }
}
