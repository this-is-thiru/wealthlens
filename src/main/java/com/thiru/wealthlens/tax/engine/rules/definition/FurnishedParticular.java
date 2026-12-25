package com.thiru.wealthlens.tax.engine.rules.definition;

import org.springframework.modulith.NamedInterface;

/**
 * A particular a person may furnish to an employer for the salary deduction (2025 s.392(4)(a)(i) – (v); 1961 s.192(2),
 * (2A), (2B)). It names what was told, not what it does: which ones may lower the deduction is per-year rule data
 * ({@link LoweringParticulars}). Like {@code ResidentialStatus} it is part of the {@code input} named interface, since a
 * draft records it and a rule lists it.
 */
@NamedInterface("input")
public enum FurnishedParticular {
    /** Salary from any other employer in the tax year: s.392(4)(a)(i); 1961 s.192(2). */
    OTHER_EMPLOYER_SALARY,
    /** Relief for arrears or advance salary: s.392(4)(a)(ii) and s.157; 1961 s.192(2A) and s.89. */
    SALARY_ARREARS_RELIEF,
    /** A loss under "Income from house property": s.392(4)(a)(iii); 1961 s.192(2B)(c). */
    HOUSE_PROPERTY_LOSS,
    /** Income under any other head, not a loss: s.392(4)(a)(iv); 1961 s.192(2B)(a). */
    OTHER_HEAD_INCOME,
    /** Tax deducted at source under the Chapter: s.392(4)(a)(v); 1961 s.192(2), (2B)(b). */
    TAX_DEDUCTED,
    /** Tax collected at source under the Chapter: s.392(4)(a)(v); 1961 s.192(2B)(b) from 1-10-2024. */
    TAX_COLLECTED
}
