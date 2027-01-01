package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.pipeline.BusinessHead;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.HousePropertyHead;
import com.thiru.wealthlens.tax.engine.pipeline.OtherSourcesHead;
import com.thiru.wealthlens.tax.engine.pipeline.PipelineRunner;
import com.thiru.wealthlens.tax.engine.rules.condition.HeadCode;
import com.thiru.wealthlens.tax.engine.rules.condition.ReturnFacts;
import com.thiru.wealthlens.tax.engine.rules.filing.FilledCell;
import com.thiru.wealthlens.tax.engine.rules.filing.ItrFormSpec;
import com.thiru.wealthlens.tax.engine.rules.filing.ScheduleMapper;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.id.ItrFormCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ReturnFiguresBuybackTest {
    @Test
    void figures_whenBuybackAndOrdinaryDividendAreDated_fillsTheirSeparateAccrualCells() {
        TaxYearId year = TaxYearId.of(2025);
        RulePack pack = new ClasspathRulePackProvider("rulepacks", Set.of(year),
                new JsonPackAssembler(LockedInstruments.of(year))).load(year);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        OtherSourceItem ordinary = new OtherSourceItem(OtherSourceKind.DIVIDEND, Money.of("1500"), Money.ZERO,
                Money.ZERO, Money.ZERO, false, Optional.of(LocalDate.of(2025, 7, 1)), Money.ZERO);
        EngineInputs inputs = new EngineInputs(year, plain.regime(), TemporalContext.forTaxYear(year, year.startsOn()),
                plain.entered().withOtherSourceItems(List.of(ordinary)), plain.assessee(), plain.family(), plain.ledgers(),
                plain.elections(), plain.capitalGains(), plain.filing());
        OtherSourceItem derived = new OtherSourceItem(OtherSourceKind.DEEMED_DIVIDEND, Money.of("100000"), Money.ZERO,
                Money.ZERO, Money.ZERO, false, Optional.of(LocalDate.of(2025, 12, 20)), Money.ZERO);
        OtherSourcesHead other = new OtherSourcesHead(Money.of("102000"),
                Map.of("DIVIDEND", Money.of("2000"), "DEEMED_DIVIDEND", Money.of("100000")),
                List.of(new OtherSourcesHead.DerivedReceipt(0, derived)), List.of(ordinary.includingTax(Money.of("500"))), List.of());
        PipelineRunner.Result run = new PipelineRunner.Result(List.of(), Map.of(
                NodeIds.CAPITALGAINS_INCOME, CapitalGainsHead.none(),
                NodeIds.BUSINESS_INCOME, BusinessHead.NONE,
                NodeIds.OTHERSOURCES_INCOME, other,
                NodeIds.SETOFF, new HeadsAfterSetOff(Money.ZERO, Map.of()),
                NodeIds.HOUSEPROPERTY_INCOME, new HousePropertyHead(Money.ZERO, List.of())), List.of(), List.of(), null, Map.of());
        ReturnFacts returnFacts = ReturnFacts.of(
                Map.of(HeadCode.SALARIES, Money.ZERO, HeadCode.HOUSE_PROPERTY, Money.ZERO,
                        HeadCode.CAPITAL_GAINS, Money.ZERO, HeadCode.OTHER_SOURCES, Money.of("102000")),
                Map.of(), Set.of(), Map.of(), Map.of(), Money.ZERO);
        ScheduleMapper.Figures figures = ReturnFigures.figures(run, returnFacts, inputs);
        assertThat(figures.otherSourcesByKind()).containsEntry("DEEMED_DIVIDEND", Money.of("100000"));
        assertThat(figures.accruals().byKind().get("DEEMED_DIVIDEND"))
                .containsExactly(new ScheduleMapper.Accrued(Money.of("100000"), Optional.of(LocalDate.of(2025, 12, 20))));
        assertThat(figures.accruals().byKind().get("DIVIDEND"))
                .containsExactly(new ScheduleMapper.Accrued(Money.of("2000"), Optional.of(LocalDate.of(2025, 7, 1))));
        ItrFormSpec form = pack.itrForms().get(new ItrFormCode("ITR-2"));
        List<FilledCell> cells = ScheduleMapper.fill(form, figures);
        assertThat(cells).filteredOn(cell -> cell.cell().value().equals("OS_DIVIDEND_2_22_F"))
                .singleElement().extracting(FilledCell::amount).isEqualTo(Optional.of(Money.of("100000")));
        assertThat(cells).filteredOn(cell -> cell.cell().value().equals("OS_10_DIVIDEND_2_22_F_IV"))
                .singleElement().extracting(FilledCell::amount).isEqualTo(Optional.of(Money.of("100000")));
    }
}
