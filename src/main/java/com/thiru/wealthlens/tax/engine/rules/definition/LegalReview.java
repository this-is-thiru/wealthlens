package com.thiru.wealthlens.tax.engine.rules.definition;

/** A versioned rule-data explanation of an unresolved legal point requiring review. */
public record LegalReview(String message) implements RuleDefinition {

    public LegalReview {
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("A legal review needs a message");
        }
    }
}
