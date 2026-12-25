package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.PropertyKind;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * A recorded property sale as its owner entered it, with the id that removes it (W-225, D-1200; W-088i4). The stamp duty value is
 * absent on a sale stored before it was asked for (W-088g6), and the improvements empty on one stored before they were (W-088g7); the valuation is absent where none was entered (W-088g8), and the agreement where none was (W-088g6b); the previous
 * owner is absent on a purchase (W-226), and the amount taxed on receipt where none was entered (W-453b). The figures
 * are those of {@link PropertySaleRequest}, whose holder left out is the login's own, named here (W-707); the row's own totals are the product's and are not repeated.
 */
public record PropertySaleResponse(String id, String propertyName, LocalDate acquiredOn, AcquisitionMode acquisitionMode,
        double costRupees,
        Map<String, Double> acquisitionExpenses, LocalDate transferredOn, double considerationRupees,
        Map<String, Double> transferExpenses, Double stampDutyValueRupees, PropertyAgreement agreement,
        List<PropertyImprovement> improvements,
        PropertyValuation valuation, PropertyPreviousOwner previousOwner, Double taxedOnReceiptRupees,
        PropertyKind propertyKind, String accountHolderId) {

    public PropertySaleResponse {
        acquisitionExpenses = Map.copyOf(acquisitionExpenses);
        transferExpenses = Map.copyOf(transferExpenses);
        improvements = List.copyOf(improvements);
    }

    public static PropertySaleResponse from(TradeOutcomeEntity row) {
        return new PropertySaleResponse(row.getId(), row.getStockName(), row.getBuyDate(),
                row.getAcquisitionMode(), row.getOriginalBuyPrice(),
                row.getBuyChargeBreakup(), row.getSellDate(), row.getSellPrice(), row.getSellChargeBreakup(),
                row.getStampDutyValue(), row.getAgreement(), row.getImprovements(), PropertyValuation.storedOn(row).orElse(null),
                row.getPreviousOwner(), row.getTaxedOnReceipt(), row.getPropertyKind(),
                row.getAccountHolderId());
    }
}
