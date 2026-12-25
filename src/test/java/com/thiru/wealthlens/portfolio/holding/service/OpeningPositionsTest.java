package com.thiru.wealthlens.portfolio.holding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Unit tests for {@link OpeningPositions#saveResidual} (W-602 C4). */
@ExtendWith(MockitoExtension.class)
class OpeningPositionsTest {

    @Mock
    private SecurityMovementRepository movements;

    private OpeningPositions openings;

    @BeforeEach
    void setUp() {
        openings = new OpeningPositions(movements);
        when(movements.saveAndFlush(any(SecurityMovementEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void saveResidual_whenTotalCostAndChargesStated_scalesToThePaisaAndCopiesFacts() {
        SecurityMovementEntity original = opening(150.0, null, 15_000.0, 100.0);

        SecurityMovementEntity residual = openings.saveResidual(original, 50.0, 100.0);

        assertThat(residual.getQuantity()).isEqualTo(50.0);
        assertThat(residual.getUnitCost()).isNull();
        assertThat(residual.getTotalCost()).isEqualTo(5_000.0);
        assertThat(residual.getCharges()).isEqualTo(33.33);
        assertThat(residual.getMovementDate()).isEqualTo(LocalDate.of(2020, 4, 1));
        assertThat(residual.getAcquisitionDate()).isEqualTo(LocalDate.of(2016, 1, 1));
        assertThat(residual.getAcquisitionDateBound()).isEqualTo(AcquisitionDateBound.ON_OR_BEFORE);
        assertThat(residual.getAcquisitionMode()).isEqualTo(AcquisitionMode.PURCHASE);
        assertThat(residual.getOpeningSource()).isEqualTo(OpeningSource.HAND);
        assertThat(residual.isVoided()).isFalse();
        assertThat(residual.getNotes()).isEqualTo("Residual of opening open-1 after a backfill derived 100");
    }

    @Test
    void saveResidual_whenUnitCostStated_keepsUnitCostUnchanged() {
        SecurityMovementEntity original = opening(150.0, 100.0, null, 0.0);

        SecurityMovementEntity residual = openings.saveResidual(original, 50.0, 100.0);

        assertThat(residual.getQuantity()).isEqualTo(50.0);
        assertThat(residual.getUnitCost()).isEqualTo(100.0);
        assertThat(residual.getTotalCost()).isNull();
        assertThat(residual.getCharges()).isEqualTo(0.0);
    }

    @Test
    void saveResidual_whenCostUnknown_preservesNullUnitAndTotalCost() {
        SecurityMovementEntity original = opening(150.0, null, null, 0.0);

        SecurityMovementEntity residual = openings.saveResidual(original, 50.0, 100.0);

        assertThat(residual.getQuantity()).isEqualTo(50.0);
        assertThat(residual.getUnitCost()).isNull();
        assertThat(residual.getTotalCost()).isNull();
    }

    private static SecurityMovementEntity opening(double qty, Double unitCost, Double totalCost, double charges) {
        SecurityMovementEntity entity = new SecurityMovementEntity();
        entity.setId("open-1");
        entity.setEmail("residual@example.com");
        entity.setAccountHolderId("holder-1");
        entity.setBrokerName(BrokerName.ZERODHA);
        entity.setAssetType(AssetType.EQUITY);
        entity.setStockCode("INFY");
        entity.setStockName("Infosys");
        entity.setIsin("INE009A01021");
        entity.setDirection(MovementDirection.CREDIT);
        entity.setReasonCode(MovementReasonCode.OPENING_POSITION);
        entity.setQuantity(qty);
        entity.setMovementDate(LocalDate.of(2020, 4, 1));
        entity.setAcquisitionDate(LocalDate.of(2016, 1, 1));
        entity.setAcquisitionDateBound(AcquisitionDateBound.ON_OR_BEFORE);
        entity.setAcquisitionMode(AcquisitionMode.PURCHASE);
        entity.setOpeningSource(OpeningSource.HAND);
        entity.setUnitCost(unitCost);
        entity.setTotalCost(totalCost);
        entity.setCharges(charges);
        entity.setVoided(false);
        return entity;
    }
}
