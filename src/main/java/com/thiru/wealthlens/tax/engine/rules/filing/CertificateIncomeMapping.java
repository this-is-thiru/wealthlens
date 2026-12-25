package com.thiru.wealthlens.tax.engine.rules.filing;

import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import java.util.Optional;

/**
 * Maps one printed item of a department statement (such as Form No. 168 / AIS) to an income-from-other-sources kind and its
 * rule row, as per-year rule data (W-324 C1a). Each mapping matches by printed {@code informationCode}, printed
 * {@code category}, or both.
 *
 * @param informationCode exact printed information code to match, if any
 * @param category exact printed category heading to match, if any
 * @param otherSourceKind name of the engine's {@code OtherSourceKind}
 * @param rule the rule id surfaced on completeness items for this kind
 */
public record CertificateIncomeMapping(Optional<String> informationCode, Optional<String> category, String otherSourceKind,
        RuleId rule) {

    public CertificateIncomeMapping {
        if (informationCode == null || category == null || (informationCode.isEmpty() && category.isEmpty())) {
            throw new IllegalArgumentException("An income mapping must match an informationCode, a category, or both");
        }
        if (informationCode.filter(String::isBlank).isPresent() || category.filter(String::isBlank).isPresent()) {
            throw new IllegalArgumentException("An income mapping's informationCode and category cannot be blank");
        }
        if (otherSourceKind == null || otherSourceKind.isBlank()) {
            throw new IllegalArgumentException("An income mapping needs its otherSourceKind");
        }
        if (rule == null) {
            throw new IllegalArgumentException("An income mapping needs its rule");
        }
    }
}
