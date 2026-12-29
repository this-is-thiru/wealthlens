package com.thiru.wealthlens.portfolio.event.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionEntryRefusal;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionEntryRefusal.Reason;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionLegDto;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** What a refused leg, window or offer gives beside its sentence (W-879); legs are counted from 0. */
class CorporateActionEntryRefusalTest {

    private static final LocalDate JUNE_3 = LocalDate.of(2024, 6, 3);

    @Test
    void resolveAndValidate_whenOneLegIsAtFault_namesTheLegAndItsField() {
        // Given
        CorporateActionLegDto main = to("MAIN", "1:1", "80");

        // When / Then
        assertThat(facts(CorporateActionType.DEMERGER, main, to("CHILD", "1:10", "0"))).isEqualTo(leg(Reason.NOT_ABOVE_ZERO, 1, "costSharePercent"));
        assertThat(facts(CorporateActionType.DEMERGER, main, to(" ", "1:10", "20"))).isEqualTo(leg(Reason.MISSING, 1, "targetStockCode"));
        assertThat(facts(CorporateActionType.STOCK_SPLIT, to("ACME", "2:1", "100"), to("ACME", "2", "100"))).isEqualTo(leg(Reason.RATIO_NOT_READ, 1, "ratio"));
        assertThat(facts(CorporateActionType.BONUS, to("ACME", "1.5:1", null))).isEqualTo(leg(Reason.RATIO_NOT_READ, 0, "ratio"));
        assertThat(facts(CorporateActionType.MERGER, to("ACME", null, "100"))).isEqualTo(leg(Reason.RATIO_NOT_READ, 0, "ratio"));
        assertThat(facts(CorporateActionType.MERGER, to("ACME", "1:1", "99"))).isEqualTo(leg(Reason.COST_NOT_WHOLE, 0, "costSharePercent"));
        assertThat(facts(CorporateActionType.RIGHTS_ENTITLEMENT, to("ACME-RE", "1:5", "10"))).isEqualTo(leg(Reason.NOT_FOR_THIS_TYPE, 0, "costSharePercent"));
        assertThat(facts(CorporateActionType.RIGHTS_ENTITLEMENT_LAPSE, lapse(null))).isEqualTo(leg(Reason.MISSING, 0, "lapseDate"));
        assertThat(facts(CorporateActionType.RIGHTS_ENTITLEMENT_LAPSE, lapse(JUNE_3.plusDays(1)))).isEqualTo(leg(Reason.NOT_THE_EX_DATE, 0, "lapseDate"));
    }

    @Test
    void resolveAndValidate_whenTheLegsTogetherAreAtFault_saysSo() {
        // Given
        CorporateActionLegDto main = to("MAIN", "1:1", "80");

        // When / Then
        assertThat(facts(CorporateActionType.DEMERGER, main, to("CHILD", "1:10", "15"))).isEqualTo(whole(Reason.COST_NOT_WHOLE, "legs"));
        assertThat(facts(CorporateActionType.DEMERGER, main)).isEqualTo(whole(Reason.LEGS_DO_NOT_FIT, "legs"));
        assertThat(facts(CorporateActionType.MERGER)).isEqualTo(whole(Reason.MISSING, "legs"));
    }

    @Test
    void resolveAndValidate_whenAWindowOrAnOfferIsAtFault_namesTheField() {
        // Given
        CorporateActionDto closesFirst = event(CorporateActionType.BUYBACK);
        closesFirst.setWindowOpens(JUNE_3);
        closesFirst.setWindowCloses(JUNE_3.minusDays(1));
        CorporateActionDto neverSettles = event(CorporateActionType.BUYBACK);
        neverSettles.setWindowOpens(JUNE_3);
        CorporateActionDto noPrice = event(CorporateActionType.BUYBACK);
        noPrice.setWindowOpens(JUNE_3);
        noPrice.setWindowSettles(JUNE_3.plusDays(9));
        noPrice.setActionPrice("a lot");

        // When / Then
        assertThat(facts(closesFirst)).isEqualTo(whole(Reason.DATES_OUT_OF_ORDER, "windowCloses"));
        assertThat(facts(neverSettles)).isEqualTo(whole(Reason.MISSING, "windowSettles"));
        assertThat(facts(noPrice)).isEqualTo(whole(Reason.NOT_ABOVE_ZERO, "actionPrice"));
    }

    private static Object facts(CorporateActionType type, CorporateActionLegDto... legs) {
        CorporateActionDto event = event(type);
        event.setLegs(List.of(legs));
        return facts(event);
    }

    private static Object facts(CorporateActionDto event) {
        return RefusalFacts.of(() -> CorporateActionLegShapes.resolveAndValidate(event, "ca-1", isin -> { }));
    }

    private static CorporateActionDto event(CorporateActionType type) {
        CorporateActionDto event = new CorporateActionDto();
        event.setType(type);
        event.setStockCode("ACME");
        event.setExDate(JUNE_3);
        return event;
    }

    private static CorporateActionLegDto to(String stockCode, String ratio, String costSharePercent) {
        return new CorporateActionLegDto(CorporateActionLegKind.TO_INSTRUMENT, stockCode, stockCode, null, ratio,
                costSharePercent == null ? null : new BigDecimal(costSharePercent), null, null, null, null, null, null);
    }

    private static CorporateActionLegDto lapse(LocalDate day) {
        return new CorporateActionLegDto(CorporateActionLegKind.LAPSE, null, null, null, null, null, null, null, null, null, null, day);
    }

    private static CorporateActionEntryRefusal leg(Reason reason, int leg, String field) {
        return new CorporateActionEntryRefusal(reason, field, Optional.of(leg));
    }

    private static CorporateActionEntryRefusal whole(Reason reason, String field) {
        return new CorporateActionEntryRefusal(reason, field, Optional.empty());
    }
}
