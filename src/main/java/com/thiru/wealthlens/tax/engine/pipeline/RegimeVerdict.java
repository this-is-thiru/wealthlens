package com.thiru.wealthlens.tax.engine.pipeline;

import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.pack.DisallowanceSet;
import com.thiru.wealthlens.tax.engine.rules.reason.Reason;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonFact;
import java.util.Map;

/**
 * Whether a rule's version applies in the regime being computed, and if not, why (D-165).
 *
 * <p>Two different things keep a rule out of a regime, and a taxpayer is owed the difference. A row may be written
 * for some regimes only — the standard deduction's "any other case" amount is keyed on the regime by s.19 itself — or
 * the regime may <b>forbid</b> it: S2 s.202(2)(a) computes the new regime's income "without any exemption or
 * deduction under" a list. The first is {@link ExcludedByRow}; the second is {@link Disallowed}, and names the set
 * and the provision it rests on, so the explanation is "disallowed by s.202(2)(a)", not a silent nil.
 */
public sealed interface RegimeVerdict {

    /** Whether the rule is applied in this regime. */
    boolean applies();

    /**
     * What a nil line says where the rule is not applied: the provision that forbids it, or that the row is written
     * for other regimes (D-166). Refused for a rule that applies, which has no such line.
     */
    String whyNot();

    /**
     * The same as facts, for the explanation to put into words (W-327a, D-678): the code and the regime, never the
     * provision, which stays in {@link #whyNot()}. Refused for a rule that applies.
     */
    Reason reason();

    /** The rule applies. */
    record Applies() implements RegimeVerdict {
        @Override
        public boolean applies() {
            return true;
        }

        @Override
        public String whyNot() {
            throw new IllegalStateException("A rule that applies in the regime has no reason for not applying");
        }

        @Override
        public Reason reason() {
            throw new IllegalStateException("A rule that applies in the regime has no reason for not applying");
        }
    }

    /** The row is written for other regimes. */
    record ExcludedByRow(RegimeCode regime) implements RegimeVerdict {
        @Override
        public boolean applies() {
            return false;
        }

        @Override
        public String whyNot() {
            return "not in the " + regime.value() + " regime";
        }

        @Override
        public Reason reason() {
            return new Reason(ReasonCodes.REGIME_EXCLUDES_ROW, Map.of("regime", new ReasonFact.RegimeFact(regime)));
        }
    }

    /** The regime forbids the rule, by a set resting on a provision. */
    record Disallowed(RegimeCode regime, DisallowanceSet set) implements RegimeVerdict {
        @Override
        public boolean applies() {
            return false;
        }

        /** The regime, the set's statement of its provision, and the basis row. */
        @Override
        public String whyNot() {
            return "disallowed in the " + regime.value() + " regime: " + set.displayName() + " (" + set.basis() + ")";
        }

        @Override
        public Reason reason() {
            return new Reason(ReasonCodes.REGIME_DISALLOWS, Map.of("regime", new ReasonFact.RegimeFact(regime)));
        }
    }

    /**
     * The rule is left out of this run on purpose, so the bill without the claim can be set beside the bill with it
     * (W-118 C1a): a claim's worth is the difference, measured as every other figure is, by the pipeline.
     */
    record Withheld() implements RegimeVerdict {
        @Override
        public boolean applies() {
            return false;
        }

        @Override
        public String whyNot() {
            return "left out of this run to measure what the claim is worth";
        }

        @Override
        public Reason reason() {
            return new Reason(ReasonCodes.CLAIM_WITHHELD, Map.of());
        }
    }
}
