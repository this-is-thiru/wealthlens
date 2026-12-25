package com.thiru.wealthlens.shared.exception;

/** A refusal that gives, beside its sentence, the facts it rests on, answered as the problem's {@code refusal} member (W-718). */
public class ExplainedRefusalException extends BadRequestException {

    private final transient Object facts;

    public ExplainedRefusalException(String message, Object facts) {
        super(message);
        this.facts = facts;
    }

    public Object getFacts() {
        return facts;
    }
}
