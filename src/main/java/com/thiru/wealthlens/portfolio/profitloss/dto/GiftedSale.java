package com.thiru.wealthlens.portfolio.profitloss.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.GiftRelationship;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.modulith.NamedInterface;

/**
 * A sale of shares one account holder had been given by another (W-968). Whose gain it is, the tax side says.
 *
 * @param giftId the gift's own entry, which takes the answer to what the two were to each other
 * @param saleTransactionId the sale's own entry
 * @param relationship what the receiver was to the giver on the day of the gift; empty until the owner says
 */
@NamedInterface(name = "gains", propagate = false)
public record GiftedSale(String giftId, String giverHolderId, String receiverHolderId, Optional<GiftRelationship> relationship,
        LocalDate givenOn, String saleTransactionId, String stockCode, String stockName, double quantity, LocalDate soldOn) {
}
