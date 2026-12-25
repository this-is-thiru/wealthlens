package com.thiru.wealthlens.tax.engine.rules.condition;

import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A yes/no test a rule attaches to itself — residency, age, whether a component is present.
 *
 * <p>A closed algebra of typed objects, deliberately, rather than a string expression language. The
 * difference shows up in three places:
 *
 * <ul>
 *   <li><b>Closed.</b> A condition the algebra cannot express is a new record — a new class — never
 *       new syntax. There is no parser, so there is nothing to get wrong at load time and no
 *       expression that means one thing in a pack and another in the engine.
 *   <li><b>Inspectable.</b> The failing condition is an object with a name, which is what lets the
 *       advisory layer say <em>&ldquo;unavailable because you are not a resident&rdquo;</em> rather
 *       than reporting a nil deduction and leaving the taxpayer to guess.
 *   <li><b>Testable in isolation.</b> Each record is a unit test of a few lines. Observation O-1's
 *       failure — the evaluator throws and the caller substitutes zero — has no analogue, because
 *       there is no evaluator to throw.
 * </ul>
 *
 * <p><b>Dating is not in this algebra.</b> {@code EffectiveBetween} was withdrawn by
 * {@code 18-temporal-versioning.md} V-2: a rule whose limit changes mid-year must keep <b>one</b>
 * rule id, because the id is the contract. The change is a second {@code RuleVersion} with its own
 * {@code Validity}, not a different rule guarded by a date predicate.
 *
 * <p><b>The clause is complete as the engine needs it.</b> Twelve of the thirteen predicates of {@code
 * 15-review-findings.md} Part E exist — four person facts, two amounts, three structure, three composition; the
 * fourth structure predicate, {@code PaidOtherThanInCash}, was removed by W-197 (D-413) because no pack row, node
 * or catalogue entry reached it — so the algebra is closed as designed: a switch over a condition that misses a
 * case does not compile. A new predicate is a new class and a new permit, never an edit to an existing one. The
 * thirteenth is {@link ItemFactIs}: a fact of the item a node is computing, so the row for a car or a payment is chosen in data
 * (W-088m2, D-253); the fourteenth, {@link ItemFactAtMost}, its counted facts (W-088n1, D-257); the fifteenth,
 * {@link ItemDateBefore}, its dated facts (W-088f2b, D-291). That last one dates a fact of the item — when a lot was
 * acquired — to decide whether a row applies, which is what a condition is for; it does not date the rule (V-2). The
 * sixteenth and seventeenth, {@link Declared} and {@link DeclaredAmountAbove}, read the person's answers to questions
 * the engine cannot compute, so a form's bar is data (W-090a1, D-517). The eighteenth and nineteenth,
 * {@link IsOrdinarilyResident} and {@link HousePropertiesOwnedAtMost}, read the person facts r.164(2) asks of a return
 * form (W-090c1a, D-525). The twentieth to twenty-third — {@link HasLossUnderHead}, {@link CapitalGainsOnlyInParts},
 * {@link CapitalGainsPartAtMost} and {@link DeductionAllowedUnder} — read the year's facts of a computed return
 * ({@link ReturnFacts}; W-090c1b1, D-527). The twenty-fourth and twenty-fifth, {@link HasLossBroughtForward} and
 * {@link HasLossCarriedForward}, read its losses across years (W-090c1b2, D-528). {@link ItemDateOnOrAfter} compares two of the
 * item's own dates (W-437b, D-1086).
 */
public sealed interface Condition
        permits IsResident,
                IsOrdinarilyResident,
                HousePropertiesOwnedAtMost,
                HasLossUnderHead,
                HasLossBroughtForward,
                HasLossCarriedForward,
                CapitalGainsOnlyInParts,
                CapitalGainsPartAtMost,
                DeductionAllowedUnder,
                AgeAtLeast,
                HasPersonType,
                IsCertifiedDisabled,
                IncomeAtMost,
                IncomeAtLeast,
                HasIncomeUnderHead,
                ItemFactIs,
                ItemFactAtMost,
                ItemDateBefore,
                ItemDateOnOrAfter,
                Declared,
                DeclaredAmountAbove,
                AllOf,
                AnyOf,
                Not {

    /** Whether this condition is met by the taxpayer the context describes. */
    boolean holds(ConditionContext ctx);

    /** How this condition names itself when it is the reason a claim was refused. */
    String describe();

    /**
     * Whether this condition reads the item a node is computing — so a node can test a row's conditions about the
     * person once and its conditions about the item per item, the item's tested with no item throwing (W-153a, D-319).
     * A composition reads the item where any limb does.
     */
    default boolean isAboutItem() {
        return switch (this) {
            case ItemFactIs _, ItemFactAtMost _, ItemDateBefore _, ItemDateOnOrAfter _ -> true;
            case AllOf all -> all.all().stream().anyMatch(Condition::isAboutItem);
            case AnyOf any -> any.any().stream().anyMatch(Condition::isAboutItem);
            case Not not -> not.condition().isAboutItem();
            case IsResident _, IsOrdinarilyResident _, HousePropertiesOwnedAtMost _, HasLossUnderHead _,
                    HasLossBroughtForward _, HasLossCarriedForward _,
                    CapitalGainsOnlyInParts _, CapitalGainsPartAtMost _, DeductionAllowedUnder _, AgeAtLeast _, HasPersonType _,
                    IsCertifiedDisabled _, IncomeAtMost _, IncomeAtLeast _,
                    HasIncomeUnderHead _, Declared _, DeclaredAmountAbove _ -> false;
        };
    }

    /**
     * The item facts this condition mentions — so a node can refuse an entered fact no row reads, since it would be
     * ignored (W-158a, D-357); the condition twin of {@code CapShape.amountsRead}. A composition reads what its limbs
     * read.
     */
    default Set<ItemFactId> itemFactsRead() {
        return switch (this) {
            case ItemFactIs is -> Set.of(is.fact());
            case ItemFactAtMost atMost -> Set.of(atMost.fact());
            case ItemDateBefore before -> Set.of(before.fact());
            case ItemDateOnOrAfter onOrAfter -> Set.of(onOrAfter.fact(), onOrAfter.other());
            case AllOf all -> all.all().stream().flatMap(limb -> limb.itemFactsRead().stream())
                    .collect(Collectors.toUnmodifiableSet());
            case AnyOf any -> any.any().stream().flatMap(limb -> limb.itemFactsRead().stream())
                    .collect(Collectors.toUnmodifiableSet());
            case Not not -> not.condition().itemFactsRead();
            case IsResident _, IsOrdinarilyResident _, HousePropertiesOwnedAtMost _, HasLossUnderHead _,
                    HasLossBroughtForward _, HasLossCarriedForward _,
                    CapitalGainsOnlyInParts _, CapitalGainsPartAtMost _, DeductionAllowedUnder _, AgeAtLeast _, HasPersonType _,
                    IsCertifiedDisabled _, IncomeAtMost _, IncomeAtLeast _,
                    HasIncomeUnderHead _, Declared _, DeclaredAmountAbove _ ->
                    Set.of();
        };
    }

    /**
     * The year's questions this condition reads — so a form whose bar reads a question the person has not answered is
     * reported undetermined, naming it, rather than refused or passed (W-091 C3a, D-653). A composition reads what its
     * limbs read.
     */
    default Set<DeclarationCode> declarationsRead() {
        return switch (this) {
            case Declared declared -> Set.of(declared.code());
            case DeclaredAmountAbove above -> Set.of(above.code());
            case AllOf all -> all.all().stream().flatMap(limb -> limb.declarationsRead().stream())
                    .collect(Collectors.toUnmodifiableSet());
            case AnyOf any -> any.any().stream().flatMap(limb -> limb.declarationsRead().stream())
                    .collect(Collectors.toUnmodifiableSet());
            case Not not -> not.condition().declarationsRead();
            case IsResident _, IsOrdinarilyResident _, HousePropertiesOwnedAtMost _, HasLossUnderHead _,
                    HasLossBroughtForward _, HasLossCarriedForward _,
                    CapitalGainsOnlyInParts _, CapitalGainsPartAtMost _, DeductionAllowedUnder _, AgeAtLeast _, HasPersonType _,
                    IsCertifiedDisabled _, IncomeAtMost _, IncomeAtLeast _,
                    HasIncomeUnderHead _, ItemFactIs _, ItemFactAtMost _,
                    ItemDateBefore _, ItemDateOnOrAfter _ -> Set.of();
        };
    }

    /**
     * Every threshold date {@code T} of an {@link ItemDateBefore} on {@code fact} in this condition tree (W-597 C2,
     * D-1432). A composition collects the union of its limbs' dates.
     */
    default Set<LocalDate> datesBefore(ItemFactId fact) {
        return switch (this) {
            case ItemDateBefore before -> before.fact().equals(fact) ? Set.of(before.date()) : Set.of();
            case AllOf all -> all.all().stream().flatMap(limb -> limb.datesBefore(fact).stream())
                    .collect(Collectors.toUnmodifiableSet());
            case AnyOf any -> any.any().stream().flatMap(limb -> limb.datesBefore(fact).stream())
                    .collect(Collectors.toUnmodifiableSet());
            case Not not -> not.condition().datesBefore(fact);
            case IsResident _, IsOrdinarilyResident _, HousePropertiesOwnedAtMost _, HasLossUnderHead _,
                    HasLossBroughtForward _, HasLossCarriedForward _,
                    CapitalGainsOnlyInParts _, CapitalGainsPartAtMost _, DeductionAllowedUnder _, AgeAtLeast _, HasPersonType _,
                    IsCertifiedDisabled _, IncomeAtMost _, IncomeAtLeast _,
                    HasIncomeUnderHead _, Declared _, DeclaredAmountAbove _,
                    ItemFactIs _, ItemFactAtMost _, ItemDateOnOrAfter _ -> Set.of();
        };
    }
}
