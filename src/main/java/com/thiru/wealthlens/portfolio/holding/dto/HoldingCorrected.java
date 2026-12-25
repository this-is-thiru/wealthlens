package com.thiru.wealthlens.portfolio.holding.dto;

import java.util.List;
import org.springframework.modulith.NamedInterface;

/**
 * A holding rebuild changed one key's figures (W-540d4): published by {@code HoldingCorrectionService.record} after the
 * correction is saved, so that a tax draft computed from the old figures can say so until it is computed again. The
 * financial years are the labels with a sale whose facts differ before and after the rebuild, its gain or only its dates or
 * charges (W-619); none differing means nothing is published. A corrected intraday trade publishes it too, though no rebuild touches it (W-624): from
 * {@code IntradayTradeCorrection}, for the years the trade was and is in.
 *
 * @param email the login whose holding changed
 * @param accountHolderId the holder whose key changed
 * @param correctionId the {@code HoldingCorrectionEntity} that records the change, or the {@code TradeAmendmentEntity} of an intraday trade
 * @param financialYears the financial years, as labels such as {@code 2025-2026}, whose sales or intraday trades differ
 */
@NamedInterface(name = "holdings", propagate = false)
public record HoldingCorrected(String email, String accountHolderId, String correctionId, List<String> financialYears) {

    public HoldingCorrected {
        financialYears = List.copyOf(financialYears);
    }
}
