package com.thiru.wealthlens.identity.privacy;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * The affected users the owner has sent the notice to by email (W-237c).
 *
 * @param emails each user emailed
 */
public record BreachEmails(@NotEmpty List<String> emails) {

    public BreachEmails {
        emails = emails == null ? List.of() : List.copyOf(emails);
    }
}
