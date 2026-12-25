package com.thiru.wealthlens.identity.privacy;

import jakarta.validation.constraints.NotBlank;

/**
 * What a user writes when raising a grievance, or what the owner writes when answering it (W-237b).
 *
 * @param text the grievance or the answer, in the writer's words
 */
public record GrievanceStatement(@NotBlank String text) {
}
