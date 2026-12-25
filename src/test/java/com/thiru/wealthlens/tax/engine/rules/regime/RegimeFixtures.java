package com.thiru.wealthlens.tax.engine.rules.regime;

import com.thiru.wealthlens.tax.engine.rules.condition.PersonType;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.registry.Provenance;
import com.thiru.wealthlens.tax.engine.rules.registry.VerificationLevel;
import com.thiru.wealthlens.tax.engine.rules.temporal.DateRange;
import com.thiru.wealthlens.tax.engine.rules.temporal.Provision;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Shared regime fixtures. */
final class RegimeFixtures {

    private RegimeFixtures() {
    }

    static Provenance provenance() {
        return new Provenance(
                URI.create("https://egazette.gov.in/WriteReadData/2025/000000.pdf"),
                "Income-tax Act 2025",
                LocalDate.of(2026, 9, 19),
                VerificationLevel.SOURCE_CHECKED,
                null);
    }

    static RegimeSpec regime() {
        return new RegimeSpec(
                new RegimeCode("NEW_TAX_REGIME"),
                "New tax regime for individuals, Hindu undivided family and others (s.202(1))",
                Provision.notYetVerified("Income-tax Act, 1961"),
                Provision.present("Income-tax Act, 2025", "s.202(1)"),
                Set.of(PersonType.INDIVIDUAL),
                new RuleId("RATE-SLAB-NEW-TAX-REGIME"),
                Set.of(),
                Set.of(),
                new ElectionProtocol(
                        ElectionKind.DEFAULT_NO_ACTION,
                        ElectionVehicle.NONE,
                        Optional.empty(),
                        List.of(),
                        new DeadlineSpec.NoDeadline(),
                        BindingSpec.free(),
                        provenance()),
                new RegimeLifecycle(
                        DateRange.fromOnwards(LocalDate.of(2024, 4, 1)),
                        DateRange.fromOnwards(LocalDate.of(2024, 4, 1)),
                        new ContinuationPolicy.ContinueIndefinitely(),
                        new InvalidationPolicy.NoInvalidation(),
                        provenance()),
                true,
                new PipelineSpec(List.of(new NodeId("tax.bybasis"))),
                provenance());
    }
}
