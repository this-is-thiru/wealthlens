package com.thiru.wealthlens.portfolio.service.intake;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Orders one broker import's rows by execution time, keeping each sale inside a stored buyback window ahead of its equal
 * opposite buy from the same file (W-583), so the sale pends {@code INSIDE_TENDER_WINDOW} and the buy joins its group.
 */
@Component
@RequiredArgsConstructor
public class TenderPairOrder {

    private final CorporateActionRepository corporateActionRepository;

    public List<Integer> order(List<AssetRequest> requests) {
        List<Integer> base = executionOrder(requests);
        Map<Integer, Integer> sellForBuy = pairs(requests, base);
        return withSalesBeforeBuys(base, sellForBuy);
    }

    private static List<Integer> executionOrder(List<AssetRequest> requests) {
        List<Integer> base = new ArrayList<>();
        for (int index = 0; index < requests.size(); index++) {
            base.add(index);
        }
        base.sort(Comparator.comparing(index -> requests.get(index).getOrderExecutionDateTime()));
        return base;
    }

    /** Matches each sale inside a buyback window, in execution order, with its first unpaired matching buy in execution order. */
    private Map<Integer, Integer> pairs(List<AssetRequest> requests, List<Integer> base) {
        Map<String, List<CorporateActionEntity>> tendersByStock = new HashMap<>();
        Map<Integer, Integer> position = new HashMap<>();
        for (int at = 0; at < base.size(); at++) {
            position.put(base.get(at), at);
        }
        boolean[] pairedBuy = new boolean[requests.size()];
        Map<Integer, Integer> sellForBuy = new HashMap<>();
        for (int sellIndex : base) {
            AssetRequest sell = requests.get(sellIndex);
            if (!insideTenderWindow(sell, tendersByStock)) {
                continue;
            }
            for (int buyIndex : base) {
                if (pairedBuy[buyIndex] || !matches(sell, requests.get(buyIndex))) {
                    continue;
                }
                pairedBuy[buyIndex] = true;
                if (position.get(buyIndex) < position.get(sellIndex)) {
                    sellForBuy.put(buyIndex, sellIndex);
                }
                break;
            }
        }
        return sellForBuy;
    }

    private boolean insideTenderWindow(AssetRequest sell, Map<String, List<CorporateActionEntity>> tendersByStock) {
        if (sell.getTransactionType() != TransactionType.SELL || sell.getTransactionDate() == null
                || sell.getStockCode() == null) {
            return false;
        }
        List<CorporateActionEntity> actions = tendersByStock.computeIfAbsent(sell.getStockCode(),
                stockCode -> corporateActionRepository.findByStockCodeAndTypeIn(stockCode, CorporateActionType.TENDER_ACTIONS));
        return actions.stream().anyMatch(action -> InsideTenderWindow.windowCovers(action, sell.getTransactionDate()));
    }

    private static boolean matches(AssetRequest sell, AssetRequest buy) {
        return buy.getTransactionType() == TransactionType.BUY
                && Objects.equals(sell.getStockCode(), buy.getStockCode())
                && sell.getBrokerName() == buy.getBrokerName()
                && Objects.equals(sell.getAccountHolderId(), buy.getAccountHolderId())
                && Objects.equals(sell.getTransactionDate(), buy.getTransactionDate())
                && sell.getQuantity() != null && buy.getQuantity() != null
                && sell.getPrice() != null && buy.getPrice() != null
                && DoubleUtil.equal(sell.getQuantity(), buy.getQuantity())
                && DoubleUtil.equal(sell.getPrice(), buy.getPrice());
    }

    private static List<Integer> withSalesBeforeBuys(List<Integer> base, Map<Integer, Integer> sellForBuy) {
        Set<Integer> scheduledSells = new HashSet<>(sellForBuy.values());
        List<Integer> ordered = new ArrayList<>();
        for (int index : base) {
            Integer sellIndex = sellForBuy.get(index);
            if (sellIndex != null) {
                ordered.add(sellIndex);
                ordered.add(index);
            } else if (!scheduledSells.contains(index)) {
                ordered.add(index);
            }
        }
        return ordered;
    }
}
