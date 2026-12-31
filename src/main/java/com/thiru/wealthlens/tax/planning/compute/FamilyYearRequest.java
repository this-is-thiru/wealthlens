package com.thiru.wealthlens.tax.planning.compute;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * The people whose year is read together (W-967), each by one draft of theirs, all kept under the caller's login.
 *
 * @param drafts one draft of each person, all of one tax year
 * @param everyAdultAgrees that each adult among them has agreed to their figures being shown with the others'
 */
public record FamilyYearRequest(@NotNull @Size(min = 2, max = 6) List<@NotBlank String> drafts,
        @AssertTrue(message = "is needed: each adult must have agreed to their figures being shown with the others'") boolean everyAdultAgrees) {
}
