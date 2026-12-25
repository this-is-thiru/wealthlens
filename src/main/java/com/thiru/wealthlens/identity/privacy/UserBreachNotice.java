package com.thiru.wealthlens.identity.privacy;

import java.time.LocalDateTime;

/**
 * A breach notice as the affected user reads it in their account (DPDP Rules r.7(1); W-237c).
 *
 * @param id the breach
 * @param text what happened, what it means for them, what has been done, what they can do (a) – (d)
 * @param postedAt when it was posted, UTC
 * @param contact who answers their queries (e)
 */
public record UserBreachNotice(String id, BreachText text, LocalDateTime postedAt, String contact) {
}
