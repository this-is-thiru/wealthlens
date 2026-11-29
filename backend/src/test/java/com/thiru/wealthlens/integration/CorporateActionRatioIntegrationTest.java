package com.thiru.wealthlens.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thiru.wealthlens.corporate.dto.CorporateActionDto;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.service.CorporateActionService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A bonus's and a demerger's ratios are refused when the action is added, in words, rather than stored and failing at a user's
 * perform in Java's (W-381b). The ITC / ITC Hotels price ratio, 86.49:13.51, is the one {@code CorporateActionGapAuditIntegrationTest} uses.
 */
class CorporateActionRatioIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private CorporateActionService corporateActionService;

    private static CorporateActionDto bonusWithRatio(String ratio) {
        CorporateActionDto bonus = new CorporateActionDto();
        bonus.setStockCode("RELIANCE");
        bonus.setType(CorporateActionType.BONUS);
        bonus.setRecordDate(LocalDate.of(2024, 1, 15));
        bonus.setExDate(LocalDate.of(2024, 1, 15));
        bonus.setAllotmentDate(LocalDate.of(2024, 1, 16));
        bonus.setRatio(ratio);
        return bonus;
    }

    private static CorporateActionDto demergerWith(String priceRatio, List<CorporateActionDto.DemergerStockDto> stocks) {
        CorporateActionDto demerger = new CorporateActionDto();
        demerger.setStockCode("ITC");
        demerger.setType(CorporateActionType.DEMERGER);
        demerger.setRecordDate(LocalDate.of(2025, 1, 6));
        demerger.setExDate(LocalDate.of(2025, 1, 6));
        demerger.setDemergerDetail(new CorporateActionDto.DemergerDetailDto("1:10", priceRatio, "ITC", "ITC", stocks));
        return demerger;
    }

    private static List<CorporateActionDto.DemergerStockDto> itcHotels() {
        return List.of(new CorporateActionDto.DemergerStockDto("ITCHOTELS", "ITC Hotels"));
    }

    @Test
    void addCorporateActionBonus_whenTheRatioIsNotWholeNumbers_refusesNamingTheForm() {
        // Given — stored before W-381b, it failed at a user's perform in Integer.parseInt's words
        CorporateActionDto bonus = bonusWithRatio("a:b");

        // When
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> corporateActionService.addCorporateAction(bonus));

        // Then
        assertEquals("A bonus ratio is new shares to shares held, two whole numbers above nil such as 1:1, but it was a:b",
                refused.getMessage());
        assertTrue(corporateActionRepository.findAll().isEmpty());
    }

    @Test
    void addCorporateActionBonus_whenTheRatioIsMissing_refusesNamingIt() {
        // Given — a NullPointerException (500) before W-381b
        CorporateActionDto bonus = bonusWithRatio(null);

        // When
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> corporateActionService.addCorporateAction(bonus));

        // Then
        assertEquals("A bonus ratio is new shares to shares held, two whole numbers above nil such as 1:1, but it was missing",
                refused.getMessage());
    }

    @Test
    void addCorporateActionDemerger_whenThePriceRatioIsNotPerCentsOfTheWholeCost_refusesNamingTheForm() {
        // Given — 4:1 would price the main lot at 400 % of its cost; 80:20.01 is 100.01 %; 0:100 leaves the main company nil
        for (String priceRatio : List.of("4:1", "80:20.01", "0:100", "a:b")) {
            CorporateActionDto demerger = demergerWith(priceRatio, itcHotels());

            // When
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                    () -> corporateActionService.addCorporateAction(demerger), priceRatio);

            // Then
            assertEquals("A demerger's price ratio is the per cent of cost each company keeps, main first, such as 86.49:13.51, adding"
                    + " up to 100, but it was " + priceRatio, refused.getMessage());
        }
        assertTrue(corporateActionRepository.findAll().isEmpty());
    }

    @Test
    void addCorporateActionDemerger_whenThePriceRatioApportionsTheWholeCost_addsIt() {
        // Given — ITC / ITC Hotels, 86.49 + 13.51 = 100.00
        CorporateActionDto demerger = demergerWith("86.49:13.51", itcHotels());
        demerger.setPriority(1);

        // When
        String added = corporateActionService.addCorporateAction(demerger);

        // Then
        assertEquals("Corporate action: DEMERGER added successfully for stock: ITC", added);
    }

    @Test
    void addCorporateActionDemerger_whenThePriceRatioIsMissing_refusesNamingIt() {
        // Given — a NullPointerException (500) before W-381b
        CorporateActionDto demerger = demergerWith(null, itcHotels());

        // When
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> corporateActionService.addCorporateAction(demerger));

        // Then
        assertEquals("A demerger's price ratio is the per cent of cost each company keeps, main first, such as 86.49:13.51, adding"
                + " up to 100, but it was missing", refused.getMessage());
    }

    @Test
    void addCorporateActionDemerger_whenNoStockIsNamed_refusesNamingIt() {
        // Given — a NullPointerException (500) before W-381b
        CorporateActionDto demerger = demergerWith("86.49:13.51", null);

        // When
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> corporateActionService.addCorporateAction(demerger));

        // Then
        assertEquals("A demerger names the stock it allots, but none was given", refused.getMessage());
    }
}
