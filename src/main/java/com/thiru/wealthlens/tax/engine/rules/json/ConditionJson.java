package com.thiru.wealthlens.tax.engine.rules.json;

import com.thiru.wealthlens.tax.engine.rules.condition.AgeAtLeast;
import com.thiru.wealthlens.tax.engine.rules.condition.AgeSubject;
import com.thiru.wealthlens.tax.engine.rules.condition.AllOf;
import com.thiru.wealthlens.tax.engine.rules.condition.AnyOf;
import com.thiru.wealthlens.tax.engine.rules.condition.CapitalGainsOnlyInParts;
import com.thiru.wealthlens.tax.engine.rules.condition.CapitalGainsPartAtMost;
import com.thiru.wealthlens.tax.engine.rules.condition.Condition;
import com.thiru.wealthlens.tax.engine.rules.condition.Declared;
import com.thiru.wealthlens.tax.engine.rules.condition.DeclaredAmountAbove;
import com.thiru.wealthlens.tax.engine.rules.condition.DeductionAllowedUnder;
import com.thiru.wealthlens.tax.engine.rules.condition.DisabilitySeverity;
import com.thiru.wealthlens.tax.engine.rules.condition.HasIncomeUnderHead;
import com.thiru.wealthlens.tax.engine.rules.condition.HasLossBroughtForward;
import com.thiru.wealthlens.tax.engine.rules.condition.HasLossCarriedForward;
import com.thiru.wealthlens.tax.engine.rules.condition.HasLossUnderHead;
import com.thiru.wealthlens.tax.engine.rules.condition.HasPersonType;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.condition.HousePropertiesOwnedAtMost;
import com.thiru.wealthlens.tax.engine.rules.condition.IncomeAtLeast;
import com.thiru.wealthlens.tax.engine.rules.condition.IncomeAtMost;
import com.thiru.wealthlens.tax.engine.rules.condition.IsCertifiedDisabled;
import com.thiru.wealthlens.tax.engine.rules.condition.IsOrdinarilyResident;
import com.thiru.wealthlens.tax.engine.rules.condition.IsResident;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemDateBefore;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemDateOnOrAfter;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFactAtMost;
import com.thiru.wealthlens.tax.engine.rules.condition.ItemFactIs;
import com.thiru.wealthlens.tax.engine.rules.condition.Not;
import com.thiru.wealthlens.tax.engine.rules.condition.PersonType;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.ItemFactId;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.validate.PackValidationException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * Every predicate of the condition algebra, as tagged JSON.
 *
 * <p>Each JSON field is named for the record component it fills.
 */
public final class ConditionJson {

    private static final String[] TAGS = {
        "IsResident",
        "IsOrdinarilyResident",
        "HousePropertiesOwnedAtMost",
        "HasLossUnderHead",
        "HasLossBroughtForward",
        "HasLossCarriedForward",
        "CapitalGainsOnlyInParts",
        "CapitalGainsPartAtMost",
        "DeductionAllowedUnder",
        "AgeAtLeast",
        "HasPersonType",
        "IsCertifiedDisabled",
        "IncomeAtMost",
        "IncomeAtLeast",
        "HasIncomeUnderHead",
        "ItemFactIs",
        "ItemFactAtMost",
        "ItemDateBefore",
        "ItemDateOnOrAfter",
        "Declared",
        "DeclaredAmountAbove",
        "AllOf",
        "AnyOf",
        "Not"
    };

    private ConditionJson() {
    }

    /** One condition, of any variant. */
    public static Condition condition(JsonNode node, String path) {
        String tag = PackJson.tag(node, path, TAGS);
        return PackJson.construct(path, () ->
        switch (tag) {
                    case "IsResident", "IsOrdinarilyResident", "HousePropertiesOwnedAtMost", "AgeAtLeast", "HasPersonType",
                            "IsCertifiedDisabled" ->
                            personFact(tag, node, path);
                    case "IncomeAtMost", "IncomeAtLeast", "HasIncomeUnderHead" -> amountOrStructure(tag, node, path);
                    case "ItemFactIs" -> new ItemFactIs(
                            new ItemFactId(PackJson.text(node, "fact", path)), PackJson.text(node, "code", path));
                    case "ItemFactAtMost" -> new ItemFactAtMost(
                            new ItemFactId(PackJson.text(node, "fact", path)), PackJson.integer(node, "limit", path));
                    case "ItemDateBefore" -> new ItemDateBefore(
                            new ItemFactId(PackJson.text(node, "fact", path)), PackJson.date(node, "date", path));
                    case "ItemDateOnOrAfter" -> new ItemDateOnOrAfter(
                            new ItemFactId(PackJson.text(node, "fact", path)), new ItemFactId(PackJson.text(node, "other", path)));
                    case "Declared" -> new Declared(new DeclarationCode(PackJson.text(node, "code", path)));
                    case "DeclaredAmountAbove" -> new DeclaredAmountAbove(
                            new DeclarationCode(PackJson.text(node, "code", path)), PackJson.money(node, "limit", path));
                    case "HasLossUnderHead", "HasLossBroughtForward", "HasLossCarriedForward", "CapitalGainsOnlyInParts",
                            "CapitalGainsPartAtMost", "DeductionAllowedUnder" ->
                            returnFact(tag, node, path);
                    case "AllOf", "AnyOf", "Not" -> composition(tag, node, path);
                    default -> throw unhandled(tag, path);
                });
    }

    /** Facts about a person — the {@code W-021} predicates. */
    private static Condition personFact(String tag, JsonNode node, String path) {
        return switch (tag) {
            case "IsResident" -> new IsResident();
            case "IsOrdinarilyResident" -> new IsOrdinarilyResident();
            case "HousePropertiesOwnedAtMost" -> new HousePropertiesOwnedAtMost(PackJson.integer(node, "limit", path));
            case "AgeAtLeast" -> new AgeAtLeast(
                    PackJson.integer(node, "years", path),
                    PackJson.enumValue(node, "subject", path, AgeSubject.class));
            case "HasPersonType" -> new HasPersonType(personTypes(node, path));
            case "IsCertifiedDisabled" -> new IsCertifiedDisabled(
                    PackJson.enumValue(node, "minimum", path, DisabilitySeverity.class));
            default -> throw unhandled(tag, path);
        };
    }

    /** Facts of a computed return a form reads — the W-090c1b1 and W-090c1b2 predicates. */
    private static Condition returnFact(String tag, JsonNode node, String path) {
        return switch (tag) {
            case "HasLossUnderHead" -> new HasLossUnderHead(PackJson.enumValue(node, "head", path, HeadCode.class));
            case "HasLossBroughtForward" ->
                    new HasLossBroughtForward(PackJson.enumValue(node, "head", path, HeadCode.class));
            case "HasLossCarriedForward" ->
                    new HasLossCarriedForward(PackJson.enumValue(node, "head", path, HeadCode.class));
            case "CapitalGainsOnlyInParts" -> new CapitalGainsOnlyInParts(new LinkedHashSet<>(PackJson.array(
                    node, "parts", path, e -> new CapitalGainsPart(e.node().asString()))));
            case "CapitalGainsPartAtMost" -> new CapitalGainsPartAtMost(
                    new CapitalGainsPart(PackJson.text(node, "part", path)), PackJson.money(node, "limit", path));
            case "DeductionAllowedUnder" -> new DeductionAllowedUnder(new LinkedHashSet<>(PackJson.array(
                    node, "rows", path, e -> new RuleId(e.node().asString()))));
            default -> throw unhandled(tag, path);
        };
    }

    /** Facts about amounts and the shape of the computation — the {@code W-021b} predicates. */
    private static Condition amountOrStructure(String tag, JsonNode node, String path) {
        return switch (tag) {
            case "IncomeAtMost" -> new IncomeAtMost(
                    new NodeId(PackJson.text(node, "node", path)), PackJson.money(node, "limit", path));
            case "IncomeAtLeast" -> new IncomeAtLeast(
                    new NodeId(PackJson.text(node, "node", path)), PackJson.money(node, "threshold", path));
            case "HasIncomeUnderHead" -> new HasIncomeUnderHead(
                    PackJson.enumValue(node, "head", path, HeadCode.class));
            default -> throw unhandled(tag, path);
        };
    }

    /** Conditions built from other conditions — the {@code W-021c} composition. */
    private static Condition composition(String tag, JsonNode node, String path) {
        return switch (tag) {
            case "AllOf" -> new AllOf(limbs(node, "all", path));
            case "AnyOf" -> new AnyOf(limbs(node, "any", path));
            case "Not" -> new Not(
                    condition(PackJson.object(node, "condition", path), path + ".condition"));
            default -> throw unhandled(tag, path);
        };
    }

    private static PackValidationException unhandled(String tag, String path) {
        return new PackValidationException(path + " has unhandled type \"" + tag + "\"");
    }

    /** A list of conditions, absent meaning none. */
    public static List<Condition> conditions(JsonNode parent, String field, String path) {
        return PackJson.arrayOrEmpty(
                parent, field, path, element -> condition(element.node(), element.path()));
    }

    private static List<Condition> limbs(JsonNode node, String field, String path) {
        return PackJson.array(
                node, field, path, element -> condition(element.node(), element.path()));
    }

    private static Set<PersonType> personTypes(JsonNode node, String path) {
        Set<PersonType> types = new LinkedHashSet<>();
        List<String> raw = PackJson.array(node, "types", path, e -> e.node().asString());
        for (String name : raw) {
            boolean matched = false;
            for (PersonType candidate : PersonType.values()) {
                if (candidate.name().equals(name)) {
                    types.add(candidate);
                    matched = true;
                }
            }
            if (!matched) {
                throw new PackValidationException(
                        path + ".types contains \"" + name + "\", which is not a known person type."
                                + " Known: " + Arrays.toString(PersonType.values()));
            }
        }
        return types;
    }
}
