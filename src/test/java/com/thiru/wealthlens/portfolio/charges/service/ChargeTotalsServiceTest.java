package com.thiru.wealthlens.portfolio.charges.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeCategory;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeHistoryFilter;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeCodeTotal;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeTotalsResponse;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeCatalogueEntity;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeCatalogueRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
class ChargeTotalsServiceTest {

    private static final String EMAIL = "totals@example.com";
    private static final LocalDate FROM = LocalDate.of(2025, 4, 1);
    private static final LocalDate TO = LocalDate.of(2025, 6, 30);
    private static final ChargeHistoryFilter FILTER = new ChargeHistoryFilter(FROM, TO, AssetType.EQUITY, "holder-1", "infy", true, null);

    @Mock
    private UserChargeService userChargeService;

    @Mock
    private ChargeCatalogueRepository chargeCatalogueRepository;

    @InjectMocks
    private ChargeTotalsService service;

    @Test
    void totals_whenSeveralTradesShareACode_addsEachCodeAndCountsTheRowWithoutAFigure() {
        // Given -- 12.38 + 21.50 charged on two trades, and a third no rate card priced; worth 10,000 + 21,000 + 4,000
        givenHistory(worth(10_000, charge(12.38, ChargeResolution.RESOLVED, Map.of("STT", 10.0, "GST", 2.38))),
                worth(21_000, charge(21.50, ChargeResolution.RESOLVED, Map.of("STT", 21.0, "OLD_FEE", 0.50))),
                worth(4_000, charge(0, ChargeResolution.NO_SCHEDULE, Map.of())));
        when(chargeCatalogueRepository.findAll()).thenReturn(List.of(entry("STT", ChargeCategory.STATUTORY), entry("GST", ChargeCategory.TAX)));

        // When
        ChargeTotalsResponse totals = service.totals(EMAIL, FILTER);

        // Then -- the largest first; a code the catalogue does not know keeps its amount and has no category
        assertThat(totals.charges()).isEqualTo(3);
        assertThat(totals.withoutFigure()).isEqualTo(1);
        assertMoney(33.88, totals.totalCharges());
        assertMoney(35_000, totals.turnover());
        assertMoney(4_000, totals.turnoverWithoutFigure());
        assertThat(totals.byCode()).extracting(ChargeCodeTotal::code).containsExactly("STT", "GST", "OLD_FEE");
        assertThat(totals.byCode()).extracting(ChargeCodeTotal::category).containsExactly(ChargeCategory.STATUTORY, ChargeCategory.TAX, null);
        assertMoney(31.0, totals.byCode().getFirst().amount());
        assertThat(totals.byCode().getFirst().displayName()).isEqualTo("Name of STT");
        assertThat(totals.byCode().getLast().displayName()).isNull();
    }

    @Test
    void totals_whenNothingWasCharged_isZeroWithNoCodes() {
        // Given
        givenHistory();
        when(chargeCatalogueRepository.findAll()).thenReturn(List.of());

        // When
        ChargeTotalsResponse totals = service.totals(EMAIL, FILTER);

        // Then
        assertThat(totals.charges()).isZero();
        assertMoney(0, totals.totalCharges());
        assertThat(totals.byCode()).isEmpty();
    }

    private void givenHistory(UserChargeEntity... charges) {
        when(userChargeService.searchHistory(eq(EMAIL), eq(FILTER), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(charges)));
    }

    private static UserChargeEntity charge(double total, ChargeResolution resolution, Map<String, Double> amounts) {
        UserChargeEntity charge = new UserChargeEntity();
        charge.setTotalCharges(total);
        charge.setResolution(resolution);
        charge.setAmountByCode(amounts);
        return charge;
    }

    private static UserChargeEntity worth(double turnover, UserChargeEntity charge) {
        charge.setTurnover(turnover);
        return charge;
    }

    private static ChargeCatalogueEntity entry(String code, ChargeCategory category) {
        ChargeCatalogueEntity entry = new ChargeCatalogueEntity();
        entry.setCode(code);
        entry.setDisplayName("Name of " + code);
        entry.setCategory(category);
        return entry;
    }
}
