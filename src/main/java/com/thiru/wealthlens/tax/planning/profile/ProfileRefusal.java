package com.thiru.wealthlens.tax.planning.profile;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.Optional;

/**
 * Why a taxpayer's details could not be saved, as facts beside the sentence (W-821, W-866). It never repeats what was sent.
 *
 * @param field the request's field to correct (W-889); empty where the reason is not one field's
 */
public record ProfileRefusal(Reason reason, Optional<String> field) implements RefusalFacts {

    /** What is on file already or is not, or what the form left out or got wrong. */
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
        LENDER_NOT_ON_FILE,
        FIELD_MISSING,
        /** Not five capital letters, four digits and a capital letter. */
        PAN_NOT_VALID,
        /** A PAN is sent with the request to remove it. */
        PAN_SENT_WITH_REMOVAL,
        /** The bank account's number shows more than its last four digits, or is not masked as asked. */
        ACCOUNT_NUMBER_NOT_MASKED,
        /** There is none, or it is another account's or is being erased; which is not said (W-898). */
        NO_SUCH_PROFILE,
        /** The taxpayer has no such family member, employer, landlord, lender or bank account (W-898). */
        NO_SUCH_RECORD
    }

    static ExplainedRefusalException noSuchProfile() {
        return of(Reason.NO_SUCH_PROFILE, "This account holds no such profile");
    }

    public static ExplainedRefusalException noSuchRecord() {
        return of(Reason.NO_SUCH_RECORD, "This profile holds no such record");
    }

    static ExplainedRefusalException of(Reason reason, String message) {
        return new ExplainedRefusalException(message, new ProfileRefusal(reason, Optional.empty()));
    }

    static ExplainedRefusalException inField(Reason reason, String field, String message) {
        return new ExplainedRefusalException(message, new ProfileRefusal(reason, Optional.of(field)));
    }
}
