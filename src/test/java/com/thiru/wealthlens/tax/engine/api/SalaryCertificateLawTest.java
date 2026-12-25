package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.money.Rate;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePackProvider;
import com.thiru.wealthlens.tax.engine.rules.timeline.CompiledPack;
import com.thiru.wealthlens.tax.engine.rules.timeline.RulePackCompiler;
import com.thiru.wealthlens.tax.engine.rules.timeline.RulePackLock;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.rules.timeline.TimelineReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** The year's law a salary certificate is checked against, read from the shipped pack (W-128c, D-750). */
class SalaryCertificateLawTest {

    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks",
            Set.of(TaxYearId.of(2025), TaxYearId.of(2026))));

    private static final TaxYearId YEAR = TaxYearId.of(2026);
    private static final RegimeCode NEW_TAX_REGIME = new RegimeCode("NEW_TAX_REGIME");
    private static final Path TIMELINE = Path.of("src/main/resources/rulepacks/timeline");
    private static final String STANDARD_DEDUCTION = "law/rules/SAL-STANDARD-DEDUCTION-NEW-TAX-REGIME.json";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @TempDir
    Path copy;

    @Test
    void salaryCertificateLaw_whenTaxYear2026_27_givesEachRegimesStandardDeductionAndTheCess() {
        // When
        SalaryCertificateLaw law = LAW.salaryCertificateLaw(TaxYearId.of(2026));

        // Then — 01-rulebook.md:540 – :541: ₹75,000 under the new regime (SAL-STDDED-001), ₹50,000 in any other case
        // (SAL-STDDED-002); the cess 4% (the form prints "Health and education cess @ 4%")
        assertThat(law.defaultRegime()).isEqualTo(new RegimeCode("NEW_TAX_REGIME"));
        assertThat(law.standardDeductionCeilings()).isEqualTo(Map.of(new RegimeCode("NEW_TAX_REGIME"), Money.of("75000"),
                new RegimeCode("FIRST_SCHEDULE_RATES"), Money.of("50000")));
        assertThat(law.cessRate()).isEqualTo(Rate.percent("4"));
    }

    @Test
    void salaryCertificateLaw_whenEitherShippedYear_givesTheStepTheAmountPayableIsRoundedTo() {
        // When / Then — RATE-ROUND-PAYABLE: "rounded off to the nearest multiple of ₹10" (S2 s.516; 1961 s.288B), both versions
        assertThat(LAW.salaryCertificateLaw(TaxYearId.of(2025)).roundingStep()).isEqualTo(Money.of("10"));
        assertThat(LAW.salaryCertificateLaw(TaxYearId.of(2026)).roundingStep()).isEqualTo(Money.of("10"));
    }

    @Test
    void salaryCertificateLaw_whenTheStandardDeductionChangesInsideTheYear_givesTheVersionARunTakes() throws IOException {
        // Given — a made-up ₹1,00,000 from 1 October 2026; the rule declares LATEST_VERSION_GOVERNS, so a run takes it
        // (W-489b, W-351c C-25)
        TaxLaw law = lawWith(versions -> {
            ObjectNode april = (ObjectNode) versions.get(1);
            ObjectNode october = april.deepCopy();
            ((ObjectNode) april.path("validity")).put("to", "2026-09-30");
            ((ObjectNode) october.path("validity")).put("from", "2026-10-01");
            ((ObjectNode) october.path("cap").path("limbs").get(0).path("shape")).put("amount", "100000");
            ((ObjectNode) october.path("introducedBy")).put("effectiveFrom", "2026-10-01");
            versions.add(october);
        });

        // When
        Map<RegimeCode, Money> ceilings = law.salaryCertificateLaw(YEAR).standardDeductionCeilings();

        // Then
        assertThat(ceilings.get(NEW_TAX_REGIME)).isEqualTo(Money.of("100000"));
    }

    @Test
    void salaryCertificateLaw_whenAStandardDeductionAppliesInAShapeItCannotRead_isRefusedNamingTheRegime()
            throws IOException {
        // Given — the 2026-27 version states a fixed amount alone, not the least of a fixed amount and the salary
        TaxLaw law = lawWith(versions -> ((ObjectNode) versions.get(1)).set("cap",
                MAPPER.createObjectNode().put("type", "Fixed").put("amount", "75000")));

        // When / Then
        assertThatThrownBy(() -> law.salaryCertificateLaw(YEAR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("NEW_TAX_REGIME");
    }

    private TaxLaw lawWith(Consumer<ArrayNode> change) throws IOException {
        try (Stream<Path> files = Files.walk(TIMELINE)) {
            for (Path source : files.filter(Files::isRegularFile).toList()) {
                Path target = copy.resolve(TIMELINE.relativize(source).toString());
                Files.createDirectories(target.getParent());
                Files.copy(source, target);
            }
        }
        Path ruleFile = copy.resolve(STANDARD_DEDUCTION);
        ObjectNode rule = (ObjectNode) MAPPER.readTree(Files.readString(ruleFile));
        change.accept((ArrayNode) rule.path("versions"));
        Files.writeString(ruleFile, MAPPER.writeValueAsString(rule));
        CompiledPack compiled = RulePackCompiler.compile(TimelineReader.read(copy), YEAR);
        Path lockFile = Path.of("src/main/resources/rulepacks/" + YEAR.label() + ".lock.json");
        RulePackLock lock = RulePackLock.read(YEAR, Files.readString(lockFile), lockFile.toString());
        RulePack pack = new JsonPackAssembler(lock.instruments()).assemble(YEAR, lock.layers(), compiled.files());
        return new TaxLaw(new RulePackProvider() {
            @Override
            public Set<TaxYearId> availableYears() {
                return Set.of(YEAR);
            }

            @Override
            public Map<RuleId, String> ruleChecksums(TaxYearId year) {
                return compiled.ruleChecksums();
            }

            @Override
            public RulePack load(TaxYearId year) {
                return pack;
            }
        });
    }
}
