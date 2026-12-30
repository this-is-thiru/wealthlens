package com.thiru.wealthlens.shared.exception;

/** A refusal that gives, beside its sentence, the facts it rests on, answered as the problem's {@code refusal} member (W-718). */
public class ExplainedRefusalException extends BadRequestException {

    private final transient RefusalFacts facts;

    public ExplainedRefusalException(String message, RefusalFacts facts) {
        super(message);
        this.facts = facts;
    }

    /** The same refusal in other words: the facts it carries, if any, are kept, so a caller that names its row loses no code (W-824). */
    public static BadRequestException reworded(IllegalArgumentException refused, String message) {
        return refused instanceof ExplainedRefusalException explained
                ? new ExplainedRefusalException(message, explained.getFacts()) : new BadRequestException(message);
    }

    public RefusalFacts getFacts() {
        return facts;
    }
}
