package com.thiru.wealthlens.tax.planning.compute;

import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;

/**
 * A change to try on a draft's year and the next (W-966), each part sent as {@code PATCH /drafts/{draftId}} takes one. Next year starts as
 * this year's entries, a year on, the change among them.
 *
 * @param change the change to the draft's year; none of its own where it only comes next year
 * @param nextYear what differs next year whether or not the change is made, such as a rise in pay; nothing where none is given
 * @param changeNextYear what the change is next year where it is not the same again, such as a full year's interest; the same where none is
 *     given
 */
public record DraftWhatIfAcrossYearsRequest(@NotNull JsonNode change, JsonNode nextYear, JsonNode changeNextYear) {

    List<JsonNode> nextYearWithout() {
        return Optional.ofNullable(nextYear).stream().toList();
    }

    List<JsonNode> nextYearWith() {
        return Stream.of(Optional.ofNullable(nextYear), Optional.ofNullable(changeNextYear)).flatMap(Optional::stream).toList();
    }
}
