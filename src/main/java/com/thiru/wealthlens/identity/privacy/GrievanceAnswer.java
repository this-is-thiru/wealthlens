package com.thiru.wealthlens.identity.privacy;

import java.time.LocalDateTime;

/**
 * The answer to a grievance and when it was given (W-237b).
 *
 * @param text the answer
 * @param answeredAt when it was given, UTC
 */
public record GrievanceAnswer(
        String text,
        LocalDateTime answeredAt) {
}
