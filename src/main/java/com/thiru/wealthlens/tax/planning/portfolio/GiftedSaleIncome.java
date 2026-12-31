package com.thiru.wealthlens.tax.planning.portfolio;

import com.thiru.wealthlens.portfolio.holding.dto.enums.GiftRelationship;
import com.thiru.wealthlens.portfolio.profitloss.dto.GiftedSale;
import java.time.LocalDate;
import java.util.Optional;

/**
 * A sale of shares one account holder gave another, and whose income it is counted as (W-968).
 *
 * @param giftId the entry that takes the answer to what the two were to each other
 * @param relationship what the receiver was to the giver on the day of the gift; empty until the owner says
 * @param saleTransactionId the sale's own entry
 * @param countedForHolderId the giver's or the receiver's id
 * @param says why, or what is still to be answered
 */
public record GiftedSaleIncome(String giftId, String giverHolderId, String receiverHolderId, Optional<GiftRelationship> relationship,
        LocalDate givenOn, String saleTransactionId, String stockCode, String stockName, double quantity, LocalDate soldOn, String countedForHolderId, String says) {

    static GiftedSaleIncome of(GiftedSale sale, boolean giversIncome) {
        return new GiftedSaleIncome(sale.giftId(), sale.giverHolderId(), sale.receiverHolderId(), sale.relationship(), sale.givenOn(),
                sale.saleTransactionId(), sale.stockCode(), sale.stockName(), sale.quantity(), sale.soldOn(),
                giversIncome ? sale.giverHolderId() : sale.receiverHolderId(), sentence(sale, giversIncome));
    }

    /** Whether the law moves the sale from the holder who made it. */
    public boolean isCountedForGiver() {
        return countedForHolderId.equals(giverHolderId);
    }

    private static String sentence(GiftedSale sale, boolean giversIncome) {
        if (sale.relationship().isEmpty()) {
            return "Say what the receiver was to the giver on the day of the gift. Until then this sale is counted for the receiver, which may be wrong";
        }
        return giversIncome ? "The law counts the gain or loss on this gift as the giver's, though the receiver sold it"
                : "This sale is counted for the receiver, who sold it";
    }
}
