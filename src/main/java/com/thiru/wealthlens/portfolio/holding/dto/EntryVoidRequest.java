package com.thiru.wealthlens.portfolio.holding.dto;

import jakarta.validation.constraints.Size;
import java.util.Optional;

/** Why a movement or a custody transfer is removed (W-730), kept with it. */
public record EntryVoidRequest(@Size(max = 500) String reason) {

    /** The reason given, if any: the body may be left out, and a blank reason is none. */
    public static Optional<String> reasonIn(EntryVoidRequest request) {
        return Optional.ofNullable(request).map(EntryVoidRequest::reason).filter(reason -> !reason.isBlank()).map(String::strip);
    }
}
