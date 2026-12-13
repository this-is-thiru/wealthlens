package com.thiru.wealthlens.corporate.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.corporate.dto.CorporateActionDto;
import com.thiru.wealthlens.corporate.dto.CorporateActionLegDto;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionLegEntity;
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
                List.of(new CorporateActionDto.DemergerStockDto("ITCHOTELS", "ITC Hotels", "INE379A01028"))));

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

    private static CorporateActionDto buybackWithWindow() {
        CorporateActionDto dto = new CorporateActionDto();
        dto.setType(CorporateActionType.BUYBACK);
        dto.setWindowOpens(LocalDate.of(2024, 3, 6));
        dto.setWindowSettles(LocalDate.of(2024, 3, 20));
        return dto;
    }
}
