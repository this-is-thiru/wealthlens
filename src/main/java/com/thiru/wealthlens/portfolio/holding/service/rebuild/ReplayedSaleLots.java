package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import com.thiru.wealthlens.portfolio.trade.dto.context.BuyContext;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** The lots a replayed sale takes, as the charge engine reads them: a scheme's free units rest on the sales before it (W-303b). */
public final class ReplayedSaleLots {

    private ReplayedSaleLots() {
    }

    /**
     * @param isEarlierSale whether another sale, by its transaction id, comes before this one
     * @return the sale's lots in the order it takes them, none when the replay does not hold the sale
     */
    public static List<BuyContext> of(ReplayedHolding replayed, String saleId, Predicate<String> isEarlierSale) {
        return replayed.rowsBySale().getOrDefault(saleId, List.of()).stream().map(row -> {
            double soldBefore = takenFrom(row.getSourceBuyLotId(), replayed.rowsBySale().entrySet().stream()
                    .filter(sale -> !sale.getKey().equals(saleId) && isEarlierSale.test(sale.getKey())).map(Map.Entry::getValue));
            double sold = takenFrom(row.getSourceBuyLotId(), replayed.rowsBySale().values().stream());
            double left = replayed.lots().stream().filter(lot -> lot.getId().equals(row.getSourceBuyLotId()))
                    .mapToDouble(lot -> lot.getQuantity()).sum();
            return new BuyContext(row.getBuyQuantity(), row.getBuyDate(), row.getCorporateActionAdjustedBuyPrice(),
                    Optional.ofNullable(row.getAssetType()), sold + left, soldBefore);
        }).toList();
    }

    private static double takenFrom(String lotId, Stream<List<TradeOutcomeContext>> sales) {
        return sales.flatMap(List::stream).filter(row -> lotId.equals(row.getSourceBuyLotId()))
                .mapToDouble(TradeOutcomeContext::getBuyQuantity).sum();
    }
}
