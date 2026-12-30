package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.UnsettledReason;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the uploaded lists say of the instruments on file (W-650c). Nothing is stored: the owner sends the proposals they accept to
 * {@code POST /api/v1/admin/portfolio/instruments/confirmations}.
 *
 * @param proposals the instruments the lists name or change
 * @param unsettled the ones the lists cannot settle, each with why
 * @param unchanged how many are confirmed already just as the lists have them
 * @param onFile what is on file now for each proposed instrument, by its stock code; a new one is absent (W-853)
 */
public record InstrumentProposals(List<InstrumentConfirmationRequest> proposals, List<Unsettled> unsettled, int unchanged,
        Map<String, OnFile> onFile) {

    /** An instrument as it stands before a proposal is accepted; empty for what nobody has stated. */
    public record OnFile(Optional<String> name, Optional<InstrumentKind> kind, Optional<String> category, Optional<Underlying> underlying) {

        public static OnFile of(InstrumentEntity instrument) {
            return new OnFile(Optional.ofNullable(instrument.getName()), Optional.ofNullable(instrument.getKind()),
                    Optional.ofNullable(instrument.getCategory()), instrument.underlying());
        }
    }

    /**
     * An instrument the lists cannot settle.
     *
     * @param stockCode its stock code, or the ISIN a held trade names
     * @param reason why, as a sentence
     * @param code the same as a code, so a page can say it in its own words (W-915)
     * @param kinds the kinds that disagree, the one on file among them; empty for another reason
     * @param takenStockCode the stock on file that already has the code the lists give; empty for another reason
     */
    public record Unsettled(String stockCode, String reason, UnsettledReason code, List<InstrumentKind> kinds, Optional<String> takenStockCode) {

        public static Unsettled of(String stockCode, UnsettledReason code, String reason) {
            return new Unsettled(stockCode, reason, code, List.of(), Optional.empty());
        }
    }
}
