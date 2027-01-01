package com.thiru.wealthlens.tax.engine.api;

import com.thiru.wealthlens.tax.engine.input.Declaration;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
import com.thiru.wealthlens.tax.engine.pipeline.BusinessHead;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.HousePropertyHead;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.tax.engine.pipeline.PipelineRunner;
import com.thiru.wealthlens.tax.engine.pipeline.SetOffRows;
import com.thiru.wealthlens.tax.engine.pipeline.TaxByBasis;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.condition.ReturnFacts;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.filing.FieldSource;
import com.thiru.wealthlens.tax.engine.rules.filing.ScheduleMapper;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.NodeId;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The computed return's figures in the shapes the year's forms read them: what {@link ScheduleMapper} fills a form's cells from,
 * and the amounts and heads a form's conditions test (D-658; W-389d).
 */
final class ReturnFigures {

    private ReturnFigures() {
    }

    static ScheduleMapper.Figures figures(PipelineRunner.Result run, ReturnFacts returned, EngineInputs inputs) {
        Optional<TaxByBasis> byBasis = Optional.ofNullable(run.values().get(NodeIds.TAX_BYBASIS))
                .filter(TaxByBasis.class::isInstance).map(TaxByBasis.class::cast);
        Map<String, Money> special = new HashMap<>();
        byBasis.ifPresent(tax -> tax.atSpecialRates().forEach((rate, amount) -> special.put(rate.value(), amount)));
        Map<String, Money> otherSources = ((OtherSourcesHead) run.valueOf(NodeIds.OTHERSOURCES_INCOME)).grossByKind();
        return new ScheduleMapper.Figures(computedAmounts(run), tracedAmounts(run), returned,
                byBasis.map(TaxByBasis::atSlabRates), special, otherSources, items(run), tracedAmountsByKind(run),
                setOff(run), accruals(run, inputs), declaredAmounts(inputs));
    }

    /** Each amount the person declared, by question, for the cells that show one (W-258a, D-779). */
    private static Map<DeclarationCode, Money> declaredAmounts(EngineInputs inputs) {
        Map<DeclarationCode, Money> amounts = new HashMap<>();
        inputs.filing().declarations().forEach((code, answer) -> {
            if (answer instanceof Declaration.Amount amount) {
                amounts.put(code, amount.amount());
            }
        });
        return amounts;
    }

    /**
     * Each amount that arose in the year with its day, for ITR-2's accrual tables (W-323, D-662): a bucket's gain on its
     * transfer date under its part's kind, an item of other-source income's gross on the day it was received under its kind.
     */
    private static ScheduleMapper.Accruals accruals(PipelineRunner.Result run, EngineInputs inputs) {
        Map<String, List<ScheduleMapper.Accrued>> byKind = new HashMap<>();
        ((CapitalGainsHead) run.valueOf(NodeIds.CAPITALGAINS_INCOME)).bucketOutcomes().stream()
                .filter(outcome -> outcome.part().isPresent())
                .forEach(outcome -> byKind.computeIfAbsent(FieldSource.FromCapitalGainsBuckets.itemKindOf(outcome.part().get()),
                        kind -> new ArrayList<>()).add(new ScheduleMapper.Accrued(outcome.gain(),
                                Optional.of(outcome.facts().transferredOn()))));
        OtherSourcesHead otherSources = (OtherSourcesHead) run.valueOf(NodeIds.OTHERSOURCES_INCOME);
        otherSources.enteredItems().forEach(item -> byKind.computeIfAbsent(item.kind().name(),
                kind -> new ArrayList<>()).add(new ScheduleMapper.Accrued(item.received(), item.receivedOn())));
        otherSources.derivedReceipts().forEach(receipt -> {
            OtherSourceItem item = receipt.item();
            byKind.computeIfAbsent(item.kind().name(), kind -> new ArrayList<>())
                    .add(new ScheduleMapper.Accrued(item.received(), item.receivedOn()));
        });
        return new ScheduleMapper.Accruals(inputs.temporal().taxYearStart(), byKind);
    }

    /** Set-off row by row, each row's columns by name — Schedules CYLA, BFLA, CFL (W-093a Q4a, Q5a; D-658). */
    private static Map<String, Map<String, Money>> setOff(PipelineRunner.Result run) {
        HeadsAfterSetOff heads = (HeadsAfterSetOff) run.valueOf(NodeIds.SETOFF);
        CapitalGainsHead gains = (CapitalGainsHead) run.valueOf(NodeIds.CAPITALGAINS_INCOME);
        BusinessHead business = (BusinessHead) run.valueOf(NodeIds.BUSINESS_INCOME);
        Money speculationLoss = lossOf(business.speculation());
        Money businessLoss = heads.rows().currentYearLoss().getOrDefault(HeadCode.BUSINESS_OR_PROFESSION, Money.ZERO).minus(speculationLoss);
        Money businessLossLeft = heads.rows().currentYearLossLeft().getOrDefault(HeadCode.BUSINESS_OR_PROFESSION, Money.ZERO)
                .minus(speculationLoss);
        Map<String, Map<String, Money>> rows = new HashMap<>();
        heads.rows().rows().forEach(row -> rows.put(row.row(), row.byColumn()));
        rows.put(SetOffRows.CURRENT_YEAR_LOSS, lossColumns(heads.rows().currentYearLoss(), businessLoss));
        rows.put(SetOffRows.CURRENT_YEAR_LOSS_LEFT, lossColumns(heads.rows().currentYearLossLeft(), businessLossLeft));
        rows.put(SetOffRows.BUSINESS_RESULT, Map.of(SetOffRows.SPECULATION, business.speculation(),
                SetOffRows.SPECULATION_INCOME, Money.max(business.speculation(), Money.ZERO),
                SetOffRows.OTHER_BUSINESS, business.otherBusiness(), SetOffRows.OTHER_BUSINESS_LOSS, lossOf(business.otherBusiness()),
                SetOffRows.SET_OFF_WITHIN_HEAD, lossOf(business.otherBusiness()).minus(businessLoss)));
        rows.put(SetOffRows.CAPITAL_GAINS_LOSS_LEFT, Map.of(
                SetOffRows.SHORT_TERM, nilIfLapsed(heads, HeadCode.CAPITAL_GAINS, gains.shortTermLossLeft()),
                SetOffRows.LONG_TERM, nilIfLapsed(heads, HeadCode.CAPITAL_GAINS, gains.longTermLossLeft())));
        rows.put(SetOffRows.SPECULATION_LOSS_LEFT, Map.of(SetOffRows.SPECULATION, nilIfLapsed(heads, HeadCode.BUSINESS_OR_PROFESSION,
                speculationLoss)));
        rows.put(SetOffRows.BUSINESS_LOSS_LEFT, Map.of(SetOffRows.BUSINESS_LOSS, nilIfLapsed(heads, HeadCode.BUSINESS_OR_PROFESSION,
                businessLossLeft)));
        return rows;
    }

    private static Money lossOf(Money result) {
        return Money.max(Money.ZERO.minus(result), Money.ZERO);
    }

    /** Schedule CFL asks what is carried forward, which a late return's capital or business loss is not (W-630). */
    private static Money nilIfLapsed(HeadsAfterSetOff heads, HeadCode head, Money left) {
        return heads.losses().lapsed().getOrDefault(head, Money.ZERO).isGreaterThan(Money.ZERO) ? Money.ZERO : left;
    }

    private static Map<String, Money> lossColumns(Map<HeadCode, Money> losses, Money businessLoss) {
        return Map.of(SetOffRows.HOUSE_PROPERTY_LOSS, losses.getOrDefault(HeadCode.HOUSE_PROPERTY, Money.ZERO),
                SetOffRows.OTHER_SOURCES_LOSS, losses.getOrDefault(HeadCode.OTHER_SOURCES, Money.ZERO),
                SetOffRows.BUSINESS_LOSS, businessLoss);
    }

    /** Each kind of item's figures, for the schedule groups that repeat over them (W-093a C2a, D-658). */
    private static Map<String, List<Map<String, Money>>> items(PipelineRunner.Result run) {
        Map<String, List<Map<String, Money>>> items = new HashMap<>();
        OtherSourcesHead other = (OtherSourcesHead) run.valueOf(NodeIds.OTHERSOURCES_INCOME);
        items.put("INCOME_OF_ANOTHER", other.incomeOfOthers().stream().map(amount -> Map.of("included", amount)).toList());
        ((CapitalGainsHead) run.valueOf(NodeIds.CAPITALGAINS_INCOME)).bucketOutcomes().stream()
                .filter(outcome -> outcome.part().isPresent())
                .forEach(outcome -> {
                    Map<String, Money> figures = new HashMap<>(Map.of("consideration", outcome.consideration(),
                            "costOfAcquisition", outcome.costOfAcquisition(), "costOfImprovement", outcome.costOfImprovement(),
                            "transferExpenditure", outcome.transferExpenditure(), "gain", outcome.gain(),
                            "received", outcome.saleValue().received(), "exemption", outcome.exemption(),
                            "gainAfterExemption", outcome.gain().minus(outcome.exemption())));
                    figures.put("excessTax", outcome.indexed().map(BucketOutcome.IndexedMeasure::excessTax).orElse(Money.ZERO));
                    outcome.indexed().ifPresent(measure -> figures.putAll(Map.of("indexedCost", measure.costOfAcquisition(),
                            "indexedImprovement", measure.costOfImprovement(), "indexedGain", measure.gainAfterExemption(),
                            "taxOnGain", measure.taxOnGain(), "taxOnIndexedGain", measure.taxOnIndexedGain())));
                    outcome.saleValue().stampDutyValue().ifPresent(value -> figures.put("stampDutyValue", value));
                    CapitalGainsPart part = outcome.part().get();
                    RuleId termRow = outcome.term().orElseThrow().row();
                    items.computeIfAbsent(FieldSource.FromCapitalGainsBuckets.itemKindOf(part), kind -> new ArrayList<>()).add(figures);
                    items.computeIfAbsent(FieldSource.FromCapitalGainsBuckets.itemKindOf(part, termRow), kind -> new ArrayList<>())
                            .add(figures);
                });
        HousePropertyHead head = (HousePropertyHead) run.valueOf(NodeIds.HOUSEPROPERTY_INCOME);
        items.put("HOUSE_PROPERTY", head.properties().stream().map(property -> Map.of(
                "gross", property.gross(), "unrealisedRent", property.unrealisedRent(),
                "localTaxes", property.localTaxes(), "annualValue", property.annualValue(),
                "ownShare", property.ownShare(), "standardDeduction", property.standardDeduction(),
                "interest", property.interest(), "arrears", property.arrears(), "income", property.income())).toList());
        return items;
    }

    /** Each rule's figures in the run's trace, summed by step kind — for a cell reading one kind of line (D-658). */
    private static Map<RuleId, Map<String, Money>> tracedAmountsByKind(PipelineRunner.Result run) {
        Map<RuleId, Map<String, Money>> byRule = new HashMap<>();
        run.trace().stream().filter(line -> line.out() instanceof MoneyValue)
                .forEach(line -> byRule.computeIfAbsent(line.rule(), rule -> new HashMap<>())
                        .merge(line.kind().name(), ((MoneyValue) line.out()).amount(), Money::plus));
        return byRule;
    }

    /** Each rule's figures in the run's trace, summed — a schedule cell's {@code FromRules} (W-093). */
    private static Map<RuleId, Money> tracedAmounts(PipelineRunner.Result run) {
        Map<RuleId, Money> byRule = new HashMap<>();
        run.trace().stream().filter(line -> line.out() instanceof MoneyValue)
                .forEach(line -> byRule.merge(line.rule(), ((MoneyValue) line.out()).amount(), Money::plus));
        return byRule;
    }

    static Map<NodeId, Money> computedAmounts(PipelineRunner.Result run) {
        return run.values().entrySet().stream()
                .filter(entry -> entry.getValue() instanceof MoneyValue || entry.getValue() instanceof HousePropertyHead
                        || entry.getValue() instanceof OtherSourcesHead || entry.getValue() instanceof BusinessHead)
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().asMoney()));
    }

    /**
     * The heads the return computed a figure under, income or loss — a loss is still income under the head — and the business
     * head for any business income, even where the year's trades net to nil, as the regimes offered count it (W-090c3 C3a).
     */
    static Set<HeadCode> headsWithIncome(ReturnFacts returned, EngineInputs inputs) {
        Set<HeadCode> heads = returned.incomeByHead().entrySet().stream()
                .filter(entry -> entry.getValue().isGreaterThan(Money.ZERO) || entry.getValue().isLessThan(Money.ZERO))
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(HashSet::new));
        if (inputs.hasBusinessIncome()) {
            heads.add(HeadCode.BUSINESS_OR_PROFESSION);
        }
        return heads;
    }
}
