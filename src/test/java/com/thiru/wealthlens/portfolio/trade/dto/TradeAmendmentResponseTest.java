package com.thiru.wealthlens.portfolio.trade.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.entity.TradeAmendmentEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class TradeAmendmentResponseTest {

    @Test
    void from_whenChargesWereEnteredByCode_givesNoFieldsOfTheTrade() {
        // Given: what that kind stores is a list of the sale's rows
        TradeAmendmentEntity row = row(AmendmentKind.CHARGES_BY_CODE, "[{\"saleRowId\":\"r1\",\"buyCharges\":{}}]");

        // When
        TradeAmendmentResponse response = TradeAmendmentResponse.from(row, new TransactionEntity());

        // Then
        assertThat(response.fieldsBefore()).isNull();
        assertThat(response.fieldsAfter()).isNull();
        assertThat(response.before()).contains("saleRowId");
    }

    @Test
    void from_whenADayWasSetOff_passesByThePartItSplitOff() {
        // Given
        TradeAmendmentEntity row = row(AmendmentKind.SAME_DAY_SET_OFF,
                "{\"quantity\":6.0,\"tradeNature\":\"INTRADAY\",\"intradayPart\":{\"transactionId\":\"t2\",\"quantity\":4.0}}");

        // When
        TradeAmendmentResponse response = TradeAmendmentResponse.from(row, new TransactionEntity());

        // Then
        assertThat(response.fieldsAfter().quantity()).isEqualTo(6.0);
        assertThat(response.fieldsAfter().tradeNature()).isEqualTo(TradeNature.INTRADAY);
    }

    private static TradeAmendmentEntity row(AmendmentKind kind, String json) {
        TradeAmendmentEntity row = new TradeAmendmentEntity();
        row.setKind(kind);
        row.setBeforeJson(json);
        row.setAfterJson(json);
        return row;
    }
}
