package com.thiru.wealthlens.tax.engine.rules.pack;

import com.thiru.wealthlens.tax.engine.rules.cap.LeastOf;
import com.thiru.wealthlens.tax.engine.rules.catalogue.CompiledClaim;
import com.thiru.wealthlens.tax.engine.rules.component.ComponentDefinition;
import com.thiru.wealthlens.tax.engine.rules.component.EmployerFundDefinition;
import com.thiru.wealthlens.tax.engine.rules.declaration.DeclarationDefinition;
import com.thiru.wealthlens.tax.engine.rules.filing.CertificateSpec;
import com.thiru.wealthlens.tax.engine.rules.filing.ItrFormSpec;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.EmployerFundCode;
import com.thiru.wealthlens.tax.engine.rules.id.ItrFormCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.regime.ConditionSetId;
import com.thiru.wealthlens.tax.engine.rules.regime.DisallowanceSetId;
import com.thiru.wealthlens.tax.engine.rules.regime.RegimeSpec;
import com.thiru.wealthlens.tax.engine.rules.registry.GoverningInstruments;
import com.thiru.wealthlens.tax.engine.rules.registry.PublicationStatus;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One tax year's law, as data.
 *
 * <p>Immutable and checksummed. Every computation reads a pack and nothing else, which is what makes
 * a stored computation reproducible years later: the pack version in its receipt identifies exactly
 * the rules it was computed under, including amendments made after the fact.
 *
 * <p>The four layers are versioned <b>separately</b> — see {@link RulePackLayer}. That is not
 * bookkeeping: it is what makes {@link #computationCacheKey()} stable across editorial changes.
 *
 * @param taxYear the year this pack governs
 * @param layers each layer's version and checksum; all four required
 * @param instruments the Acts and Rules this pack was read from
 * @param rules by id
 * @param ruleSets the rows nodes evaluate together, by id; every member a rule of this pack, none in two sets (D-252)
 * @param components the component registry
 * @param regimes by code
 * @param disallowanceSets shared disallowance lists, by id — the s.205(1) pattern
 * @param conditionSets shared eligibility lists, by id — the s.205(2) pattern
 * @param funds the employer-fund registry, by code (W-238e)
 * @param declarations the questions the year asks the person and the engine cannot compute, by code (W-090a1)
 * @param itrForms the year's return forms, by code — the {@code forms} layer (W-090b)
 * @param certificates the certificates an employer or bank issues in the year, by code — the {@code forms} layer (W-126a)
 * @param explanations the year's plain-language sentences for trace lines — the {@code content} layer (W-116)
 * @param claims the year's claim catalogue, compiled whole (W-118 C2a); each claim of rules the pack holds
 */
public record RulePack(
        TaxYearId taxYear,
        Map<RulePackLayer, RulePackRef> layers,
        GoverningInstruments instruments,
        Map<RuleId, RuleRow> rules,
        Map<RuleSetId, RuleSet> ruleSets,
        Map<ComponentCode, ComponentDefinition> components,
        Map<RegimeCode, RegimeSpec> regimes,
        Map<DisallowanceSetId, DisallowanceSet> disallowanceSets,
        Map<ConditionSetId, ConditionSet> conditionSets,
        Map<EmployerFundCode, EmployerFundDefinition> funds,
        Map<DeclarationCode, DeclarationDefinition> declarations,
        Map<ItrFormCode, ItrFormSpec> itrForms,
        Explanations explanations,
        Map<CertificateCode, CertificateSpec> certificates,
        List<CompiledClaim> claims) {

    public RulePack {
        if (taxYear == null) {
            throw new IllegalArgumentException("A rule pack must name its tax year");
        }
        layers = everyLayerVersioned(taxYear, layers);

        if (instruments == null) {
            throw new IllegalArgumentException(taxYear + " must name its governing instruments");
        }
        rules = rules == null ? Map.of() : Map.copyOf(rules);
        ruleSets = ruleSets == null ? Map.of() : Map.copyOf(ruleSets);
        components = components == null ? Map.of() : Map.copyOf(components);
        regimes = regimes == null ? Map.of() : Map.copyOf(regimes);
        disallowanceSets = disallowanceSets == null ? Map.of() : Map.copyOf(disallowanceSets);
        conditionSets = conditionSets == null ? Map.of() : Map.copyOf(conditionSets);
        funds = funds == null ? Map.of() : Map.copyOf(funds);
        declarations = declarations == null ? Map.of() : Map.copyOf(declarations);
        itrForms = itrForms == null ? Map.of() : Map.copyOf(itrForms);
        certificates = Map.copyOf(certificates);

        requireRulesFiledUnderTheirOwnIds(taxYear, rules);
        requireOnlyPublishedVersions(taxYear, rules);
        requireSetMembersAreRulesOfOneSet(taxYear, rules, ruleSets);
        requireExplanationsFitTheirRules(taxYear, rules, explanations);
        claims = List.copyOf(requireClaimsOfTheYearsRules(taxYear, rules, claims));
    }

    /** A claim speaks for rules of the year only: the compiler trims what the year lacks (W-117b, W-118). */
    private static List<CompiledClaim> requireClaimsOfTheYearsRules(TaxYearId taxYear, Map<RuleId, RuleRow> rules,
            List<CompiledClaim> claims) {
        if (claims == null) {
            throw new IllegalArgumentException(taxYear + " must carry its claims; pass List.of() for none");
        }
        for (CompiledClaim claim : claims) {
            Stream.concat(Stream.of(claim.entry().rule()), claim.entry().covers().stream())
                    .filter(rule -> !rules.containsKey(rule)).findFirst().ifPresent(rule -> {
                        throw new IllegalArgumentException(taxYear + " has a claim for " + rule
                                + ", which is not a rule of the year");
                    });
        }
        return claims;
    }

    /**
     * Each explanation is of a rule of the year and names exactly the limits its least-of names in the year's versions, so
     * a renamed or added limit fails the pack rather than losing its sentence (W-116, D-671).
     */
    private static void requireExplanationsFitTheirRules(TaxYearId taxYear, Map<RuleId, RuleRow> rules,
            Explanations explanations) {
        if (explanations == null) {
            throw new IllegalArgumentException(taxYear + " must carry its explanations; pass Explanations.none() for none");
        }
        explanations.byRule().forEach((id, explanation) -> {
            RuleRow row = rules.get(id);
            if (row == null) {
                throw new IllegalArgumentException(taxYear + " explains " + id + ", which is not a rule of the year");
            }
            Set<String> limits = new TreeSet<>();
            for (RuleVersion version : row.versions()) {
                version.cap().filter(LeastOf.class::isInstance).map(LeastOf.class::cast)
                        .ifPresent(cap -> cap.limbs().forEach(limb -> limits.add(limb.name())));
            }
            if (!limits.equals(new TreeSet<>(explanation.byLimit().keySet()))) {
                throw new IllegalArgumentException(taxYear + " explains " + id + " by the limits "
                        + new TreeSet<>(explanation.byLimit().keySet()) + ", but its least-of names " + limits);
            }
        });
    }

    private static Map<RulePackLayer, RulePackRef> everyLayerVersioned(
            TaxYearId taxYear, Map<RulePackLayer, RulePackRef> layers) {
        if (layers == null) {
            throw new IllegalArgumentException("A rule pack must carry its layer versions");
        }
        Map<RulePackLayer, RulePackRef> copied = new EnumMap<>(RulePackLayer.class);
        copied.putAll(layers);
        for (RulePackLayer layer : RulePackLayer.values()) {
            RulePackRef ref = copied.get(layer);
            if (ref == null) {
                throw new IllegalArgumentException(
                        taxYear + " has no version for layer " + layer
                                + "; an unversioned layer cannot be verified or cached against");
            }
            if (ref.layer() != layer) {
                throw new IllegalArgumentException(
                        "Layer " + layer + " maps to a ref describing " + ref.layer());
            }
        }
        return Map.copyOf(copied);
    }

    /**
     * Only {@code PUBLISHED} versions enter a pack (D-036). A pack is compiled output, so any other
     * status here means the pack was built wrong; it is refused rather than filtered, because
     * filtering belongs to the compiler (D-052).
     */
    private static void requireSetMembersAreRulesOfOneSet(
            TaxYearId taxYear, Map<RuleId, RuleRow> rules, Map<RuleSetId, RuleSet> ruleSets) {
        Map<RuleId, RuleSetId> setOf = new HashMap<>();
        for (Map.Entry<RuleSetId, RuleSet> entry : ruleSets.entrySet()) {
            if (!entry.getKey().equals(entry.getValue().id())) {
                throw new IllegalArgumentException(
                        "Rule set filed under " + entry.getKey() + " calls itself " + entry.getValue().id());
            }
            for (RuleId member : entry.getValue().members()) {
                if (!rules.containsKey(member)) {
                    throw new IllegalArgumentException(taxYear + " rule set " + entry.getKey() + " lists " + member
                            + ", which the pack does not hold");
                }
                RuleSetId earlier = setOf.put(member, entry.getKey());
                if (earlier != null) {
                    throw new IllegalArgumentException(taxYear + " rule " + member + " is in two rule sets, "
                            + earlier + " and " + entry.getKey() + "; a row belongs to one");
                }
            }
        }
    }

    private static void requireOnlyPublishedVersions(TaxYearId taxYear, Map<RuleId, RuleRow> rules) {
        for (RuleRow row : rules.values()) {
            for (RuleVersion version : row.versions()) {
                if (version.publicationStatus() != PublicationStatus.PUBLISHED) {
                    throw new IllegalArgumentException(
                            taxYear + " rule " + row.id() + " holds a " + version.publicationStatus()
                                    + " version; only PUBLISHED versions may enter a rule pack");
                }
            }
        }
    }

    private static void requireRulesFiledUnderTheirOwnIds(TaxYearId taxYear, Map<RuleId, RuleRow> rules) {
        if (rules.isEmpty()) {
            throw new IllegalArgumentException(taxYear + " has no rules; it would compute nothing");
        }
        for (Map.Entry<RuleId, RuleRow> entry : rules.entrySet()) {
            if (!entry.getKey().equals(entry.getValue().id())) {
                throw new IllegalArgumentException(
                        "Rule filed under " + entry.getKey() + " calls itself " + entry.getValue().id());
            }
        }
    }

    /**
     * The key a cached computation is stored under.
     *
     * <p>Covers {@link RulePackLayer#LAW} and {@link RulePackLayer#EXEC} and <b>nothing else</b>, so
     * that seven editorial revisions to the claim catalogue invalidate not one cached figure. That
     * is the whole return on layering the pack.
     *
     * <p>Readable rather than hashed, deliberately. A cache key in a log that says
     * {@code 2026-27|law=2026-27.law.3@sha256:… } lets someone diagnose a miss; an opaque digest
     * does not, and there is nothing secret here to compress away.
     */
    public String computationCacheKey() {
        return taxYear.label() + "|"
                + layers.values().stream()
                        .filter(ref -> ref.layer().affectsComputation())
                        .sorted(Comparator.comparing(ref -> ref.layer().name()))
                        .map(RulePackRef::cacheFragment)
                        .collect(Collectors.joining("|"));
    }

    /** The version of one layer, for a receipt or a support ticket. */
    public RulePackRef layer(RulePackLayer layer) {
        return layers.get(layer);
    }

    /**
     * A rule by id.
     *
     * @throws IllegalArgumentException if the pack has no such rule — a reference the validator
     *     should have rejected at load (invariant I2)
     */
    public RuleSet ruleSet(RuleSetId id) {
        RuleSet set = ruleSets.get(id);
        if (set == null) {
            throw new IllegalArgumentException(
                    "Pack " + taxYear + " has no rule set " + id + "; it holds " + ruleSets.size() + " sets");
        }
        return set;
    }

    /** Every row of {@code sets} the year holds — to recognise a row by its set, never to choose one (D-252). */
    public Set<RuleId> membersOf(Collection<RuleSetId> sets) {
        return sets.stream().flatMap(set -> ruleSet(set).members().stream()).collect(Collectors.toUnmodifiableSet());
    }

    /** Whether any of the rule's versions is written for the regime; {@link #disallows} is the other half of the answer (D-165). */
    public boolean isWrittenFor(RegimeCode regime, RuleId rule) {
        return rule(rule).versions().stream().anyMatch(version -> version.regimes().appliesIn(regime));
    }

    /** Whether a list the regime refers to forbids the rule there. */
    public boolean disallows(RegimeCode regime, RuleId rule) {
        return regimes.get(regime).disallowances().stream().anyMatch(set -> disallowanceSets.get(set).disallows(rule));
    }

    public RuleRow rule(RuleId id) {
        RuleRow row = rules.get(id);
        if (row == null) {
            throw new IllegalArgumentException(
                    "Pack " + taxYear + " has no rule " + id + "; it holds " + rules.size() + " rules");
        }
        return row;
    }

    /**
     * A component by code.
     *
     * @throws IllegalArgumentException if the pack has no such component — a pay line the pack does not define is a pack
     *     defect, refused by name rather than read as null (W-489c C2)
     */
    public ComponentDefinition component(ComponentCode code) {
        ComponentDefinition definition = components.get(code);
        if (definition == null) {
            throw new IllegalArgumentException(
                    "Pack " + taxYear + " has no component " + code + "; it holds " + components.size() + " components");
        }
        return definition;
    }
}
