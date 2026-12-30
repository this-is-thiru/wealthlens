package com.thiru.wealthlens.tax.planning.documents;

import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;

/** Why a document was not shown, read, confirmed or deleted, as facts beside the sentence (W-898). */
public record DocumentRefusal(Reason reason) implements RefusalFacts {

    /** What stands in the way. */
    public enum Reason {
        /** There is none, or it is another account's; which is not said. */
        NO_SUCH_DOCUMENT
    }

    static ExplainedRefusalException noSuchDocument() {
        return new ExplainedRefusalException("This account holds no such document", new DocumentRefusal(Reason.NO_SUCH_DOCUMENT));
    }
}
