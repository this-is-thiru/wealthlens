package com.thiru.wealthlens.identity.privacy;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * What a user writes when raising a grievance, or what the owner writes when answering it (W-237b).
 *
 * @param text the grievance or the answer, in the writer's words
 */
public record GrievanceStatement(@NotBlank @Size(max = LONGEST, message = "must be at most " + LONGEST + " characters long") String text) {

    /** Several pages: a complaint may need them. */
    static final int LONGEST = 10_000;
}
