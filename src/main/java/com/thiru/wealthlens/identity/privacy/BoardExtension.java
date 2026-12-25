package com.thiru.wealthlens.identity.privacy;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

/**
 * A longer period the Board allowed for the detailed report, on a written request (DPDP Rules r.7(2)(b); W-237c).
 *
 * @param reportDueAt the new time the report is due, UTC
 * @param reference the Board's reference for allowing it
 */
public record BoardExtension(
        @NotNull @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = TCollectionUtil.DATE_TIME_FORMAT) LocalDateTime reportDueAt,
        @NotBlank String reference) {
}
