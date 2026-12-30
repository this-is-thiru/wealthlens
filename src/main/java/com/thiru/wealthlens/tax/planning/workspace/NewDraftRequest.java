package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.shared.dto.NameLength;

/**
 * What a client sends to start a draft, so any other field is refused as unknown (W-395b).
 *
 * @param label the draft's label
 * @param copyOf the id of a draft of the same profile and year whose entries it starts with (W-763); null for a blank draft
 */
public record NewDraftRequest(@NameLength String label, String copyOf) {
}
