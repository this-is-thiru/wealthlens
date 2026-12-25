package com.thiru.wealthlens.tax.planning.compute;

/**
 * What a client sends to choose a draft's return form: the regime and the provision the return is furnished under, so any other
 * field is refused as unknown (W-396a).
 */
public record ItrFormRequest(String regime, String returnKind) {
}
