package com.thiru.wealthlens.corporate.service;

import com.thiru.wealthlens.corporate.dto.SplitRatio;
import com.thiru.wealthlens.corporate.dto.context.DemergedStockContext;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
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
 * What a split, a bonus or a demerger does to lots, saving nothing. One implementation for the live path ({@link CorporateActionService}) and
 * a holding's replay ({@code HoldingReplay}, W-540d1b1), so a replayed action cannot drift from the one that was performed.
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
        return bonusSharesEntity;
    }

    /** How a demerger splits a parent lot's remaining buy charges into its child: from the stores live, from the history in a replay. */
    @FunctionalInterface
    public interface ChargeSplit {

        void split(AssetEntity parent, AssetEntity child, double demergedPricePercentage);
    }

    /** A demerger child and the parent lot whose holding earned it (W-540e2b D1): the parent's {@code getId()} is the link target. */
    public record DemergedLot(String sourceLotId, AssetEntity lot) {
    }

    /**
     * A demerger's effect on lots, nothing saved: each lot repriced and renamed to the main stock, and a new lot of the demerged stock
     * for each lot allotted any share; returns each new lot with the parent lot it came from, in allotment order (W-283a2, D-582;
     * W-540d1b2, W-540e2b). The caller records each new lot's allotment.
     *
     * @throws IllegalArgumentException if the demerger names other than one demerged stock
     */
    public static List<DemergedLot> demerge(CorporateActionEntity corporateAction, List<AssetEntity> stockEntities, ChargeSplit chargeSplit) {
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

        List<DemergedLot> children = new ArrayList<>();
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
                    AssetEntity child = asNewEntity(demergedStockContext, assetEntity, (double) lotAllotted);
                    chargeSplit.split(assetEntity, child, secondaryStockPriceRatio);
                    child.getCorporateActions().add(TJsonMapper.copy(corporateAction, CorporateActionEntity.class));
                    children.add(new DemergedLot(stableId(assetEntity), child));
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
     * A lot's stable identity across rebuilds, as the replay names it: its first buy transaction, or its own id when it has none
     * (W-540e2a). A stored lot's own id is a fresh UUID, so the buy transaction is the id both the live path and the replay agree on.
     */
    private static String stableId(AssetEntity lot) {
        return lot.getBuyTransactionIds() == null || lot.getBuyTransactionIds().isEmpty() ? lot.getId()
                : lot.getBuyTransactionIds().getFirst();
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
}
