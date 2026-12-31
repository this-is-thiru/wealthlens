package com.thiru.wealthlens.tax.engine.rules.timeline;

import com.thiru.wealthlens.tax.engine.rules.cap.LeastOf;
import com.thiru.wealthlens.tax.engine.rules.catalogue.ClaimCatalogue;
import com.thiru.wealthlens.tax.engine.rules.catalogue.ClaimCatalogueEntry;
import com.thiru.wealthlens.tax.engine.rules.component.SalaryBaseInclusion;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsParts;
import com.thiru.wealthlens.tax.engine.rules.definition.SttChargeability;
import com.thiru.wealthlens.tax.engine.rules.id.BaseId;
import com.thiru.wealthlens.tax.engine.rules.id.CellCode;
import com.thiru.wealthlens.tax.engine.rules.id.CertificateCode;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.EmployerFundCode;
import com.thiru.wealthlens.tax.engine.rules.id.ItrFormCode;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.ReasonCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.ExplanationJson;
import com.thiru.wealthlens.tax.engine.rules.json.PackJson;
import com.thiru.wealthlens.tax.engine.rules.json.ValueJson;
import com.thiru.wealthlens.tax.engine.rules.pack.Explanation;
import com.thiru.wealthlens.tax.engine.rules.pack.Explanations;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePackRef;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.reason.ReasonCodes;
import com.thiru.wealthlens.tax.engine.rules.regime.ConditionSetId;
import com.thiru.wealthlens.tax.engine.rules.regime.DisallowanceSetId;
import com.thiru.wealthlens.tax.engine.rules.registry.PublicationStatus;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.rules.temporal.Validity;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidationException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Compiles one tax year's rule pack from the {@link Timeline} (D-034, D-054).
 *
 * <p>A year holds every {@code PUBLISHED} version whose validity overlaps it, plus every
 * {@code PUBLISHED} pending-notification version — those have no dates, and invariant I16 needs their
 * interim rule in the pack. A rule left with no version is omitted; a reference to it then fails I2,
 * as it would today. A regime is included when it is in force during the year.
 *
 * <p>A component is projected into the year: its {@code feedsInto} and {@code salaryBaseFor} keep only the rules
 * the year holds, since a pay line outlives a rule the law states for one year only — an entertainment allowance is
 * salary in both years, deductible in one (D-105). That would hide a misspelt rule, so a reference to a rule the
 * timeline states in no year is refused here, before any year is compiled. A component's or fund's {@code liquidity}
 * keeps only the periods that overlap the year (W-238e1).
 *
 * <p>The output is canonical — keys sorted, no whitespace, identities sorted, note fields
 * ({@code _}-prefixed) dropped — so a checksum moves when the law moves and not when a note does.
 */
public final class RulePackCompiler {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String DECLARATIONS = "exec/declarations.json";

    private RulePackCompiler() {
    }

    public static CompiledPack compile(Timeline timeline, TaxYearId taxYear) {
        return compile(timeline, taxYear, regimes(timeline, taxYear));
    }

    /**
     * A year held for capital gains only (W-636): its regimes name no disallowance set, since the year states none. That
     * is safe only while no set, in any year, lists a rule this year holds, so one that does is refused.
     */
    static CompiledPack compileGainsOnly(Timeline timeline, TaxYearId taxYear) {
        ArrayNode regimes = regimes(timeline, taxYear);
        regimes.forEach(regime -> ((ObjectNode) regime).putArray("disallowances"));
        CompiledPack compiled = compile(timeline, taxYear, regimes);
        timeline.disallowanceSetSources().forEach((set, source) -> compiled.ruleChecksums().keySet().stream()
                .filter(rule -> source.contains('"' + rule.value() + '"')).findFirst().ifPresent(rule -> {
                    throw new PackValidationException(taxYear.label() + " is held for capital gains only, but " + set
                            + " disallows its rule " + rule + "; the year must then state the set");
                }));
        return compiled;
    }

    /**
     * A year no law has been made for yet, on what the timeline still holds in force (W-963). The return's questions end with the last
     * shipped year's forms, and rows read their answers, so {@code last}'s questions are asked again.
     */
    static CompiledPack compileAhead(Timeline timeline, TaxYearId last, TaxYearId ahead) {
        CompiledPack compiled = compile(timeline, ahead);
        Map<String, String> files = new HashMap<>(compiled.files());
        files.put(DECLARATIONS, render(object().set("declarations", declarations(timeline, last))));
        return new CompiledPack(ahead, files, compiled.ruleChecksums());
    }

    private static CompiledPack compile(Timeline timeline, TaxYearId taxYear, ArrayNode regimes) {
        requireComponentReferencesOnTheTimeline(timeline);
        Map<RuleId, String> ruleChecksums = new HashMap<>();
        ArrayNode rules = MAPPER.createArrayNode();
        for (RuleId id : sorted(timeline.rules().keySet(), RuleId::value)) {
            List<Integer> kept = versionsIn(timeline.rules().get(id), taxYear);
            if (kept.isEmpty()) {
                continue;
            }
            JsonNode rule = canonical(withVersions(MAPPER.readTree(timeline.ruleSources().get(id)), kept));
            rules.add(rule);
            ruleChecksums.put(id, RulePackRef.checksumOf(MAPPER.writeValueAsString(rule)));
        }
        ArrayNode disallowanceSets = disallowanceSets(timeline, taxYear);
        ArrayNode conditionSets = conditionSets(timeline, taxYear);
        ArrayNode components = components(timeline, taxYear, ruleChecksums.keySet());
        ArrayNode funds = funds(timeline, taxYear, ruleChecksums.keySet());
        ArrayNode declarations = declarations(timeline, taxYear);
        ArrayNode nodes = nodes(timeline);

        Map<String, String> files = new HashMap<>();
        ObjectNode rates = object().set("rules", rules);
        timeline.ruleSets().ifPresent(sets -> rates.set("ruleSets", MAPPER.readTree(sets).path("ruleSets")));
        files.put("law/rates.json", render(rates));
        files.put("law/regimes.json", render(object()
                .<ObjectNode>set("regimes", regimes)
                .<ObjectNode>set("disallowanceSets", disallowanceSets)
                .set("conditionSets", conditionSets)));
        files.put("exec/pipelines.json", render(object().set("nodes", nodes)));
        files.put("exec/components.json", render(object().set("components", components)));
        files.put("exec/funds.json", render(object().set("funds", funds)));
        files.put(DECLARATIONS, render(object().set("declarations", declarations)));
        ObjectNode forms = object();
        if (!timeline.itrCellSources().isEmpty()) {
            // Written only once a cell exists, so a pack with none compiles as it did before W-092
            forms.set("cells", itrCells(timeline));
        }
        ArrayNode certificates = certificates(timeline, taxYear);
        if (!certificates.isEmpty()) {
            // Written only once the year has one, so a year with none compiles as it did before W-126a
            forms.set("certificates", certificates);
        }
        files.put("forms/itr-forms.json", render(forms.set("forms", itrForms(timeline, taxYear))));
        files.put("content/explanations.json", render(explanations(timeline, taxYear, ruleChecksums.keySet())));
        files.put(ClaimCatalogue.FILE, render(claimCatalogue(timeline, taxYear, ruleChecksums.keySet())));
        return new CompiledPack(taxYear, files, ruleChecksums);
    }

    /**
     * The year's claim catalogue, once the whole catalogue is checked (W-117a): the entries whose lead rule it holds,
     * each covering only the rules it holds (W-117b), so a pack names no rule it does not carry; and each whole (W-118
     * C2a) — its section's plain name and summary beside it, and the year's figure for every placeholder its texts name.
     */
    private static ObjectNode claimCatalogue(Timeline timeline, TaxYearId taxYear, Set<RuleId> yearsRules) {
        ClaimCatalogue catalogue = ClaimCatalogue.of(timeline);
        catalogue.verify(timeline);
        Map<String, JsonNode> byRule = new TreeMap<>();
        timeline.claimCatalogue().ifPresent(source -> MAPPER.readTree(source).path("entries")
                .forEach(entry -> byRule.put(entry.path("rule").asText(), entry)));
        Map<String, ClaimCatalogueEntry> parsed = new TreeMap<>();
        catalogue.entries().forEach(entry -> parsed.put(entry.rule().value(), entry));
        ArrayNode kept = MAPPER.createArrayNode();
        byRule.forEach((rule, entry) -> {
            if (yearsRules.contains(new RuleId(rule))) {
                ObjectNode copy = (ObjectNode) entry.deepCopy();
                JsonNode section = MAPPER.readTree(timeline.sections().get(entry.path("section").asString()));
                String plainName = section.path("plainName").asString();
                String summary = section.path("summary").asString();
                copy.put("plainName", plainName);
                copy.put("summary", summary);
                // The section's text is filled like the claim's, so its placeholders are figures of the year too (W-489c C1)
                Set<String> placeholders = new TreeSet<>(ClaimCatalogue.placeholdersOf(parsed.get(rule)));
                placeholders.addAll(ClaimCatalogue.placeholdersIn(plainName, summary));
                copy.set("figures", figures(timeline, taxYear, placeholders));
                for (String field : List.of("covers", "allowedBy")) {
                    if (copy.has(field)) {
                        ArrayNode ofTheYear = copy.putArray(field);
                        entry.path(field).forEach(id -> {
                            if (yearsRules.contains(new RuleId(id.asString()))) {
                                ofTheYear.add(id);
                            }
                        });
                    }
                }
                kept.add(copy);
            }
        });
        return object().set("entries", kept);
    }

    /**
     * Each placeholder's figure for the year: the field's value in the rule's versions the year holds, which must be one
     * value — a figure that changes within the year, or a rule the year does not hold, has no one figure to show.
     */
    private static ObjectNode figures(Timeline timeline, TaxYearId taxYear, Set<String> placeholders) {
        ObjectNode figures = object();
        for (String placeholder : placeholders) {
            int dot = placeholder.indexOf('.');
            RuleId rule = new RuleId(placeholder.substring(0, dot));
            String field = placeholder.substring(dot + 1);
            JsonNode versions = MAPPER.readTree(timeline.ruleSources().get(rule)).path("versions");
            Set<String> values = new TreeSet<>();
            versionsIn(timeline.rules().get(rule), taxYear)
                    .forEach(index -> ClaimCatalogue.amountField(versions.get(index), field).ifPresent(values::add));
            if (values.size() != 1) {
                throw new PackValidationException(ClaimCatalogue.FILE + " names " + placeholder + ", which "
                        + taxYear.label() + " gives as " + values + "; a claim's figure must be one value for the year");
            }
            figures.put(placeholder, values.iterator().next());
        }
        return figures;
    }

    /**
     * The year's explanations: those of the rules it holds, each keeping the sentences for the limits its versions in the
     * year name, with the shared sentence (W-116, D-671). One file serves every year and a limit can be one year's alone,
     * so a limit is checked against the rule's versions in every year: a rule or a limit the timeline names nowhere is
     * refused here, as a component's misspelt rule is.
     */
    private static ObjectNode explanations(Timeline timeline, TaxYearId taxYear, Set<RuleId> yearsRules) {
        ObjectNode content = object();
        ArrayNode kept = MAPPER.createArrayNode();
        timeline.explanations().ifPresent(source -> {
            JsonNode file = MAPPER.readTree(source);
            Map.Entry<Explanations, Map<RuleId, String>> read = PackJson.readWhole(Map.of("content/explanations.json", file),
                    () -> Map.entry(ExplanationJson.explanations(file, "content/explanations.json"),
                            ExplanationJson.notALine(file, "content/explanations.json")));
            Explanations explanations = read.getKey();
            explanations.otherLimits().ifPresent(sentence -> content.put("otherLimits", sentence));
            requireListedRulesUnexplained(timeline, explanations, read.getValue());
            for (RuleId rule : sorted(explanations.byRule().keySet(), RuleId::value)) {
                RuleRow row = timeline.rules().get(rule);
                if (row == null) {
                    throw new PackValidationException("content/explanations.json explains " + rule
                            + ", which the timeline states in no year");
                }
                Explanation explanation = explanations.byRule().get(rule);
                Set<String> everyYear = limits(row, IntStream.range(0, row.versions().size()).boxed().toList());
                explanation.byLimit().keySet().stream().filter(limit -> !everyYear.contains(limit)).findFirst()
                        .ifPresent(limit -> {
                            throw new PackValidationException("content/explanations.json explains " + rule + " by \""
                                    + limit + "\", a limit its least-of names in no year; it names " + everyYear);
                        });
                if (yearsRules.contains(rule)) {
                    Set<String> inYear = limits(row, versionsIn(row, taxYear));
                    ObjectNode byLimit = object();
                    explanation.byLimit().forEach((limit, sentence) -> {
                        if (inYear.contains(limit)) {
                            byLimit.put(limit, sentence);
                        }
                    });
                    kept.add(canonical(object().put("rule", rule.value()).put("name", explanation.name())
                            .put("what", explanation.what()).set("byLimit", byLimit)));
                }
            }
            requireEveryReasonAndRegimeWorded(timeline, explanations);
            requireEveryHeadAndPartWorded(timeline, explanations);
            requireEverySttStateWorded(timeline, explanations);
            requireEveryLeverRaisesALimit(timeline, explanations);
            content.set("reasons", reasons(explanations));
            content.set("headroom", words(explanations.headroom(), BaseId::value));
            content.set("evidence", words(explanations.sentences().evidence(), Function.identity()));
            content.set("claims", words(explanations.sentences().claims(), Function.identity()));
            content.set("report", words(explanations.sentences().report(), Function.identity()));
            content.set("computation", words(explanations.sentences().computation(), Function.identity()));
            content.set("terms", object().<ObjectNode>set("regime", regimeTerms(timeline, taxYear, explanations))
                    .<ObjectNode>set("head", words(explanations.headTerms(), HeadCode::name))
                    .<ObjectNode>set("capitalGainsPart", words(explanations.partTerms(), CapitalGainsPart::value))
                    .set("sttState", words(explanations.sttStateTerms(), Function.identity())));
        });
        return content.set("explanations", kept);
    }

    /**
     * Refuses a rule {@code notALine} lists that the timeline states in no year, or one it also explains: a listed rule
     * is one that names no trace line, so it cannot have a sentence too (W-325d, D-672 C2a). The list is copied into no
     * year's pack; nothing at run time reads it.
     */
    private static void requireListedRulesUnexplained(Timeline timeline, Explanations explanations,
            Map<RuleId, String> notALine) {
        for (RuleId rule : sorted(notALine.keySet(), RuleId::value)) {
            if (!timeline.rules().containsKey(rule)) {
                throw new PackValidationException("content/explanations.json lists " + rule
                        + " in notALine, which the timeline states in no year");
            }
            if (explanations.byRule().containsKey(rule)) {
                throw new PackValidationException("content/explanations.json both explains " + rule
                        + " and lists it in notALine; a rule is one or the other");
            }
        }
    }

    /**
     * Refuses a reason code the engine publishes with no sentence, and a regime of the timeline with no word, or a word
     * for a regime it does not hold (W-327a, D-678): once the content words reasons, every line that carries one reads
     * in words. A timeline with no content file explains nothing and is not checked.
     */
    private static void requireEveryReasonAndRegimeWorded(Timeline timeline, Explanations explanations) {
        for (ReasonCode code : sorted(ReasonCodes.FACTS.keySet(), ReasonCode::value)) {
            if (!explanations.reasons().containsKey(code)) {
                throw new PackValidationException("content/explanations.json words no reason " + code
                        + ", which the engine publishes");
            }
        }
        for (RegimeCode regime : sorted(timeline.regimes().keySet(), RegimeCode::value)) {
            if (!explanations.regimeTerms().containsKey(regime)) {
                throw new PackValidationException("content/explanations.json has no term for the regime " + regime);
            }
        }
        for (RegimeCode regime : sorted(explanations.regimeTerms().keySet(), RegimeCode::value)) {
            if (!timeline.regimes().containsKey(regime)) {
                throw new PackValidationException("content/explanations.json has a term for " + regime
                        + ", which the timeline states in no year");
            }
        }
    }

    /**
     * Refuses a head of income with no word, and a capital-gains part some year's {@code CG-PARTS} declares with no word, or
     * a word for a part none declares (W-327d1, D-687): parts are data (D-309), so a new one asks for its word here.
     */
    private static void requireEveryHeadAndPartWorded(Timeline timeline, Explanations explanations) {
        for (HeadCode head : HeadCode.values()) {
            if (!explanations.headTerms().containsKey(head)) {
                throw new PackValidationException("content/explanations.json has no term for the head " + head);
            }
        }
        Set<CapitalGainsPart> declared = new TreeSet<>(Comparator.comparing(CapitalGainsPart::value));
        timeline.rules().values().forEach(row -> row.versions().forEach(version -> version.definition()
                .filter(CapitalGainsParts.class::isInstance).map(CapitalGainsParts.class::cast)
                .ifPresent(parts -> parts.parts().forEach(part -> declared.add(part.part())))));
        for (CapitalGainsPart part : declared) {
            if (!explanations.partTerms().containsKey(part)) {
                throw new PackValidationException("content/explanations.json has no term for the capital-gains part "
                        + part.value());
            }
        }
        for (CapitalGainsPart part : sorted(explanations.partTerms().keySet(), CapitalGainsPart::value)) {
            if (!declared.contains(part)) {
                throw new PackValidationException("content/explanations.json has a term for " + part.value()
                        + ", a part no year's CG-PARTS declares");
            }
        }
    }

    /**
     * Refuses an STT state some row of {@code RS-STT-CHARGEABLE} names with no word, and a word for a state no row names
     * (W-327d2, D-688): states are data (D-298), so a new one asks for its word here.
     */
    private static void requireEverySttStateWorded(Timeline timeline, Explanations explanations) {
        Set<String> named = new TreeSet<>();
        timeline.rules().values().forEach(row -> row.versions().forEach(version -> version.definition()
                .filter(SttChargeability.class::isInstance).map(SttChargeability.class::cast)
                .ifPresent(chargeability -> named.add(chargeability.code()))));
        for (String state : named) {
            if (!explanations.sttStateTerms().containsKey(state)) {
                throw new PackValidationException("content/explanations.json has no term for the STT state " + state);
            }
        }
        for (String state : new TreeSet<>(explanations.sttStateTerms().keySet())) {
            if (!named.contains(state)) {
                throw new PackValidationException("content/explanations.json has a term for " + state
                        + ", an STT state no row of RS-STT-CHARGEABLE names");
            }
        }
    }

    /**
     * Refuses a headroom sentence for an input no shipped least-of limb could be raised by (W-326b, D-697): it would
     * never be said, and a misspelt input would hide behind it.
     */
    private static void requireEveryLeverRaisesALimit(Timeline timeline, Explanations explanations) {
        Set<BaseId> raising = new TreeSet<>(Comparator.comparing(BaseId::value));
        timeline.rules().values().forEach(row -> row.versions().forEach(version -> version.cap()
                .filter(LeastOf.class::isInstance).map(LeastOf.class::cast)
                .ifPresent(least -> least.limbs().forEach(limb -> limb.shape().raisingInput().ifPresent(raising::add)))));
        for (BaseId input : sorted(explanations.headroom().keySet(), BaseId::value)) {
            if (!raising.contains(input)) {
                throw new PackValidationException("content/explanations.json has a headroom sentence for "
                        + input.value() + ", which no year's least-of limb is raised by");
            }
        }
    }

    /** A term map as JSON, in code order. */
    private static <K> ObjectNode words(Map<K, String> terms, Function<K, String> code) {
        ObjectNode words = object();
        sorted(terms.keySet(), code).forEach(key -> words.put(code.apply(key), terms.get(key)));
        return words;
    }

    /** Every reason's sentence, by code. */
    private static ArrayNode reasons(Explanations explanations) {
        ArrayNode reasons = MAPPER.createArrayNode();
        for (ReasonCode code : sorted(explanations.reasons().keySet(), ReasonCode::value)) {
            reasons.add(object().put("code", code.value()).put("why", explanations.reasons().get(code)));
        }
        return reasons;
    }

    /** The words for the regimes in force at some time in the year. */
    private static ObjectNode regimeTerms(Timeline timeline, TaxYearId taxYear, Explanations explanations) {
        ObjectNode terms = object();
        for (RegimeCode regime : sorted(explanations.regimeTerms().keySet(), RegimeCode::value)) {
            if (timeline.regimes().get(regime).lifecycle().inForceWindow().overlapsTaxYear(taxYear)) {
                terms.put(regime.value(), explanations.regimeTerms().get(regime));
            }
        }
        return terms;
    }

    /** The limit names of the rule's least-of in the versions given. */
    private static Set<String> limits(RuleRow row, List<Integer> versions) {
        Set<String> limits = new TreeSet<>();
        for (int index : versions) {
            row.versions().get(index).cap().filter(LeastOf.class::isInstance).map(LeastOf.class::cast)
                    .ifPresent(cap -> cap.limbs().forEach(limb -> limits.add(limb.name())));
        }
        return limits;
    }

    /** The regimes in force at some time in the year, each with the election version for the year. */
    private static ArrayNode regimes(Timeline timeline, TaxYearId taxYear) {
        ArrayNode regimes = MAPPER.createArrayNode();
        for (RegimeCode code : sorted(timeline.regimes().keySet(), RegimeCode::value)) {
            if (timeline.regimes().get(code).lifecycle().inForceWindow().overlapsTaxYear(taxYear)) {
                regimes.add(RegimeElections.forTaxYear(MAPPER.readTree(timeline.regimeSources().get(code)), taxYear,
                        "law/regimes/" + code.value() + ".json"));
            }
        }
        return regimes;
    }

    /** Each disallowance set's version for the year, where it has one. */
    private static ArrayNode disallowanceSets(Timeline timeline, TaxYearId taxYear) {
        ArrayNode disallowanceSets = MAPPER.createArrayNode();
        for (DisallowanceSetId id : sorted(timeline.disallowanceSetSources().keySet(), DisallowanceSetId::value)) {
            SetVersions.forTaxYear(MAPPER.readTree(timeline.disallowanceSetSources().get(id)), taxYear,
                    "law/disallowances/" + id.value() + ".json").ifPresent(disallowanceSets::add);
        }
        return disallowanceSets;
    }

    /** Every cell the forms' schedules may place, defined once (W-092 C2a); a cell has no year of its own. */
    private static ArrayNode itrCells(Timeline timeline) {
        ArrayNode cells = MAPPER.createArrayNode();
        sorted(timeline.itrCellSources().keySet(), CellCode::value)
                .forEach(code -> cells.add(canonical(MAPPER.readTree(timeline.itrCellSources().get(code)))));
        return cells;
    }

    /** The return forms in force in the year, each as its year's version (W-090b, D-521 C3a). */
    private static ArrayNode itrForms(Timeline timeline, TaxYearId taxYear) {
        ArrayNode forms = MAPPER.createArrayNode();
        for (ItrFormCode code : sorted(timeline.itrFormSources().keySet(), ItrFormCode::value)) {
            SetVersions.forTaxYear(MAPPER.readTree(timeline.itrFormSources().get(code)), taxYear,
                    "forms/itr-forms/" + code.value() + ".json").ifPresent(forms::add);
        }
        return forms;
    }

    /** The certificates in force in the year, each as its year's version (W-126a). */
    private static ArrayNode certificates(Timeline timeline, TaxYearId taxYear) {
        ArrayNode certificates = MAPPER.createArrayNode();
        for (CertificateCode code : sorted(timeline.certificateSources().keySet(), CertificateCode::value)) {
            SetVersions.forTaxYear(MAPPER.readTree(timeline.certificateSources().get(code)), taxYear,
                    "forms/certificates/" + code.value() + ".json").ifPresent(certificates::add);
        }
        return certificates;
    }

    /** The eligibility condition sets in force in the year, each as its year's version (W-244). */
    private static ArrayNode conditionSets(Timeline timeline, TaxYearId taxYear) {
        ArrayNode conditionSets = MAPPER.createArrayNode();
        for (ConditionSetId id : sorted(timeline.conditionSetSources().keySet(), ConditionSetId::value)) {
            SetVersions.forTaxYear(MAPPER.readTree(timeline.conditionSetSources().get(id)), taxYear,
                    "law/condition-sets/" + id.value() + ".json").ifPresent(conditionSets::add);
        }
        return conditionSets;
    }

    /** The components live on any day of the year (W-489b), each projected onto the rules the year's pack holds. */
    private static ArrayNode components(Timeline timeline, TaxYearId taxYear, Set<RuleId> rules) {
        ArrayNode components = MAPPER.createArrayNode();
        for (ComponentCode code : sorted(timeline.components().keySet(), ComponentCode::value)) {
            if (timeline.components().get(code).lifecycle().isLiveIn(taxYear)) {
                components.add(canonical(liquidityIn(projected(MAPPER.readTree(timeline.componentSources().get(code)),
                        rules), taxYear)));
            }
        }
        return components;
    }

    /** The employer funds valid on any day of the year (W-489b), each projected onto the rules the year's pack holds (W-238e). */
    private static ArrayNode funds(Timeline timeline, TaxYearId taxYear, Set<RuleId> rules) {
        ArrayNode funds = MAPPER.createArrayNode();
        for (EmployerFundCode code : sorted(timeline.funds().keySet(), EmployerFundCode::value)) {
            if (timeline.funds().get(code).validity().overlapsTaxYear(taxYear)) {
                ObjectNode fund = (ObjectNode) MAPPER.readTree(timeline.fundSources().get(code));
                funds.add(canonical(liquidityIn(fund.set("feedsInto", held(fund.path("feedsInto"), rules)), taxYear)));
            }
        }
        return funds;
    }

    /**
     * The declarations the law asks at any time in the year (W-090a1): a question added or dropped mid-year is still
     * one the year's return can ask, so a row is kept where its validity overlaps the year, not only where it covers it.
     */
    private static ArrayNode declarations(Timeline timeline, TaxYearId taxYear) {
        ArrayNode declarations = MAPPER.createArrayNode();
        for (DeclarationCode code : sorted(timeline.declarations().keySet(), DeclarationCode::value)) {
            if (timeline.declarations().get(code).validity().overlapsTaxYear(taxYear)) {
                declarations.add(canonical(MAPPER.readTree(timeline.declarationSources().get(code))));
            }
        }
        return declarations;
    }

    private static ArrayNode nodes(Timeline timeline) {
        ArrayNode nodes = MAPPER.createArrayNode();
        sorted(timeline.pipelineNodes().keySet(), NodeId::value)
                .forEach(id -> nodes.add(MAPPER.readTree(timeline.pipelineNodes().get(id))));
        return nodes;
    }

    private static void requireComponentReferencesOnTheTimeline(Timeline timeline) {
        Set<String> problems = new TreeSet<>();
        timeline.components().values().forEach(component -> {
            Stream.concat(component.feedsInto().stream(),
                            component.salaryBaseFor().stream().map(SalaryBaseInclusion::rule))
                    .filter(rule -> !timeline.rules().containsKey(rule))
                    .forEach(rule -> problems.add("component " + component.code() + " names " + rule
                            + ", which the timeline states in no year"));
        });
        timeline.funds().values().forEach(fund -> fund.feedsInto().stream()
                .filter(rule -> !timeline.rules().containsKey(rule))
                .forEach(rule -> problems.add("employer fund " + fund.code() + " names " + rule
                        + ", which the timeline states in no year")));
        if (!problems.isEmpty()) {
            throw new PackValidationException(String.join("; ", problems));
        }
    }

    /** The component as the year sees it: references to rules the year does not hold are dropped. */
    private static JsonNode projected(JsonNode component, Set<RuleId> held) {
        ObjectNode copy = (ObjectNode) component.deepCopy();
        ArrayNode feeds = held(component.path("feedsInto"), held);
        ArrayNode bases = MAPPER.createArrayNode();
        component.path("salaryBaseFor").forEach(inclusion -> {
            if (held.contains(new RuleId(inclusion.path("rule").asString()))) {
                bases.add(inclusion);
            }
        });
        copy.set("feedsInto", feeds);
        copy.set("salaryBaseFor", bases);
        return copy;
    }

    /**
     * The row as the year sees its liquidity (W-238e1): only the terms and the unstated periods that overlap the year,
     * since a term the regulator replaced mid-year belongs to both years it touches and to no other.
     */
    private static JsonNode liquidityIn(JsonNode row, TaxYearId taxYear) {
        if (!row.path("liquidity").isObject()) {
            return row;
        }
        ObjectNode copy = (ObjectNode) row.deepCopy();
        ObjectNode liquidity = (ObjectNode) copy.get("liquidity");
        for (String periods : List.of("terms", "unstated")) {
            ArrayNode kept = MAPPER.createArrayNode();
            liquidity.path(periods).forEach(period -> {
                if (ValueJson.dateRange(period.path("validity"), "liquidity." + periods).overlapsTaxYear(taxYear)) {
                    kept.add(period);
                }
            });
            liquidity.set(periods, kept);
        }
        return copy;
    }

    /** The rule ids in {@code rules} the year's pack holds, in their own order. */
    private static ArrayNode held(JsonNode rules, Set<RuleId> held) {
        ArrayNode kept = MAPPER.createArrayNode();
        rules.forEach(rule -> {
            if (held.contains(new RuleId(rule.asString()))) {
                kept.add(rule);
            }
        });
        return kept;
    }

    /** The positions, in the rule's own order, of the versions this year's pack holds. */
    private static List<Integer> versionsIn(RuleRow row, TaxYearId taxYear) {
        List<Integer> kept = new ArrayList<>();
        for (int i = 0; i < row.versions().size(); i++) {
            RuleVersion version = row.versions().get(i);
            boolean published = version.publicationStatus() == PublicationStatus.PUBLISHED;
            boolean pending = version.validity() instanceof Validity.PendingNotification;
            boolean inYear = version.validity().window().map(w -> w.overlapsTaxYear(taxYear)).orElse(false);
            if (published && (pending || inYear)) {
                kept.add(i);
            }
        }
        return kept;
    }

    private static JsonNode withVersions(JsonNode rule, List<Integer> kept) {
        ArrayNode versions = MAPPER.createArrayNode();
        kept.forEach(i -> versions.add(rule.path("versions").get(i)));
        return ((ObjectNode) rule).set("versions", versions);
    }

    /** Identifiers are not {@code Comparable}; a pack orders them by their text. */
    private static <T> List<T> sorted(Collection<T> ids, Function<T, String> text) {
        return ids.stream().sorted(Comparator.comparing(text)).toList();
    }

    /** Keys sorted, note fields dropped, arrays in their own order. */
    static JsonNode canonical(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = object();
            new TreeSet<>(node.propertyNames()).stream()
                    .filter(name -> !name.startsWith("_"))
                    .forEach(name -> sorted.set(name, canonical(node.get(name))));
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode copy = MAPPER.createArrayNode();
            node.forEach(element -> copy.add(canonical(element)));
            return copy;
        }
        return node;
    }

    static String render(JsonNode node) {
        return MAPPER.writeValueAsString(canonical(node));
    }

    private static ObjectNode object() {
        return MAPPER.createObjectNode();
    }
}
