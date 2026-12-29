package com.thiru.wealthlens.tax.planning.profile;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;

/** Why a taxpayer's details could not be saved, as a fact beside the sentence (W-821, W-866). */
public record ProfileRefusal(Reason reason) {

    /** What is on file already, or is not. */
    public enum Reason {
        /** A taxpayer has this PAN. Whose it is stays unsaid. */
        PAN_ON_FILE,
        /** Another taxpayer of the account takes this person's trades. */
        HOLDER_TAKEN,
        /** The taxpayer has an employer with this TAN. */
        EMPLOYER_ON_FILE,
        /** A draft names a landlord the taxpayer does not have. */
        LANDLORD_NOT_ON_FILE,
        /** A draft names a lender the taxpayer does not have. */
        LENDER_NOT_ON_FILE
    }

    static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new ProfileRefusal(reason));
    }
}
