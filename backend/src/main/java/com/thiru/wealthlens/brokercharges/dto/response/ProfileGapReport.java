package com.thiru.wealthlens.brokercharges.dto.response;

import com.thiru.wealthlens.brokercharges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.brokercharges.dto.enums.ProfileGapReason;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import java.time.LocalDate;
import java.util.List;

/**
 * What a review of the stored charges without a scheme profile did (W-666).
 *
 * @param settled the charges that are gaps no more, their amounts as they were
 * @param left the charges it did not touch, each with why
 */
public record ProfileGapReport(int settled, List<Left> left) {

    public record Left(String transactionId, String stockCode, ChargeEvent event, LocalDate transactionDate, ProfileGapReason reason) {

        public static Left of(UserChargeEntity charge, ProfileGapReason reason) {
            return new Left(charge.getTransactionId(), charge.getStockCode(), charge.getEvent(), charge.getTransactionDate(), reason);
        }
    }
}
