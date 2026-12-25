package com.thiru.wealthlens.tax.engine.rules.validate;

import com.thiru.wealthlens.tax.engine.rules.cap.AggregateWithCeiling;
import com.thiru.wealthlens.tax.engine.rules.component.ComponentDefinition;
import com.thiru.wealthlens.tax.engine.rules.condition.AllOf;
import com.thiru.wealthlens.tax.engine.rules.condition.AnyOf;
import com.thiru.wealthlens.tax.engine.rules.condition.Condition;
import com.thiru.wealthlens.tax.engine.rules.condition.HasIncomeUnderHead;
import com.thiru.wealthlens.tax.engine.rules.condition.Not;
import com.thiru.wealthlens.tax.engine.rules.condition.PersonType;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.definition.DisallowanceBasis;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleSetId;
import com.thiru.wealthlens.tax.engine.rules.pack.ConditionSet;
import com.thiru.wealthlens.tax.engine.rules.pack.DisallowanceSet;
import com.thiru.wealthlens.tax.engine.rules.pack.MidYearCombination;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleSelection;
import com.thiru.wealthlens.tax.engine.rules.regime.ConditionSetId;
import com.thiru.wealthlens.tax.engine.rules.regime.DisallowanceSetId;
import com.thiru.wealthlens.tax.engine.rules.regime.RegimeSpec;
import com.thiru.wealthlens.tax.engine.rules.registry.Provenance;
import com.thiru.wealthlens.tax.engine.rules.registry.VerificationLevel;
import com.thiru.wealthlens.tax.engine.rules.temporal.AmendmentRef;
import com.thiru.wealthlens.tax.engine.rules.temporal.DateRange;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalAxis;
import com.thiru.wealthlens.tax.engine.rules.temporal.Validity;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Refuses a pack whose internal references do not resolve.
 *
 * <p>Every check here answers the same question: does this pack mean what it says? A rule naming a
 * component that does not exist, a regime pointing at a disallowance set nobody wrote, two regimes
 * both claiming to be the default — none of these throws while a pack is read unless something looks. They
 * produce a plausible number instead, and the first person to notice is a taxpayer. So the app looks: every
 * shipped year is validated as {@code ShippedRulePacks} compiles it at startup (W-393c), and the build does the same.
 *
 * <p><b>All failures are reported together.</b> A pack author fixing one reference at a time, one
 * startup at a time, is a bad afternoon; the list is what makes a correction a single edit.
 *
 * <h2>What is checked elsewhere, and why not here</h2>
 *
 * <table>
 *   <caption>invariants I1–I7</caption>
 *   <tr><th>I1</th><td>enforced by {@code Provenance}'s constructor — an unverified row without a
 *       {@code whatToCheck} cannot be built, so a check here would be unreachable</td></tr>
 *   <tr><th>I4</th><td>enforced by the provider, which hashes the bytes it read. Re-hashing here
 *       would mean two places to keep in step</td></tr>
 *   <tr><th>I3</th><td><b>not yet checkable.</b> Reachability is "evaluated by some node", and the
 *       node-to-rule mapping lives in the engine, not the pack. A pack-only version would count a
 *       rule as reachable because a component mentions it, passing exactly the dead rule O-19
 *       describes</td></tr>
 * </table>
 */
public final class PackValidator {

    private PackValidator() {
    }

    /**
     * @throws PackValidationException listing every violation found, not just the first
     */
    public static void validate(RulePack pack) {
        List<String> problems = new ArrayList<>();

        checkRuleReferencesResolve(pack, problems);       // I2, generalised
        checkExactlyOneDefaultPerPersonType(pack, problems);  // I5
        checkRegimeSetReferencesResolve(pack, problems);  // I6
        checkSetBasesNameTheirSets(pack, problems);       // D-165
        checkComponentReferencesResolve(pack, problems);  // I7
        checkYearIsCoveredWithoutGapOrOverlap(pack, problems);  // I13
        checkMidYearChangesAreDeclared(pack, problems);          // I14
        checkVerificationFollowsPublication(pack, problems);     // W-139
        checkHasIncomeUnderHeadIsNotInALawRow(pack, problems);   // C-4
        checkRequiredRuleSetsHoldARow(pack, problems);           // D-252
        checkEveryRuleIsReached(pack, problems);                 // D-252
        CapitalGainsPartReferences.check(pack, problems);        // D-309
        EmployerFundReferences.check(pack, problems);            // W-238e
        DeclarationReferences.check(pack, problems);             // W-090a1
        ItrFormReferences.check(pack, problems);                 // W-090b
        ItrFormCoverage.check(pack, problems);                   // I19, I20 (W-090c2)
        ItrScheduleReferences.check(pack, problems);             // I21 (W-092)
        ReturnFactReferences.check(pack, problems);              // W-090c1b1
        LiquidityCoverage.check(pack, problems);                 // W-238e1

        if (!problems.isEmpty()) {
            throw new PackValidationException(
                    "Pack " + pack.taxYear().label() + " has " + problems.size()
                            + " unresolved reference(s):\n  - " + String.join("\n  - ", problems));
        }
    }

    /**
     * A year held for capital gains only (W-636): its days are covered, its mid-year changes declared, and it holds a row
     * of every set a gain cannot do without. A rule of any other set is refused: it would say the year holds law that
     * nothing checks as a whole.
     *
     * @throws PackValidationException listing every violation found, not just the first
     */
    public static void validateGainsOnly(RulePack pack, Set<RuleSetId> gainsRuleSets) {
        List<String> problems = new ArrayList<>();
        checkExactlyOneDefaultPerPersonType(pack, problems);
        checkYearIsCoveredWithoutGapOrOverlap(pack, problems);
        checkMidYearChangesAreDeclared(pack, problems);
        checkVerificationFollowsPublication(pack, problems);
        CapitalGainsPartReferences.check(pack, problems);
        pack.ruleSets().values().stream().filter(set -> gainsRuleSets.contains(set.id()))
                .filter(set -> set.selection() == RuleSelection.EXACTLY_ONE && set.members().isEmpty())
                .map(set -> "rule set " + set.id() + " takes exactly one row, and " + pack.taxYear().label() + " holds none of its rows")
                .sorted().forEach(problems::add);
        Set<RuleId> read = new LinkedHashSet<>(pack.membersOf(gainsRuleSets));
        pack.rules().keySet().stream().filter(rule -> !read.contains(rule))
                .map(rule -> "rule " + rule + " is not one a capital gain reads, and " + pack.taxYear().label() + " is held for capital gains only")
                .sorted().forEach(problems::add);
        if (!problems.isEmpty()) {
            throw new PackValidationException("Pack " + pack.taxYear().label() + ", held for capital gains only, has "
                    + problems.size() + " problem(s):\n  - " + String.join("\n  - ", problems));
        }
    }

    /**
     * D-252 — a row is reached one of two ways, and a row in neither would be dead and silent about it: a node
     * reaches it as a member of the set it names, and an explanation reaches a basis row through the set resting on
     * it ({@link DisallowanceSet#basis()}, {@link ConditionSet#basis()}) — a basis row defines no amount, so no node
     * evaluates it (W-198).
     */
    private static void checkEveryRuleIsReached(RulePack pack, List<String> problems) {
        Set<RuleId> reached = new LinkedHashSet<>(pack.membersOf(pack.ruleSets().keySet()));
        pack.disallowanceSets().values().forEach(set -> reached.add(set.basis()));
        pack.conditionSets().values().forEach(set -> reached.add(set.basis()));
        pack.rules().keySet().stream()
                .filter(rule -> !reached.contains(rule))
                .map(rule -> "rule " + rule + " names no rule set and is no set's basis; a node reaches a row"
                        + " through its set, an explanation through the set's basis")
                .sorted()
                .forEach(problems::add);
    }

    /**
     * D-252 — a set that takes exactly one row holds one in this year: a node reads it unconditionally, so an empty
     * one would fail at the first computation rather than here. A provision of one year only is {@code AT_MOST_ONE}.
     */
    private static void checkRequiredRuleSetsHoldARow(RulePack pack, List<String> problems) {
        pack.ruleSets().values().stream()
                .filter(set -> set.selection() == RuleSelection.EXACTLY_ONE && set.members().isEmpty())
                .map(set -> "rule set " + set.id() + " takes exactly one row, and " + pack.taxYear().label()
                        + " holds none of its rows")
                .sorted()
                .forEach(problems::add);
    }

    /**
     * I2 — every {@code RuleId} the pack mentions exists in it.
     *
     * <p>{@code 02-TECH-SPEC.md} words this as "every {@code RuleId} a pipeline references", but a
     * pipeline holds node ids and the node-to-rule mapping is engine-side. This is the stronger
     * property the pack can actually check: every rule reference anywhere resolves.
     */
    private static void checkRuleReferencesResolve(RulePack pack, List<String> problems) {
        Set<RuleId> known = pack.rules().keySet();

        for (RegimeSpec regime : pack.regimes().values()) {
            require(known, regime.rateTable(), "regime " + regime.code() + " rate table", problems);
        }
        for (ComponentDefinition component : pack.components().values()) {
            component.feedsInto().forEach(
                    rule -> require(known, rule, "component " + component.code() + " feedsInto", problems));
            component.salaryBaseFor().forEach(inclusion -> require(
                    known, inclusion.rule(), "component " + component.code() + " salaryBaseFor", problems));
        }
        for (DisallowanceSet set : pack.disallowanceSets().values()) {
            require(known, set.basis(), "disallowance set " + set.id() + " basis", problems);
            set.disallowedRules().forEach(
                    rule -> require(known, rule, "disallowance set " + set.id(), problems));
        }
        for (ConditionSet set : pack.conditionSets().values()) {
            require(known, set.basis(), "condition set " + set.id() + " basis", problems);
        }
        for (Map.Entry<RuleId, RuleRow> entry : pack.rules().entrySet()) {
            for (RuleVersion version : entry.getValue().versions()) {
                if (version.validity() instanceof Validity.PendingNotification pending) {
                    require(
                            known,
                            pending.interimRule(),
                            "rule " + entry.getKey() + " interim rule while unnotified",
                            problems);
                }
                version.relief().ifPresent(relief -> relief.excludedSpecialRates().forEach(
                        excluded -> require(
                                known,
                                excluded,
                                "rule " + entry.getKey() + " relief excludedSpecialRates",
                                problems)));
            }
        }
    }

    /**
     * I5 — exactly one default regime per person type the pack serves, among regimes applicable
     * that year.
     *
     * <p>Counted over <b>applicable</b> regimes only, because a lapsed regime that was once the
     * default must not make a live year look ambiguous. Two defaults means the engine picks one
     * arbitrarily; none means a taxpayer who elects nothing has no regime at all.
     *
     * <p>Only person types some regime in the pack names are counted (D-062): a pack that serves
     * no HUF owes an HUF no default, and one that names HUFs anywhere does. Named by any regime,
     * not only an applicable one, so a year whose regimes have all lapsed is still refused. Handed
     * an assessee type its pack does not serve, regime selection must refuse rather than pick.
     */
    private static void checkExactlyOneDefaultPerPersonType(RulePack pack, List<String> problems) {
        Set<PersonType> served = new TreeSet<>();
        pack.regimes().values().forEach(regime -> served.addAll(regime.appliesTo()));
        for (PersonType personType : served) {
            Set<RegimeCode> defaults = new LinkedHashSet<>();
            for (RegimeSpec regime : pack.regimes().values()) {
                if (regime.isDefault()
                        && regime.appliesTo().contains(personType)
                        && regime.lifecycle().applicable(pack.taxYear())) {
                    defaults.add(regime.code());
                }
            }
            if (defaults.size() > 1) {
                problems.add(
                        personType + " has " + defaults.size() + " default regimes ("
                                + new TreeSet<>(defaults.stream().map(RegimeCode::value).toList())
                                + "); the engine would pick one arbitrarily");
            } else if (defaults.isEmpty()) {
                problems.add(
                        personType + " has no default regime; a taxpayer who elects nothing would"
                                + " have no regime at all");
            }
        }
    }

    /** I6 — every disallowance and condition set a regime names exists. */
    private static void checkRegimeSetReferencesResolve(RulePack pack, List<String> problems) {
        Set<DisallowanceSetId> knownDisallowances = pack.disallowanceSets().keySet();
        Set<ConditionSetId> knownConditions = pack.conditionSets().keySet();

        for (RegimeSpec regime : pack.regimes().values()) {
            for (DisallowanceSetId id : regime.disallowances()) {
                if (!knownDisallowances.contains(id)) {
                    problems.add(
                            "regime " + regime.code() + " references disallowance set " + id
                                    + ", which the pack does not define; every deduction it was"
                                    + " meant to forbid would be silently allowed");
                }
            }
            for (ConditionSetId id : regime.eligibility()) {
                if (!knownConditions.contains(id)) {
                    problems.add(
                            "regime " + regime.code() + " references condition set " + id
                                    + ", which the pack does not define; every taxpayer would be"
                                    + " treated as eligible");
                }
            }
        }
    }

    /**
     * D-165 — a disallowance set's basis row is a {@link DisallowanceBasis} naming that set, in every version the pack
     * holds. The set says which provision forbids; the row says which set its words are the reason for. Checked both
     * ways because an explanation cites the basis: a basis row that is a cap, or that names another set, would put
     * the wrong section in front of the taxpayer.
     */
    private static void checkSetBasesNameTheirSets(RulePack pack, List<String> problems) {
        for (DisallowanceSet set : pack.disallowanceSets().values()) {
            if (!pack.rules().containsKey(set.basis())) {
                continue;  // reported by I2
            }
            for (RuleVersion version : pack.rule(set.basis()).versions()) {
                boolean namesTheSet = version.definition()
                        .filter(DisallowanceBasis.class::isInstance)
                        .map(DisallowanceBasis.class::cast)
                        .filter(basis -> basis.set().equals(set.id()))
                        .isPresent();
                if (!namesTheSet) {
                    problems.add("disallowance set " + set.id() + " rests on " + set.basis()
                            + ", whose version from " + version.validity() + " is not a DisallowanceBasis naming "
                            + set.id() + "; an explanation would cite a provision that is not the set's reason");
                }
            }
        }
    }

    /** I7 — every component a rule's aggregate cap contributes from exists in the registry. */
    private static void checkComponentReferencesResolve(RulePack pack, List<String> problems) {
        Set<ComponentCode> known = pack.components().keySet();

        for (Map.Entry<RuleId, RuleRow> entry : pack.rules().entrySet()) {
            for (RuleVersion version : entry.getValue().versions()) {
                if (version.cap().isPresent() && version.cap().get()
                        instanceof AggregateWithCeiling aggregate) {
                    for (ComponentCode code : aggregate.contributors()) {
                        if (!known.contains(code)) {
                            problems.add(
                                    "rule " + entry.getKey() + " aggregates component " + code
                                            + ", which is not in the registry; its contribution"
                                            + " would be missing from the total with no error");
                        }
                    }
                }
            }
        }
    }

    /**
     * C-4 — {@code HasIncomeUnderHead} reads {@code headsWithIncome}, which only an election's or a form's context
     * fills; a law row's context passes an empty set, so the predicate would always answer false and silently deny
     * the row. Refuse it in a law row, naming the rule.
     */
    private static void checkHasIncomeUnderHeadIsNotInALawRow(RulePack pack, List<String> problems) {
        for (Map.Entry<RuleId, RuleRow> entry : pack.rules().entrySet()) {
            for (RuleVersion version : entry.getValue().versions()) {
                if (version.conditions().stream().anyMatch(PackValidator::readsHeadsWithIncome)) {
                    problems.add(
                            "rule " + entry.getKey() + " uses HasIncomeUnderHead, which reads a fact only an"
                                    + " election or a form supplies; in a law row it would always answer false"
                                    + " and silently deny the row");
                }
            }
        }
    }

    /** Whether a condition, or a limb of it, is {@code HasIncomeUnderHead} — through {@code AllOf}, {@code AnyOf} and {@code Not}. */
    private static boolean readsHeadsWithIncome(Condition condition) {
        return switch (condition) {
            case HasIncomeUnderHead ignored -> true;
            case AllOf all -> all.all().stream().anyMatch(PackValidator::readsHeadsWithIncome);
            case AnyOf any -> any.any().stream().anyMatch(PackValidator::readsHeadsWithIncome);
            case Not not -> readsHeadsWithIncome(not.condition());
            default -> false;
        };
    }

    /**
     * I13 — a year-keyed rule's versions cover the tax year with no gap and no overlap, every day of it walked in version
     * order (W-489b): a hole inside the year is as wrong as one at its ends, and an apportioned cap would lose its days.
     *
     * <p>A gap means the law said nothing for part of the year, which is not a state the law can be
     * in; an overlap means two versions claim the same day and {@code versionAt} silently takes the
     * first one listed. Both produce an answer. Neither produces the right one.
     *
     * <p>Only the {@code TAX_YEAR} axis is checked: a rule keyed on an acquisition or sanction date
     * legitimately has nothing in force during a given tax year.
     */
    private static void checkYearIsCoveredWithoutGapOrOverlap(RulePack pack, List<String> problems) {
        LocalDate start = pack.taxYear().startsOn();
        LocalDate end = pack.taxYear().endsOn();

        for (Map.Entry<RuleId, RuleRow> entry : pack.rules().entrySet()) {
            if (entry.getValue().axis() != TemporalAxis.TAX_YEAR) {
                continue;
            }
            List<RuleVersion> inYear = entry.getValue().versions().stream()
                    .filter(version -> coversAnyOf(version, start, end))
                    .toList();

            if (inYear.isEmpty()) {
                problems.add(
                        "rule " + entry.getKey() + " has no version in force during "
                                + pack.taxYear().label() + "; the law cannot say nothing for a year");
                continue;
            }
            checkEveryDayIsCoveredOnce(entry.getKey(), inYear, start, end, problems);
        }
    }

    private static void checkEveryDayIsCoveredOnce(RuleId rule, List<RuleVersion> inYear, LocalDate start, LocalDate end,
            List<String> problems) {
        LocalDate covered = start.minusDays(1);
        List<DateRange> windows = inYear.stream().flatMap(version -> version.validity().window().stream())
                .sorted(Comparator.comparing(DateRange::from)).toList();
        for (DateRange window : windows) {
            LocalDate from = window.from().isBefore(start) ? start : window.from();
            if (from.isAfter(covered.plusDays(1))) {
                problems.add("rule " + rule + " covers no version from " + covered.plusDays(1) + " to " + from.minusDays(1)
                        + "; the tax year has a gap");
            } else if (!from.isAfter(covered)) {
                problems.add("rule " + rule + " has two versions in force on " + from
                        + "; versionAt would silently take the first listed");
            }
            LocalDate to = window.to().filter(day -> day.isBefore(end)).orElse(end);
            covered = to.isAfter(covered) ? to : covered;
        }
        if (covered.isBefore(end)) {
            problems.add("rule " + rule + " covers no version from " + covered.plusDays(1) + " to " + end
                    + "; the tax year has a gap");
        }
    }

    /**
     * The capital-gains parts the year's pack declares in force during the year (W-489a3): the parts a run can hold, so
     * the set-off rows a form may read beside the heads.
     */
    public static Set<CapitalGainsPart> declaredParts(RulePack pack) {
        return ReturnFactReferences.declaredParts(pack);
    }

    static boolean coversAnyOf(RuleVersion version, LocalDate start, LocalDate end) {
        return version.validity().contains(start)
                || version.validity().contains(end)
                || windowStartsInside(version, start, end);
    }

    private static boolean windowStartsInside(RuleVersion version, LocalDate start, LocalDate end) {
        DateRange year = DateRange.between(start, end);
        return switch (version.validity()) {
            case Validity.Between between -> year.contains(between.from());
            case Validity.Retrospective retro -> year.contains(retro.deemedEffectiveFrom());
            case Validity.PendingNotification ignored -> false;
        };
    }

    /**
     * I14 — a rule that changes inside the year must say how to combine its versions.
     *
     * <p>{@code UNDETERMINED} is the honest default for a newly authored change, and it is refused
     * here rather than at computation time so the pack author hears about it before a taxpayer
     * does. Guessing produces a plausible number, only in the year the rule moved, that no golden
     * test written before the change would catch.
     */
    private static void checkMidYearChangesAreDeclared(RulePack pack, List<String> problems) {
        LocalDate start = pack.taxYear().startsOn();
        LocalDate end = pack.taxYear().endsOn();

        for (Map.Entry<RuleId, RuleRow> entry : pack.rules().entrySet()) {
            RuleRow row = entry.getValue();
            if (row.axis() != TemporalAxis.TAX_YEAR) {
                continue;
            }
            long inYear = row.versions().stream().filter(v -> coversAnyOf(v, start, end)).count();

            if (inYear > 1 && row.midYearCombination() == MidYearCombination.UNDETERMINED) {
                problems.add(
                        "rule " + entry.getKey() + " changes inside " + pack.taxYear().label()
                                + " but its midYearCombination is UNDETERMINED; the pack must say"
                                + " how the versions combine rather than let the engine guess");
            }
            if (row.midYearCombination() == MidYearCombination.STATUTORY) {
                row.midYearCombinationRule().ifPresent(rule -> require(
                        pack.rules().keySet(),
                        rule,
                        "rule " + entry.getKey() + " statutory combination",
                        problems));
            }
        }
    }

    /**
     * W-139 ({@code DR 15} C4) — a version whose value is marked as read cannot have been read before the instrument that
     * introduced it was published: such a date is a verification carried forward from an older version.
     *
     * <p>{@code introducedBy} and {@code accessedOn} are required at construction, so this reads both without a guard.
     */
    private static void checkVerificationFollowsPublication(RulePack pack, List<String> problems) {
        for (Map.Entry<RuleId, RuleRow> entry : pack.rules().entrySet()) {
            for (RuleVersion version : entry.getValue().versions()) {
                Provenance read = version.provenance();
                AmendmentRef instrument = version.introducedBy();
                if (read.verificationLevel() != VerificationLevel.UNVERIFIED
                        && read.accessedOn().isBefore(instrument.notifiedOn())) {
                    problems.add("rule " + entry.getKey() + " has a version it says was read on "
                            + read.accessedOn() + ", before " + instrument.instrumentCitation() + " was notified on "
                            + instrument.notifiedOn() + "; a verification carried forward from an older version");
                }
            }
        }
    }

    private static void require(Set<RuleId> known, RuleId referenced, String where, List<String> problems) {
        if (referenced != null && !known.contains(referenced)) {
            problems.add(where + " names rule " + referenced + ", which the pack does not define");
        }
    }
}
