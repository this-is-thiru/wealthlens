package com.thiru.wealthlens.portfolio.charges.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeCategory;

/**
 * What a user paid under one charge code.
 *
 * @param displayName left out of the answer, as {@code category} is, when the catalogue does not know the code
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChargeCodeTotal(String code, String displayName, ChargeCategory category, double amount) {
}
