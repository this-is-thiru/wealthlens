package com.thiru.wealthlens.tax.planning.workspace;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import tools.jackson.databind.JsonNode;

/** A draft as a client reads it; {@code revision} is the token {@code If-Match} carries. */
public record DraftView(String id, String workspaceId, String label, DraftStatus status, int revision, String regimeElection,
        JsonNode inputs, @JsonInclude(JsonInclude.Include.NON_NULL) DraftStaleness staleness,
        @JsonInclude(JsonInclude.Include.NON_NULL) DraftHoldingsChanged holdingsChanged) {

    /** {@code family}: the profile's member ids in the order added, which names a family link stored by position (W-503). */
    static DraftView of(FilingDraft draft, List<String> family) {
        return new DraftView(draft.getId(), draft.getWorkspaceId(), draft.getLabel(), draft.getStatus(),
                draft.getCurrentRevision(), draft.getRegimeElection(), DraftInputsMapper.tree(draft.getInputsJson(), family),
                draft.getStaleness(), draft.getHoldingsChanged());
    }
}
