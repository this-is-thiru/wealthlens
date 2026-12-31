package com.thiru.wealthlens.tax.engine.api;

/**
 * Which step of a {@link YearPlan} is meant, the same whenever the plan is worked out again (W-944).
 *
 * @param code for a change of regime, the regime moved to; for every other step, the row or rows it turns on
 */
public record PlannedStep(YearPlan.Kind kind, String code) {

    public PlannedStep {
        if (kind == null || code == null || code.isBlank()) {
            throw new IllegalArgumentException("A planned step needs its kind and code");
        }
    }
}
