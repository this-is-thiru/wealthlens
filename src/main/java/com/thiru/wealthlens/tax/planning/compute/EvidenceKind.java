package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.rules.definition.EvidencedClaim;
import java.util.EnumSet;
import java.util.Set;

/**
 * A kind of document a person can hold for a claim (W-119b), each named as its closing sentence is coded in the year's
 * content (W-119c C4a).
 */
public enum EvidenceKind {

    /** A month's rent receipt, per tenancy. */
    RENT_RECEIPTS,

    /** What a leave-travel journey cost, per journey. */
    JOURNEY_EXPENDITURE,

    /** A Schedule XV payment, per code. */
    QUALIFYING_PAYMENT,
    /** A health payment's certificate or receipt, per payment (W-119b1). */
    HEALTH_PAYMENT,
    /** A donation's receipt, per donation. */
    DONATION,
    /** The lender's certificate of education-loan interest, per loan. */
    EDUCATION_LOAN_INTEREST,
    /** The lender's certificate of house- or vehicle-loan interest, per loan. */
    PURPOSE_LOAN_INTEREST,
    /** Bills or scheme receipts for a dependant with disability, per dependant. */
    DEPENDANT_SUPPORT,
    /** Bills for a specified disease's treatment, per treatment. */
    SPECIFIED_DISEASE_TREATMENT,
    /** The Agniveer fund's statement of the person's own subscription. */
    AGNIVEER_SUBSCRIPTION;

    /**
     * The kinds of the record that evidence a row of the year's table of claims (W-454d): a journey's expenditure for leave
     * travel; the Schedule XV and other Chapter VIII kinds for Chapter VIII. House rent and house-property interest are
     * evidenced by the landlord's and lender's particulars on file, not by a document the person holds, so no kind here
     * evidences them; {@code ThirdPartyParticulars} cuts them (W-456).
     */
    static Set<EvidenceKind> evidencing(EvidencedClaim claim) {
        return switch (claim) {
            case LEAVE_TRAVEL -> EnumSet.of(JOURNEY_EXPENDITURE);
            case CHAPTER_VIII -> EnumSet.complementOf(EnumSet.of(RENT_RECEIPTS, JOURNEY_EXPENDITURE));
            case HOUSE_RENT_ALLOWANCE, HOUSE_PROPERTY_INTEREST -> EnumSet.noneOf(EvidenceKind.class);
        };
    }
}
