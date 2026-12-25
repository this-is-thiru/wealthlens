package com.thiru.wealthlens.tax.engine.input;

/**
 * Who pays the salary, as far as a built rule asks ({@code DR 05} M3.2's {@code employerType}; D-105): 1961 s.16(ii)
 * allows its deduction only to an assessee "in receipt of a salary from the Government".
 *
 * <p>Not {@code tax.planning.enums.EmployerType}, which is the employer as a profile records it (government, PSU or
 * private) and is not read by any rule: this is the fact the s.16(ii) rule reads on a draft's employment. Whether a PSU
 * pays "salary from the Government" is a reading of the law, so no Java maps one to the other (W-395f, D-1158).
 */
public enum EmployerKind {

    /** The Central Government or a State Government. */
    GOVERNMENT,

    /** Any other employer. */
    OTHER
}
