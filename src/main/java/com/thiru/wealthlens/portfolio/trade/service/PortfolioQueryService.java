package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.dto.AssetResponse;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingAcquisition;
import com.thiru.wealthlens.portfolio.holding.dto.LotEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.dto.ProfitAndLossResponse;
import com.thiru.wealthlens.portfolio.profitloss.service.ChargeViewAssembler;
import com.thiru.wealthlens.portfolio.profitloss.service.ProfitAndLossService;
import com.thiru.wealthlens.portfolio.trade.dto.HoldingRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.dto.DateRangeFilter;
import com.thiru.wealthlens.shared.dto.FilterRefusal;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.time.TLocalDate;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The reads of a portfolio: holdings grouped per holding with their charges, a stock's lots, a date range, a search, the
 * rows an export writes, and a year's profit and loss. Split from {@link PortfolioService}, which keeps the trades, so
 * each changes for one reason (W-286, PS-9).
 */
@Log4j2
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class PortfolioQueryService {

    private final PortfolioRepository portfolioRepository;
    private final ProfitAndLossService profitAndLossService;
    private final HeldTradeService heldTradeService;
    private final HoldingLedger holdingLedger;
    private final InstrumentService instrumentService;
    private final ChargeViewAssembler chargeViewAssembler;
    private final AccountHolders accountHolders;
    private final Clock clock;

    public List<AssetResponse> getStockQuantity(UserMail userMail, String stockCode) {

        String email = userMail.getEmail();

        List<AssetEntity> stockEntities = portfolioRepository.findByEmailAndStockCodeOrderByTransactionDate(email, stockCode);

        if (stockEntities.isEmpty()) {
            throw HoldingRefusal.of(HoldingRefusal.Reason.STOCK_NOT_HELD, "Stock not found");
        }

        ChargeViewAssembler.ChargeLookup lookup = chargeViewAssembler.forLots(email, stockEntities);
        List<AssetResponse> responses = asResponses(stockEntities);
        for (int lot = 0; lot < stockEntities.size(); lot++) {
            responses.get(lot).setCharges(chargeViewAssembler.assetCharges(lookup, List.of(stockEntities.get(lot))));
        }
        return responses;
    }

    /** Each lot as an answer, its holder named from the register, the one place a holder's name is kept (W-502b). */
    public List<AssetResponse> asResponses(List<AssetEntity> lots) {
        Map<String, String> names = accountHolders.names(TCollectionUtil.map(lots, AssetEntity::getAccountHolderId));
        Map<String, HoldingAcquisition> acquisitions = holdingLedger.acquisitionsOf(buyIdsOf(lots));
        Map<String, InstrumentKind> kinds = kindsOf(lots);
        return TCollectionUtil.map(lots, lot -> {
            AssetResponse response = TJsonMapper.copy(lot, AssetResponse.class);
            response.setAccountHolder(names.get(lot.getAccountHolderId()));
            response.setAcquisitions(acquisitionsOf(List.of(lot), acquisitions));
            response.setMaturityDate(maturityOf(lot));
            response.setInstrumentKind(kinds.get(lot.getStockCode()));
            return response;
        });
    }

    public List<AssetResponse> getAllStocks(UserMail userMail) {

        List<AssetEntity> stockEntities = portfolioRepository.findByEmail(userMail.getEmail());
        List<AssetResponse> responseEntities = groupedWithCharges(userMail, stockEntities);

        log.info("Fetching portfolio stocks of {}", userMail.getEmail());
        return responseEntities;
    }

    /**
     * Groups lots into the rows this view presents, and hangs each row's charges off it.
     *
     * <p>The lookup is built once for every lot in the response, not once per row: the charge rows
     * and the realised rows are each one query, whatever the size of the portfolio.
     */
    private List<AssetResponse> groupedWithCharges(UserMail userMail, List<AssetEntity> assetEntities) {
        // A lot with nothing left is not held, and a group of only such lots would price at 0 / 0 (W-274, PS-11).
        List<AssetEntity> held = TCollectionUtil.filter(assetEntities, lot -> !PortfolioService.hasNothingLeft(lot));
        Map<Holding, List<AssetEntity>> assetMap = TCollectionUtil.groupingBy(held, Holding::of);
        ChargeViewAssembler.ChargeLookup lookup = chargeViewAssembler.forLots(userMail.getEmail(), held);
        Map<String, String> names = accountHolders.names(TCollectionUtil.map(held, AssetEntity::getAccountHolderId));
        Map<String, HoldingAcquisition> acquisitions = holdingLedger.acquisitionsOf(buyIdsOf(held));
        Map<HoldingKey, DatePeriod> tradedDays = holdingLedger.tradedDaysOf(userMail.getEmail(),
                held.stream().map(AssetEntity::getStockCode).filter(Objects::nonNull).collect(Collectors.toSet()));
        Map<String, InstrumentKind> kinds = kindsOf(held);
        return TCollectionUtil.map(assetMap.values(), lots -> {
            AssetResponse assetResponse = combineAllDetailsOfEntities(lots);
            assetResponse.setAccountHolder(names.get(lots.getFirst().getAccountHolderId()));
            assetResponse.setAcquisitions(acquisitionsOf(lots, acquisitions));
            assetResponse.setMaturityDate(maturityOf(lots.getFirst()));
            assetResponse.setInstrumentKind(kinds.get(lots.getFirst().getStockCode()));
            assetResponse.setCharges(chargeViewAssembler.assetCharges(lookup, lots));
            Optional.ofNullable(tradedDays.get(HoldingKey.of(lots.getFirst()))).ifPresent(days -> {
                assetResponse.setFirstTradedOn(days.from());
                assetResponse.setLastTradedOn(days.to());
            });
            return assetResponse;
        });
    }

    private Map<String, InstrumentKind> kindsOf(List<AssetEntity> lots) {
        return instrumentService.kindsOf(lots.stream().map(AssetEntity::getStockCode).filter(Objects::nonNull).collect(Collectors.toSet()));
    }

    /** The lot's own maturity, or the registered one for a gold bond allotted without it. */
    private LocalDate maturityOf(AssetEntity lot) {
        if (lot.getMaturityDate() != null || lot.getAssetType() != AssetType.GOLD_BOND) {
            return lot.getMaturityDate();
        }
        return instrumentService.maturityOnFile(lot.getStockCode()).orElse(null);
    }

    private static List<String> buyIdsOf(List<AssetEntity> lots) {
        return lots.stream().flatMap(lot -> lot.getBuyTransactionIds().stream()).distinct().toList();
    }

    private static List<HoldingAcquisition> acquisitionsOf(List<AssetEntity> lots, Map<String, HoldingAcquisition> byBuyId) {
        return buyIdsOf(lots).stream().filter(byBuyId::containsKey).map(byBuyId::get).distinct().toList();
    }

    public List<AssetResponse> getStocksWithDateRange(UserMail userMail, DateRangeFilter dateRange) {
        if (dateRange == null || dateRange.getStartDate() == null || dateRange.getEndDate() == null) {
            boolean startsNowhere = dateRange == null || dateRange.getStartDate() == null;
            throw FilterRefusal.inField(FilterRefusal.Reason.DAY_MISSING, startsNowhere ? "startDate" : "endDate", "A date range is required: dateRange with startDate and endDate");
        }
        LocalDate startDate = dateRange.getStartDate();
        LocalDate endDate = dateRange.getEndDate();

        String email = userMail.getEmail();
        List<AssetEntity> stockEntities = portfolioRepository.findByEmailAndTransactionDateBetween(email, startDate, endDate);

        List<AssetResponse> responseEntities = groupedWithCharges(userMail, stockEntities);

        log.info("Fetching stocks from portfolio between {} and {}", startDate, endDate);
        return responseEntities;
    }

    /**
     * A method that combines all details of stock entities to single entity based
     * on a given stock code.
     *
     * @param stockEntities a list of stock entities to search through
     * @return the response entity that matches the provided stock code
     */
    private static final Comparator<LotEvidenceKey> LOT_EVIDENCE_ORDER = Comparator
            .comparing(LotEvidenceKey::buyDate, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(LotEvidenceKey::costEvidence)
            .thenComparing(LotEvidenceKey::acquisitionDateBound);

    private AssetResponse combineAllDetailsOfEntities(List<AssetEntity> stockEntities) {
        AssetResponse assetResponse = TJsonMapper.copy(stockEntities.getFirst(), AssetResponse.class);

        double knownValue = 0;
        double knownQuantity = 0;
        double totalQuantity = 0;
        double brokerCharges = 0;
        double miscCharges = 0;
        Map<String, Double> transactionDatesMap = new HashMap<>();

        for (AssetEntity entity : stockEntities) {
            double price = entity.getPrice();
            double quantity = entity.getQuantity();
            CostEvidence evidence = Objects.requireNonNullElse(entity.getCostEvidence(), CostEvidence.COMPLETE);

            totalQuantity += quantity;
            if (evidence != CostEvidence.UNKNOWN_COST) {
                knownValue += (price * quantity);
                knownQuantity += quantity;
            }
            brokerCharges += entity.getBrokerCharges();
            miscCharges += entity.getMiscCharges();

            Double existingQuantity = transactionDatesMap.get(TLocalDate.convertToString(entity.getTransactionDate()));
            Double latestQuantity = entity.getQuantity();
            if (existingQuantity != null) {
                latestQuantity += existingQuantity;
            }
            transactionDatesMap.put(TLocalDate.convertToString(entity.getTransactionDate()), latestQuantity);
        }

        assetResponse.setQuantity(totalQuantity);
        assetResponse.setTotalQuantity(totalQuantity);
        if (knownQuantity > 0) {
            assetResponse.setTotalValue(knownValue);
            assetResponse.setPrice(knownValue / knownQuantity);
        } else {
            assetResponse.setTotalValue(null);
            assetResponse.setPrice(null);
        }
        assetResponse.setBrokerCharges(brokerCharges);
        assetResponse.setMiscCharges(miscCharges);
        Map<String, Double> transactionQuantities = transactionDatesMap.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (e1, _) -> e1, LinkedHashMap::new));
        assetResponse.setTransactionQuantities(transactionQuantities);
        LocalDate today = LocalDate.now(clock);
        Map<String, Long> daysHeld = new LinkedHashMap<>();
        transactionQuantities.keySet().forEach(date ->
                daysHeld.put(date, ChronoUnit.DAYS.between(TLocalDate.convertToDate(date), today)));
        assetResponse.setDaysHeld(daysHeld);
        assetResponse.setLotEvidence(lotEvidenceOf(stockEntities));
        assetResponse.setTransactionDate(null);
        return assetResponse;
    }

    private static List<LotEvidence> lotEvidenceOf(List<AssetEntity> stockEntities) {
        Map<LotEvidenceKey, Double> byKey = new TreeMap<>(LOT_EVIDENCE_ORDER);
        for (AssetEntity entity : stockEntities) {
            CostEvidence evidence = Objects.requireNonNullElse(entity.getCostEvidence(), CostEvidence.COMPLETE);
            AcquisitionDateBound bound = Objects.requireNonNullElse(entity.getAcquisitionDateBound(), AcquisitionDateBound.EXACT);
            byKey.merge(new LotEvidenceKey(entity.getTransactionDate(), evidence, bound), entity.getQuantity(), Double::sum);
        }
        return byKey.entrySet().stream()
                .map(entry -> new LotEvidence(entry.getKey().buyDate(), entry.getKey().costEvidence(),
                        entry.getKey().acquisitionDateBound(), entry.getValue()))
                .toList();
    }

    /**
     * One holder's year (W-505a): the holder named by id, or the login's own when none is named. Writable, since the own holder is
     * made on a login's first use.
     */
    @Transactional
    public ProfitAndLossResponse getProfitAndLoss(UserMail userMail, Optional<String> accountHolderId, String financialYear) {
        AccountHolderEntity holder = accountHolders.resolve(userMail.getEmail(), accountHolderId);
        ProfitAndLossResponse profitAndLoss = profitAndLossService.getProfitAndLoss(userMail, holder.getId(), financialYear);
        profitAndLoss.setAccountHolderId(holder.getId());
        profitAndLoss.setAccountHolder(holder.getName());
        profitAndLoss.setHeldTrades(heldTradeService.openCount(userMail));
        return profitAndLoss;
    }

    /** The year of every holder added into one (W-728); the route above answers one holder's, the login's own when none is named. */
    public ProfitAndLossResponse getEveryHoldersProfitAndLoss(UserMail userMail, String financialYear) {
        ProfitAndLossResponse profitAndLoss = profitAndLossService.getEveryHoldersProfitAndLoss(userMail, financialYear);
        profitAndLoss.setHeldTrades(heldTradeService.openCount(userMail));
        return profitAndLoss;
    }

    /** The financial years with figures, newest first: every holder's, or one holder's. */
    public List<String> getProfitAndLossYears(UserMail userMail, Optional<String> accountHolderId) {
        return profitAndLossService.financialYears(userMail, accountHolders.narrowedTo(userMail.getEmail(), accountHolderId));
    }

    /** How many trades are held for the owner's answer, and so missing from every holding read (W-440e3). */
    public long heldTrades(UserMail userMail) {
        return heldTradeService.openCount(userMail);
    }

    public List<AssetEntity> searchAssets(UserMail userMail, List<QueryFilter> queryFilters) {
        return portfolioRepository.findAll(filtersFor(userMail, queryFilters));
    }

    /** The holdings the filters keep, of the stocks {@code search} and {@code instrumentKind} name, where given (W-932). */
    public List<AssetResponse> getExportEntities(UserMail userMail, List<QueryFilter> queryFilters, Optional<String> search,
            Optional<InstrumentKind> instrumentKind) {
        List<AssetEntity> entities = portfolioRepository.findAll(
                filtersFor(userMail, queryFilters).and(new HoldingSearch(userMail, search, instrumentKind).matching()));
        return groupedWithCharges(userMail, entities);
    }

    private static Specification<AssetEntity> filtersFor(UserMail userMail, List<QueryFilter> queryFilters) {
        return QueryBuilder.build(userMail, AssetEntity.SEARCHABLE_FIELDS, queryFilters);
    }

    private record LotEvidenceKey(LocalDate buyDate, CostEvidence costEvidence, AcquisitionDateBound acquisitionDateBound) {
    }

    /**
     * What makes lots one holding in the views: the stock, the broker and whose it is. A record rather than a joined
     * string, so no two holdings can share a key (W-273, PS-14); a missing holder is one value of its own.
     */
    private record Holding(String stockCode, BrokerName brokerName, String accountHolderId) {

        private static Holding of(AssetEntity lot) {
            return new Holding(lot.getStockCode(), lot.getBrokerName(), lot.getAccountHolderId());
        }
    }

    public List<AssetResponse> getMutualFunds(UserMail userMail) {

        List<AssetEntity> mutualFunds = portfolioRepository.findByEmailAndAssetType(userMail.getEmail(), AssetType.MUTUAL_FUND);
        List<AssetResponse> responseEntities = groupedWithCharges(userMail, mutualFunds);

        log.info("Fetch holding Mutual Funds of {}", userMail.getEmail());
        return responseEntities;
    }
}
