package com.thiru.wealthlens.corporate.service;

import com.thiru.wealthlens.corporate.dto.SplitRatio;
import com.thiru.wealthlens.corporate.dto.context.DemergedStockContext;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a split, a bonus, a demerger or a conversion does to lots, saving nothing. One implementation for the live path
 * ({@link CorporateActionService}) and a holding's replay ({@code HoldingReplay}, W-540d1b1), so a replayed action cannot drift
 * from the one that was performed.
 */
public final class CorporateActionEffects {

    private CorporateActionEffects() {
    }

    /** A split's effect on lots, nothing saved (W-283a2, D-582). */
    public static void split(CorporateActionEntity corporateAction, SplitRatio ratio, List<AssetEntity> lots) {
        for (AssetEntity lot : lots) {
            lot.setQuantity(ratio.quantityAfter(lot.getQuantity()));
            lot.setPrice(ratio.priceAfter(lot.getPrice()));
            lot.getCorporateActions().add(TJsonMapper.copy(corporateAction, CorporateActionEntity.class));
        }
    }

    /**
     * The bonus shares one holder's lots earn: each lot counted in whole shares, then new shares for every held, in whole shares,
     * as the ratio reads (new:held).
     */
    public static int bonusQuantity(CorporateActionEntity corporateAction, List<AssetEntity> lots) {
        int totalShares = TCollectionUtil.map(lots, assetEntity -> assetEntity.getQuantity().intValue()).stream().reduce(0, Integer::sum);
        String[] splitRatio = corporateAction.getRatio().split(":");
        int numerator = Integer.parseInt(splitRatio[0]);
        int denominator = Integer.parseInt(splitRatio[1]);
        return totalShares * numerator / denominator;
    }

    /**
     * The bonus lot: a copy of the holder's first lot that keeps only what an allotment is. It cost nothing, was never sold from,
     * and has been through this bonus alone (W-291, D-589); copied charges were charged again on every sale of bonus shares.
     */
    public static AssetEntity bonusLot(AssetEntity firstLot, CorporateActionEntity corporateAction, int quantity, String isin,
                                       List<String> allotmentTransactionIds) {
        AssetEntity bonusSharesEntity = TJsonMapper.copy(firstLot, AssetEntity.class);
        bonusSharesEntity.setId(null);
        bonusSharesEntity.setQuantity((double) quantity);
        bonusSharesEntity.setPrice(0);
        bonusSharesEntity.setTransactionDate(corporateAction.getAllotmentDate());
        bonusSharesEntity.setOrderTimeQuantities(List.of());
        bonusSharesEntity.setCorporateActionType(CorporateActionType.BONUS);
        bonusSharesEntity.setIsin(isin);
        bonusSharesEntity.setBuyTransactionIds(allotmentTransactionIds);
        bonusSharesEntity.setBrokerCharges(0);
        bonusSharesEntity.setMiscCharges(0);
        bonusSharesEntity.setAllocatedBuyCharges(0);
        bonusSharesEntity.setAllocatedBuyMiscCharges(0);
        bonusSharesEntity.setSellTransactionIds(new ArrayList<>());
        bonusSharesEntity.setCorporateActions(new ArrayList<>());
        bonusSharesEntity.setCostEvidence(CostEvidence.COMPLETE);
        bonusSharesEntity.setAcquisitionDateBound(AcquisitionDateBound.EXACT);
        return bonusSharesEntity;
    }

    /** How a demerger or conversion moves a share of a source lot's remaining buy charges to a new lot: from the stores live, from the history in a replay. */
    @FunctionalInterface
    public interface ChargeSplit {

        void split(AssetEntity source, AssetEntity target, double sharePercent);
    }

    /** A converted lot and the source lot whose holding earned it (W-540e2b D1, W-540i1): the source's first buy names the link. */
    public record ConvertedLot(String sourceLotId, AssetEntity lot) {
    }

    /**
     * A demerger's effect on lots, nothing saved: each lot repriced and renamed to the main stock, and a new lot of the demerged stock
     * for each lot allotted any share; returns each new lot with the parent lot it came from, in allotment order (W-283a2, D-582;
     * W-540d1b2, W-540e2b). A new share made up of several lots' part-shares carries each part's cost, so only a last part-share
     * that completes no share leaves its cost out (W-540q4). The caller records each new lot's allotment.
     *
     * @throws IllegalArgumentException if the demerger names other than one demerged stock
     */
    public static List<ConvertedLot> demerge(CorporateActionEntity corporateAction, List<AssetEntity> stockEntities, ChargeSplit chargeSplit) {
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
        Map<String, List<AssetEntity>> lotsByHolder = new LinkedHashMap<>();
        for (AssetEntity lot : stockEntities) {
            lotsByHolder.computeIfAbsent(lot.getAccountHolderId(), ignored -> new ArrayList<>()).add(lot);
        }

        List<ConvertedLot> children = new ArrayList<>();
        for (List<AssetEntity> holderLots : lotsByHolder.values()) {
            holderLots.sort(Comparator.comparing(AssetEntity::getTransactionDate, Comparator.nullsFirst(Comparator.naturalOrder()))
                    .thenComparing(AssetEntity::getId, Comparator.nullsFirst(Comparator.naturalOrder())));
            double cumulativeHeld = 0.0;
            long allottedSoFar = 0L;
            double costAwaitingAShare = 0.0;
            for (AssetEntity assetEntity : holderLots) {
                cumulativeHeld += assetEntity.getQuantity();
                double entitledSoFar = cumulativeHeld * newShares / heldShares;
                long upToHere = (long) Math.floor(entitledSoFar);
                long lotAllotted = upToHere - allottedSoFar;
                allottedSoFar = upToHere;
                double costPerNewShare = demergedStockContext.costPerNewShare(assetEntity.getPrice());
                costAwaitingAShare += assetEntity.getQuantity() * newShares / heldShares * costPerNewShare;

                if (lotAllotted > 0) {
                    double costOfPartShareLeft = (entitledSoFar - upToHere) * costPerNewShare;
                    AssetEntity child = asNewEntity(demergedStockContext, assetEntity, (double) lotAllotted,
                            (costAwaitingAShare - costOfPartShareLeft) / lotAllotted);
                    costAwaitingAShare = costOfPartShareLeft;
                    chargeSplit.split(assetEntity, child, secondaryStockPriceRatio);
                    child.getCorporateActions().add(TJsonMapper.copy(corporateAction, CorporateActionEntity.class));
                    children.add(new ConvertedLot(stableId(assetEntity), child));
                }

                assetEntity.setPrice(assetEntity.getPrice() * (mainStockPriceRatio / 100));
                assetEntity.setStockCode(demergerDetail.getMainStockCode());
                assetEntity.setStockName(demergerDetail.getMainStockName());
                assetEntity.getCorporateActions().add(TJsonMapper.copy(corporateAction, CorporateActionEntity.class));
            }
        }
        return children;
    }

    /**
     * A conversion's effect on lots, nothing saved (W-540i1): the entitled source lots of the action's stock are closed and target
     * lots are made, each carrying the source's acquisition date, cost and charges, and named by the source lot's first buy
     * transaction so the parent link survives a rebuild. A merger or a consolidation scales the quantity by the leg's ratio
     * {@code new:old} (whole units for an equity); a scheme merger allows fractional units; a segregated portfolio splits the lot
     * across its two legs by their cost shares, 100 % in all. Returns each new lot with the source lot it came from.
     *
     * @throws IllegalArgumentException if the action is not a conversion or names no target leg
     */
    public static List<ConvertedLot> convert(CorporateActionEntity action, List<AssetEntity> lots,
                                             List<CorporateActionLegEntity> legs, ChargeSplit chargeSplit) {
        return switch (action.getType()) {
            case MERGER, CONSOLIDATION_WITH_CASH -> convertAtRatio(action, lots, singleInstrumentLeg(legs), true, chargeSplit);
            case SCHEME_MERGER -> convertAtRatio(action, lots, singleInstrumentLeg(legs), false, chargeSplit);
            case SEGREGATED_PORTFOLIO -> splitAcrossLegs(action, lots, legs, chargeSplit);
            case RIGHTS_ENTITLEMENT -> rightsEntitlements(action, lots, singleInstrumentLeg(legs));
            case PARTLY_PAID_CALL -> call(action, lots, legs, chargeSplit);
            default -> throw new IllegalArgumentException("A " + action.getType() + " is not a conversion");
        };
    }

    private static List<ConvertedLot> rightsEntitlements(CorporateActionEntity action, List<AssetEntity> lots,
                                                        CorporateActionLegEntity leg) {
        SplitRatio ratio = SplitRatio.parse(leg.getRatio());
        List<ConvertedLot> result = new ArrayList<>();
        double cumulative = 0;
        double previous = 0;
        for (AssetEntity source : lots) {
            cumulative += source.getQuantity();
            double total = Math.floor(ratio.quantityAfter(cumulative));
            double quantity = total - previous;
            previous = total;
            if (quantity > 0) {
                AssetEntity credit = convertedLot(action, source, leg, quantity, 0, 0, 0);
                credit.setTransactionDate(action.getExDate());
                credit.setCostEvidence(CostEvidence.COMPLETE);
                credit.setAcquisitionDateBound(AcquisitionDateBound.EXACT);
                result.add(new ConvertedLot(stableId(source), credit));
            }
            source.getCorporateActions().add(TJsonMapper.copy(action, CorporateActionEntity.class));
        }
        return result;
    }

    private static List<ConvertedLot> call(CorporateActionEntity action, List<AssetEntity> lots,
                                           List<CorporateActionLegEntity> legs, ChargeSplit chargeSplit) {
        double amount = legs.stream().filter(leg -> leg.getKind() == CorporateActionLegKind.CALL)
                .findFirst().orElseThrow().getCallAmount().doubleValue();
        boolean converts = legs.stream().anyMatch(leg -> leg.getKind() == CorporateActionLegKind.TO_INSTRUMENT);
        for (AssetEntity lot : lots) {
            lot.setPrice(lot.getPrice() + amount);
            if (!converts) {
                lot.getCorporateActions().add(TJsonMapper.copy(action, CorporateActionEntity.class));
            }
        }
        return converts ? convertAtRatio(action, lots, singleInstrumentLeg(legs), true, chargeSplit) : List.of();
    }

    public static void lapse(CorporateActionEntity action, List<AssetEntity> lots) {
        lots.forEach(lot -> closeSource(action, lot));
    }

    public static void record(CorporateActionEntity action, List<AssetEntity> lots) {
        lots.forEach(lot -> lot.getCorporateActions().add(TJsonMapper.copy(action, CorporateActionEntity.class)));
    }

    private static List<ConvertedLot> convertAtRatio(CorporateActionEntity action, List<AssetEntity> lots,
                                                     CorporateActionLegEntity leg, boolean wholeUnits, ChargeSplit chargeSplit) {
        SplitRatio ratio = SplitRatio.parse(leg.getRatio());
        List<ConvertedLot> converted = new ArrayList<>();
        List<AssetEntity> awaitingAllotment = new ArrayList<>();
        double cumulative = 0;
        double allottedSoFar = 0;
        for (AssetEntity source : lots) {
            String sourceLotId = stableId(source);
            double targetQuantity;
            if (wholeUnits) {
                cumulative += source.getQuantity();
                double upToHere = Math.floor(ratio.quantityAfter(cumulative));
                targetQuantity = upToHere - allottedSoFar;
                allottedSoFar = upToHere;
            } else {
                targetQuantity = ratio.quantityAfter(source.getQuantity());
            }
            if (targetQuantity > 0) {
                AssetEntity target = convertedLot(action, source, leg, targetQuantity,
                        ratio.priceAfter(source.getPrice()), 0, 0);
                chargeSplit.split(source, target, 100.0);
                awaitingAllotment.forEach(previous -> chargeSplit.split(previous, target, 100.0));
                awaitingAllotment.clear();
                converted.add(new ConvertedLot(sourceLotId, target));
            } else if (wholeUnits) {
                awaitingAllotment.add(source);
            }
            closeSource(action, source);
        }
        return converted;
    }

    private static List<ConvertedLot> splitAcrossLegs(CorporateActionEntity action, List<AssetEntity> lots,
                                                      List<CorporateActionLegEntity> legs, ChargeSplit chargeSplit) {
        List<ConvertedLot> converted = new ArrayList<>();
        for (AssetEntity source : lots) {
            String sourceLotId = stableId(source);
            for (CorporateActionLegEntity leg : legs) {
                SplitRatio ratio = SplitRatio.parse(leg.getRatio());
                double sharePercent = leg.getCostSharePercent().doubleValue();
                double share = sharePercent / 100;
                AssetEntity target = convertedLot(action, source, leg, ratio.quantityAfter(source.getQuantity()),
                        ratio.priceAfter(source.getPrice()) * share, 0, 0);
                chargeSplit.split(source, target, sharePercent);
                converted.add(new ConvertedLot(sourceLotId, target));
            }
            closeSource(action, source);
        }
        return converted;
    }

    /** The source lot is spent by the conversion: it holds nothing after and carries the action as its fact. */
    private static void closeSource(CorporateActionEntity action, AssetEntity source) {
        source.setQuantity(0.0);
        source.getCorporateActions().add(TJsonMapper.copy(action, CorporateActionEntity.class));
    }

    private static CorporateActionLegEntity singleInstrumentLeg(List<CorporateActionLegEntity> legs) {
        return legs.stream().filter(leg -> leg.getKind() == CorporateActionLegKind.TO_INSTRUMENT).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("A conversion requires a TO_INSTRUMENT leg naming its target"));
    }

    private static AssetEntity convertedLot(CorporateActionEntity action, AssetEntity source, CorporateActionLegEntity leg,
                                            double quantity, double price, double brokerCharges, double miscCharges) {
        AssetEntity lot = new AssetEntity();
        lot.setEmail(source.getEmail());
        lot.setExchangeName(source.getExchangeName());
        lot.setBrokerName(source.getBrokerName());
        lot.setAssetType(source.getAssetType());
        lot.setSegment(source.getSegment());
        lot.setTransactionDate(source.getTransactionDate());
        lot.setOrderTimeQuantities(source.getOrderTimeQuantities());
        lot.setAccountHolderId(source.getAccountHolderId());
        lot.setTransactionType(TransactionType.BUY);
        lot.setStockCode(leg.getTargetStockCode());
        lot.setStockName(leg.getTargetStockName() != null ? leg.getTargetStockName() : source.getStockName());
        lot.setIsin(leg.getTargetIsin());
        lot.setQuantity(quantity);
        lot.setPrice(price);
        lot.setBrokerCharges(brokerCharges);
        lot.setMiscCharges(miscCharges);
        lot.setCorporateActionType(action.getType());
        lot.setCostEvidence(source.getCostEvidence() != null ? source.getCostEvidence() : CostEvidence.COMPLETE);
        lot.setAcquisitionDateBound(source.getAcquisitionDateBound() != null
                ? source.getAcquisitionDateBound() : AcquisitionDateBound.EXACT);
        return lot;
    }

    /**
     * A lot's stable identity across rebuilds, as the replay names it: its first buy transaction, or its own id when it has none
     * (W-540e2a). A stored lot's own id is a fresh UUID, so the buy transaction is the id both the live path and the replay agree on.
     */
    private static String stableId(AssetEntity lot) {
        return lot.getBuyTransactionIds() == null || lot.getBuyTransactionIds().isEmpty() ? lot.getId()
                : lot.getBuyTransactionIds().getFirst();
    }

    private static AssetEntity asNewEntity(DemergedStockContext demergerContext, AssetEntity entity, double allottedQuantity,
                                           double price) {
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
        newEntity.setPrice(price);
        newEntity.setCorporateActionType(CorporateActionType.DEMERGER);
        newEntity.setCostEvidence(entity.getCostEvidence() != null ? entity.getCostEvidence() : CostEvidence.COMPLETE);
        newEntity.setAcquisitionDateBound(entity.getAcquisitionDateBound() != null
                ? entity.getAcquisitionDateBound() : AcquisitionDateBound.EXACT);
        return newEntity;
    }
}
