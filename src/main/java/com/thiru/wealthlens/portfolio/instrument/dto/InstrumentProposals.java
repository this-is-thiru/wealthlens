package com.thiru.wealthlens.portfolio.instrument.dto;

import java.util.List;

/**
 * What the uploaded lists say of the instruments on file (W-650c). Nothing is stored: the owner sends the proposals they accept to
 * {@code POST /api/v1/admin/portfolio/instruments/confirmations}.
 *
 * @param proposals the instruments the lists name or change
 * @param unsettled the ones the lists cannot settle, each with why
 * @param unchanged how many are confirmed already just as the lists have them
 */
public record InstrumentProposals(List<InstrumentConfirmationRequest> proposals, List<Unsettled> unsettled, int unchanged) {

    public record Unsettled(String stockCode, String reason) {
    }
}
