package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.tax.engine.api.YearPlan;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * What the person decides about one step of a draft's plan.
 *
 * @param code the step's own, as the plan gives it
 */
public record PlanDecisionRequest(@NotNull YearPlan.Kind kind, @NotBlank String code, @NotNull PlanDecision.Choice decision) {
}
