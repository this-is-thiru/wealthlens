package com.thiru.wealthlens.corporate.service;

import com.thiru.wealthlens.corporate.dto.SplitRatio;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import java.util.ArrayList;
import java.util.List;

/**
 * What a split or a bonus does to lots, saving nothing. One implementation for the live path ({@link CorporateActionService}) and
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
}
