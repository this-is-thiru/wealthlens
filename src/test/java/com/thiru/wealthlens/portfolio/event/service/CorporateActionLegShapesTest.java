package com.thiru.wealthlens.portfolio.event.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionLegDto;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class CorporateActionLegShapesTest {

    @Test
    void resolveAndValidate_whenLegacyDemergerOmitsLegs_derivesParentAndChildLegsWithCostShares() {
        // Given
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.DEMERGER);
        dto.setStockCode("ITC");
        dto.setStockName("ITC Ltd");
        dto.setAllotmentDate(LocalDate.of(2025, 1, 29));
        dto.setDemergerDetail(new CorporateActionDto.DemergerDetailDto(
                "1:10", "86.49:13.51", "ITC", "ITC Ltd",
                List.of(new CorporateActionDto.DemergerStockDto("ITCHOTELS", "ITC Hotels", "INE379A01028", null))));

        // When
        List<CorporateActionLegEntity> legs = CorporateActionLegShapes.resolveAndValidate(dto, "ca-1", isin -> { });

        // Then
        assertThat(legs).hasSize(2);
        assertThat(legs.get(0).getTargetStockCode()).isEqualTo("ITC");
        assertThat(legs.get(0).getCostSharePercent()).isEqualByComparingTo("86.49");
        assertThat(legs.get(1).getTargetStockCode()).isEqualTo("ITCHOTELS");
        assertThat(legs.get(1).getTargetIsin()).isEqualTo("INE379A01028");
        assertThat(legs.get(1).getRatio()).isEqualTo("1:10");
        assertThat(legs.get(1).getCostSharePercent()).isEqualByComparingTo("13.51");
        assertThat(legs.get(1).getCreditedOn()).isEqualTo(LocalDate.of(2025, 1, 29));
    }

    @Test
    void resolveAndValidate_whenExplicitDemergerCostSharesDoNotSumTo100_throwsIllegalArgument() {
        // Given
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.DEMERGER);
        dto.setStockCode("ITC");
        dto.setLegs(List.of(
                new CorporateActionLegDto(CorporateActionLegKind.TO_INSTRUMENT, "ITC", "ITC Ltd", null, null,
                        new BigDecimal("80"), null, null, null, null, null, null),
                new CorporateActionLegDto(CorporateActionLegKind.TO_INSTRUMENT, "ITCHOTELS", "ITC Hotels", null, "1:10",
                        new BigDecimal("15"), null, null, null, null, null, null)));

        // When / Then
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "ca-2", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sum to 100");
    }

    @Test
    void resolveAndValidate_whenWindowDatesAreInverted_throwsIllegalArgument() {
        // Given
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.BUYBACK);
        dto.setStockCode("BAJAJ-AUTO");
        dto.setWindowOpens(LocalDate.of(2024, 3, 13));
        dto.setWindowCloses(LocalDate.of(2024, 3, 6));

        // When / Then
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "ca-3", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Window opens");
    }

    @ParameterizedTest
    @CsvSource({" , 2024-03-20, windowOpens", "2024-03-06, , windowSettles"})
    void resolveAndValidate_whenBuybackLacksAWindowBoundary_namesTheMissingField(
            LocalDate opens, LocalDate settles, String missingField) {
        // Given
        CorporateActionDto dto = buybackWithWindow();
        dto.setWindowOpens(opens);
        dto.setWindowSettles(settles);
        dto.setActionPrice("10000");

        // When / Then
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "buyback", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(missingField);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"0", "-1", "NaN", "Infinity", "1e309", "1e-400", "unknown"})
    void resolveAndValidate_whenBuybackHasNoPositiveOfferPrice_refusesIt(String actionPrice) {
        // Given
        CorporateActionDto dto = buybackWithWindow();
        dto.setActionPrice(actionPrice);

        // When / Then
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "buyback", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("positive offer price");
    }

    @Test
    void resolveAndValidate_whenBuybackUsesActionPrice_acceptsItWithoutExplicitLegs() {
        // Given
        CorporateActionDto dto = buybackWithWindow();
        dto.setActionPrice("10000.50");

        // When
        List<CorporateActionLegEntity> legs = CorporateActionLegShapes.resolveAndValidate(dto, "buyback", isin -> { });

        // Then
        assertThat(legs).isEmpty();
    }

    @Test
    void resolveAndValidate_whenBuybackUsesCashPerUnit_acceptsItWithoutActionPrice() {
        // Given
        CorporateActionDto dto = buybackWithWindow();
        dto.setLegs(List.of(new CorporateActionLegDto(
                CorporateActionLegKind.CASH_PER_UNIT, null, null, null, null, null, null,
                new BigDecimal("10000"), null, null, null, null)));

        // When
        List<CorporateActionLegEntity> legs = CorporateActionLegShapes.resolveAndValidate(dto, "buyback", isin -> { });

        // Then
        assertThat(legs).singleElement().satisfies(leg -> {
            assertThat(leg.getKind()).isEqualTo(CorporateActionLegKind.CASH_PER_UNIT);
            assertThat(leg.getCashPerUnit()).isEqualByComparingTo("10000");
        });
    }

    @Test
    void resolveAndValidate_whenCashOrCallOrLapseLegMissesRequiredFields_throwsIllegalArgument() {
        // Given
        CorporateActionDto cashDto = new CorporateActionDto();
        cashDto.setType(CorporateActionType.DIVIDEND);
        cashDto.setLegs(List.of(new CorporateActionLegDto(
                CorporateActionLegKind.CASH_PER_UNIT, null, null, null, null, null, null,
                BigDecimal.ZERO, null, null, null, null)));

        CorporateActionDto lapseDto = new CorporateActionDto();
        lapseDto.setType(CorporateActionType.RIGHTS_ISSUANCE);
        lapseDto.setLegs(List.of(new CorporateActionLegDto(
                CorporateActionLegKind.LAPSE, null, null, null, null, null, null,
                null, null, null, null, null)));

        // When / Then
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(cashDto, "ca-4", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cashPerUnit");
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(lapseDto, "ca-5", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lapseDate");
    }

    @Test
    void resolveAndValidate_whenMergerLegsAreWellFormed_storesTheTargetLeg() {
        // Given — one target leg carrying the whole cost (W-540i1)
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.MERGER);
        dto.setLegs(List.of(instrumentLeg("NEWCO", "1:1", "100")));

        // When
        List<CorporateActionLegEntity> legs = CorporateActionLegShapes.resolveAndValidate(dto, "merger", isin -> { });

        // Then
        assertThat(legs).singleElement().satisfies(leg -> {
            assertThat(leg.getKind()).isEqualTo(CorporateActionLegKind.TO_INSTRUMENT);
            assertThat(leg.getTargetStockCode()).isEqualTo("NEWCO");
            assertThat(leg.getRatio()).isEqualTo("1:1");
            assertThat(leg.getCostSharePercent()).isEqualByComparingTo("100");
        });
    }

    @Test
    void resolveAndValidate_whenConsolidationWithCashHasItsCashLeg_storesBothLegs() {
        // Given — a consolidation leg and the cash paid per unit (W-540i1)
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.CONSOLIDATION_WITH_CASH);
        dto.setLegs(List.of(instrumentLeg("OLDCO", "1:2", "100"), cashLeg("25")));

        // When
        List<CorporateActionLegEntity> legs = CorporateActionLegShapes.resolveAndValidate(dto, "consolidation", isin -> { });

        // Then
        assertThat(legs).hasSize(2);
        assertThat(legs.get(0).getKind()).isEqualTo(CorporateActionLegKind.TO_INSTRUMENT);
        assertThat(legs.get(1).getKind()).isEqualTo(CorporateActionLegKind.CASH_PER_UNIT);
        assertThat(legs.get(1).getCashPerUnit()).isEqualByComparingTo("25");
    }

    @Test
    void resolveAndValidate_whenSchemeMergerLegsAreWellFormed_storesTheTargetLeg() {
        // Given — a mutual-fund scheme merger, whose units may be fractional (W-540i1)
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.SCHEME_MERGER);
        dto.setLegs(List.of(instrumentLeg("TARGETSCHEME", "3:2", "100")));

        // When
        List<CorporateActionLegEntity> legs = CorporateActionLegShapes.resolveAndValidate(dto, "scheme", isin -> { });

        // Then
        assertThat(legs).singleElement().satisfies(leg -> assertThat(leg.getTargetStockCode()).isEqualTo("TARGETSCHEME"));
    }

    @Test
    void resolveAndValidate_whenSegregatedPortfolioSplitsCost_storesBothLegs() {
        // Given — the main scheme and the segregated scheme, 100 % of the cost between them (W-540i1)
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.SEGREGATED_PORTFOLIO);
        dto.setLegs(List.of(instrumentLeg("MAINSCHEME", "1:1", "90"), instrumentLeg("SIDEPOCKET", "1:1", "10")));

        // When
        List<CorporateActionLegEntity> legs = CorporateActionLegShapes.resolveAndValidate(dto, "segregated", isin -> { });

        // Then
        assertThat(legs).hasSize(2);
        assertThat(legs.get(0).getCostSharePercent()).isEqualByComparingTo("90");
        assertThat(legs.get(1).getCostSharePercent()).isEqualByComparingTo("10");
    }

    @Test
    void resolveAndValidate_whenAConversionNamesNoLegs_throwsIllegalArgument() {
        // Given — a merger with no typed legs (W-540i1)
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.MERGER);

        // When / Then
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "merger", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("requires its typed legs");
    }

    @Test
    void resolveAndValidate_whenMergerNamesTwoInstrumentLegs_throwsIllegalArgument() {
        // Given — one target too many (W-540i1)
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.MERGER);
        dto.setLegs(List.of(instrumentLeg("NEWCO", "1:1", "100"), instrumentLeg("OTHER", "1:1", "100")));

        // When / Then
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "merger", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly one TO_INSTRUMENT leg");
    }

    @Test
    void resolveAndValidate_whenMergerCostShareIsNotWhole_throwsIllegalArgument() {
        // Given — a merger keeping less than the whole cost (W-540i1)
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.MERGER);
        dto.setLegs(List.of(instrumentLeg("NEWCO", "1:1", "80")));

        // When / Then
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "merger", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("costSharePercent 100");
    }

    @Test
    void resolveAndValidate_whenConsolidationWithCashHasNoCashLeg_throwsIllegalArgument() {
        // Given — a consolidation whose cash payout is missing (W-540i1)
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.CONSOLIDATION_WITH_CASH);
        dto.setLegs(List.of(instrumentLeg("OLDCO", "1:2", "100")));

        // When / Then
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "consolidation", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CASH_PER_UNIT leg");
    }

    @Test
    void resolveAndValidate_whenSegregatedPortfolioCostSharesDoNotSumTo100_throwsIllegalArgument() {
        // Given — the two schemes keep 90 % between them (W-540i1)
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.SEGREGATED_PORTFOLIO);
        dto.setLegs(List.of(instrumentLeg("MAINSCHEME", "1:1", "60"), instrumentLeg("SIDEPOCKET", "1:1", "30")));

        // When / Then
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "segregated", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sum to 100");
    }

    @Test
    void resolveAndValidate_whenRightsCostIsPositive_rejectsLeg() {
        // Given
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.RIGHTS_ENTITLEMENT);
        dto.setLegs(List.of(instrumentLeg("PARENT-RE", "1:5", "1")));

        // When / Then
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "rights", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("zero cost");
    }

    @Test
    void resolveAndValidate_whenLapseDateDiffersFromExDate_rejectsLeg() {
        // Given
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.RIGHTS_ENTITLEMENT_LAPSE);
        dto.setExDate(LocalDate.of(2026, 1, 1));
        dto.setLegs(List.of(new CorporateActionLegDto(CorporateActionLegKind.LAPSE, null, null, null, null, null, null,
                null, null, null, null, LocalDate.of(2026, 1, 2))));

        // When / Then
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "lapse", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ex-date");
    }

    @Test
    void resolveAndValidate_whenCallAndConversionShareDate_acceptsBothLegs() {
        // Given
        LocalDate due = LocalDate.of(2026, 1, 1);
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.PARTLY_PAID_CALL);
        dto.setExDate(due);
        CorporateActionLegDto call = new CorporateActionLegDto(CorporateActionLegKind.CALL, null, null, null, null, null, null,
                null, null, BigDecimal.ONE, due, null);
        dto.setLegs(List.of(call, instrumentLeg("FULL", "1:1", "100")));

        // When / Then
        assertThat(CorporateActionLegShapes.resolveAndValidate(dto, "call", isin -> { })).hasSize(2);
        dto.setExDate(due.plusDays(1));
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "call", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ex-date");
    }

    @Test
    void resolveAndValidate_whenBondHasFaceValueAndCash_acceptsBothLegs() {
        // Given
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.BOND_FACE_VALUE_REDUCTION);
        CorporateActionLegDto face = new CorporateActionLegDto(CorporateActionLegKind.FACE_VALUE_TO, null, null, null, null, null, null,
                null, BigDecimal.TEN, null, null, null);
        dto.setLegs(List.of(face, cashLeg("5")));

        // When / Then
        assertThat(CorporateActionLegShapes.resolveAndValidate(dto, "bond", isin -> { })).hasSize(2);
        dto.setLegs(List.of(face, cashLeg("5"), cashLeg("5")));
        assertThatThrownBy(() -> CorporateActionLegShapes.resolveAndValidate(dto, "bond", isin -> { }))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Invalid legs");
    }

    private static CorporateActionLegDto instrumentLeg(String stockCode, String ratio, String costSharePercent) {
        return new CorporateActionLegDto(CorporateActionLegKind.TO_INSTRUMENT, stockCode, stockCode + " Ltd", null, ratio,
                new BigDecimal(costSharePercent), null, null, null, null, null, null);
    }

    private static CorporateActionLegDto cashLeg(String cashPerUnit) {
        return new CorporateActionLegDto(CorporateActionLegKind.CASH_PER_UNIT, null, null, null, null, null, null,
                new BigDecimal(cashPerUnit), null, null, null, null);
    }

    private static CorporateActionDto buybackWithWindow() {
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.BUYBACK);
        dto.setWindowOpens(LocalDate.of(2024, 3, 6));
        dto.setWindowSettles(LocalDate.of(2024, 3, 20));
        return dto;
    }
}
