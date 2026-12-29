package com.thiru.wealthlens.portfolio.instrument.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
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

    public record Unsettled(String stockCode, String reason) {
    }
}
