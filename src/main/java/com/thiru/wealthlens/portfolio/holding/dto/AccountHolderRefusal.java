package com.thiru.wealthlens.portfolio.holding.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AccountHolderRefusalReason;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import org.springframework.modulith.NamedInterface;

/** Why a change to the user's people was refused, beside the sentence (W-844). */
@NamedInterface(name = "holdings", propagate = false)
public record AccountHolderRefusal(AccountHolderRefusalReason reason) implements RefusalFacts {

    public static ExplainedRefusalException of(AccountHolderRefusalReason reason, String message) {
        return new ExplainedRefusalException(message, new AccountHolderRefusal(reason));
    }
}
