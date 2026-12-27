package com.thiru.wealthlens.portfolio.charges.dto.response;

import tools.jackson.databind.JsonNode;

/**
 * One field on which a stored rate card or scheme profile disagrees with its shipped file (W-830), so whoever applies the file sees what
 * it would replace.
 *
 * @param stored the value on file; for {@code rules}, the whole list
 * @param shipped the value applying the file would store
 */
public record FieldDifference(String field, JsonNode stored, JsonNode shipped) {
}
