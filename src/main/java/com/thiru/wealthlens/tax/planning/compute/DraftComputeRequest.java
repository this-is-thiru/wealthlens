package com.thiru.wealthlens.tax.planning.compute;

/** What a client sends to compute a draft: the regime to compute it under, so any other field is refused as unknown (W-396a). */
public record DraftComputeRequest(String regime) {
}
