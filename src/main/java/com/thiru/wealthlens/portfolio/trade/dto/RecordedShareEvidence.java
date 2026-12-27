package com.thiru.wealthlens.portfolio.trade.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * The evidence as stored, and the sales it may belong to but cannot reach (W-752).
 *
 * @param salesNotTraced the holder's sales of the share whose purchase is not recorded and could not be worked out; a cost choice
 *     is not used for them. Always empty for a seller's offer, which names its own sale
 */
public record RecordedShareEvidence(ShareEvidence.Offer offer, ShareEvidence.AcquisitionHistory acquisition,
                                    List<SaleNotTraced> salesNotTraced) {

    public RecordedShareEvidence {
        salesNotTraced = List.copyOf(salesNotTraced);
    }

    /** One such sale, by its entry's id. */
    public record SaleNotTraced(String saleId, LocalDate soldOn) {
    }

    public static RecordedShareEvidence of(ShareEvidence evidence, List<SaleNotTraced> salesNotTraced) {
        return new RecordedShareEvidence(evidence.offer(), evidence.acquisition(), salesNotTraced);
    }
}
