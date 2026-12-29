package com.thiru.wealthlens.identity.auth.dto;

import java.time.LocalDateTime;

/**
 * One account as an admin finds it (W-877): who, and whether it is in use; nothing of what it holds.
 *
 * @param lastSignedInAt the latest sign-in, or the registration where none followed; null until counting began for an account from before W-249
 * @param waitingForErasure its erasure was asked for or fell due, and it can no longer sign in
 */
public record RegisteredAccount(String email, LocalDateTime lastSignedInAt, boolean waitingForErasure) {
}
