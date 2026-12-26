package com.thiru.wealthlens.tax.planning.workspace;

import jakarta.validation.constraints.NotBlank;

/** A draft's new name (W-747). */
public record DraftLabelRequest(@NotBlank(message = "A draft needs a label") String label) {
}
