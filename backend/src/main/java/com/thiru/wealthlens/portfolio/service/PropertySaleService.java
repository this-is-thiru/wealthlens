package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.PropertyAgreement;
import com.thiru.wealthlens.portfolio.dto.PropertyImprovement;
import com.thiru.wealthlens.portfolio.dto.PropertyPayment;
import com.thiru.wealthlens.portfolio.dto.PropertySaleRequest;
import com.thiru.wealthlens.portfolio.dto.PropertySaleResponse;
import com.thiru.wealthlens.portfolio.dto.PropertyValuation;
import com.thiru.wealthlens.portfolio.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.PropertyExpense;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.dto.enums.AccountType;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records the sale of a land or building as the one {@code trade_outcomes} row the capital-gains summary reads (W-088g9,
 * D-434). A property is not a broker trade ({@link AssetType#NOT_A_BROKER_TRADE}): no holding, lot or P&L entry is
 * written, and the row's expenses are kept by code so that the tax side's rows, not this class, decide what each one is.
 *
 * <p>A purchase only: a gift or inheritance would need a previous owner's cost and date, which this entry does not carry.
 * The row's id is a digest of the sale's identity, so the same sale posted twice is refused rather than taxed twice; a
 * sale entered wrongly is removed and entered again (W-225, D-1200).
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class PropertySaleService {

    private static final List<String> EXPENSE_CODES = Arrays.stream(PropertyExpense.values()).map(Enum::name).toList();

    private final TradeOutcomeRepository tradeOutcomeRepository;

    /**
     * Saves the sale's row.
     *
     * @return a sentence naming what was recorded
     * @throws BadRequestException if the sale is malformed or already recorded
     */
    public String recordSale(UserMail userMail, PropertySaleRequest request) {
        requireWellFormed(request);
        TradeOutcomeEntity row = rowOf(userMail.getEmail(), request);
        if (tradeOutcomeRepository.existsById(row.getId())) {
            throw new BadRequestException("The sale of " + row.getStockCode() + " bought on " + row.getBuyDate()
                    + " and sold on " + row.getSellDate() + " is already recorded");
        }
        tradeOutcomeRepository.save(row);
        log.info("Recorded a property sale for {} sold on {}", userMail.getEmail(), row.getSellDate());
        return "Property sale recorded: " + row.getStockCode();
    }

    /** The user's property sales, the latest sale first, the id breaking a tie. */
    @Transactional(readOnly = true)
    public Page<PropertySaleResponse> sales(UserMail userMail, Pageable pageable) {
        Pageable latestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Order.desc("sellDate"), Sort.Order.asc("id")));
        return tradeOutcomeRepository.findByEmailAndAssetType(userMail.getEmail(), AssetType.LAND_OR_BUILDING, latestFirst)
                .map(PropertySaleResponse::from);
    }

    /**
     * Removes one of the user's property sales — its one row; nothing else was written for it.
     *
     * @return a sentence naming what was removed
     * @throws BadRequestException if the user has no property sale with that id
     */
    public String removeSale(UserMail userMail, String id) {
        TradeOutcomeEntity row = tradeOutcomeRepository
                .findByIdAndEmailAndAssetType(id, userMail.getEmail(), AssetType.LAND_OR_BUILDING)
                .orElseThrow(() -> new BadRequestException("No property sale " + id + " of yours"));
        tradeOutcomeRepository.delete(row);
        log.info("Removed a property sale for {} sold on {}", userMail.getEmail(), row.getSellDate());
        return "Property sale removed: " + row.getStockCode();
    }

    private static void requireWellFormed(PropertySaleRequest request) {
        if (request.getPropertyName() == null || request.getPropertyName().isBlank()) {
            throw new BadRequestException("A property sale needs the property's name");
        }
        if (request.getAcquiredOn() == null || request.getTransferredOn() == null) {
            throw new BadRequestException("A property sale needs both the date it was bought and the date it was sold");
        }
        if (!request.getTransferredOn().isAfter(request.getAcquiredOn())) {
            throw new BadRequestException("A property is sold after it is bought, but it was bought on "
                    + request.getAcquiredOn() + " and sold on " + request.getTransferredOn());
        }
        if (request.getCostRupees() <= 0 || request.getConsiderationRupees() <= 0) {
            throw new BadRequestException("A property sale needs a cost and a sale price above nil");
        }
        if (request.getStampDutyValueRupees() == null || request.getStampDutyValueRupees() <= 0) {
            throw new BadRequestException("A property sale needs its stamp duty value above nil: the value the stamp"
                    + " authority adopted or assessed for the sale");
        }
        requireExpenses(request.getAcquisitionExpenses());
        requireExpenses(request.getTransferExpenses());
        requireImprovements(request);
        requireValuation(request.getValuation());
        requireAgreement(request);
    }

    /** An agreement, where entered, dated by the sale with a value above nil; whether it is taken is the tax side's (W-088g6b). */
    private static void requireAgreement(PropertySaleRequest request) {
        PropertyAgreement agreement = request.getAgreement();
        if (agreement == null) {
            return;
        }
        if (agreement.agreedOn() == null || agreement.stampDutyValueRupees() <= 0 || agreement.payments() == null) {
            throw new BadRequestException("An agreement needs its date, the stamp duty value on that date above nil and its"
                    + " payments; leave the payments empty if there were none");
        }
        if (agreement.agreedOn().isAfter(request.getTransferredOn())) {
            throw new BadRequestException("An agreement fixing the price comes on or before the sale, but it is dated "
                    + agreement.agreedOn() + " and the sale " + request.getTransferredOn());
        }
        requirePayments(agreement.payments(), request);
    }

    /** Each payment dated by the sale, above nil and in a named mode, and together no more than the price (W-088g6b). */
    private static void requirePayments(List<PropertyPayment> payments, PropertySaleRequest request) {
        for (PropertyPayment payment : payments) {
            if (payment == null || payment.paidOn() == null || payment.rupees() <= 0 || payment.mode() == null) {
                throw new BadRequestException("A payment needs the date it was made, an amount above nil and its mode");
            }
            if (payment.paidOn().isAfter(request.getTransferredOn())) {
                throw new BadRequestException("A payment towards the price is made by the sale on "
                        + request.getTransferredOn() + ", but one is dated " + payment.paidOn());
            }
        }
        double paid = payments.stream().mapToDouble(PropertyPayment::rupees).sum();
        if (paid > request.getConsiderationRupees()) {
            throw new BadRequestException("The payments towards the price add up to more than the sale price");
        }
    }

    /** A valuation, where entered, dated and above nil; whether it can be taken as the cost is the tax side's (W-088g8). */
    private static void requireValuation(PropertyValuation valuation) {
        if (valuation != null && (valuation.valuedOn() == null || valuation.fairMarketValueRupees() <= 0
                || valuation.stampDutyValueRupees() != null && valuation.stampDutyValueRupees() <= 0)) {
            throw new BadRequestException("A valuation needs the date it is for, a fair market value above nil and, where"
                    + " one is given, a stamp-duty value above nil");
        }
    }

    /** Each improvement dated within the ownership and above nil; whether it counts is the tax side's (W-088g7). */
    private static void requireImprovements(PropertySaleRequest request) {
        if (request.getImprovements() == null) {
            throw new BadRequestException("A property sale's improvements are a list of date and cost; leave it out or"
                    + " empty if there were none");
        }
        for (PropertyImprovement improvement : request.getImprovements()) {
            if (improvement == null || improvement.improvedOn() == null || improvement.costRupees() <= 0) {
                throw new BadRequestException("An improvement needs the date it was made and a cost above nil");
            }
            if (improvement.improvedOn().isBefore(request.getAcquiredOn())
                    || improvement.improvedOn().isAfter(request.getTransferredOn())) {
                throw new BadRequestException("An improvement is made while the property is owned, between "
                        + request.getAcquiredOn() + " and " + request.getTransferredOn() + ", but one is dated "
                        + improvement.improvedOn());
            }
        }
    }

    private static void requireExpenses(Map<String, Double> expenses) {
        if (expenses == null) {
            throw new BadRequestException("A property sale's expenses are a map of code to rupees; leave it out or"
                    + " empty if there were none");
        }
        expenses.forEach((code, rupees) -> {
            if (!EXPENSE_CODES.contains(code)) {
                throw new BadRequestException("The expense " + code + " is not one of " + EXPENSE_CODES);
            }
            if (rupees == null || rupees < 0) {
                throw new BadRequestException("The expense " + code + " needs an amount of nil or more");
            }
        });
    }

    private static TradeOutcomeEntity rowOf(String email, PropertySaleRequest request) {
        String name = request.getPropertyName().strip();
        LocalDate acquiredOn = request.getAcquiredOn();
        LocalDate transferredOn = request.getTransferredOn();
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId("property-sale:" + TradeFingerprint.sha256(String.join("|", email, name, acquiredOn.toString(),
                transferredOn.toString())));
        row.setEmail(email);
        row.setStockCode(name);
        row.setStockName(name);
        row.setAssetType(AssetType.LAND_OR_BUILDING);
        row.setPropertyKind(request.getPropertyKind());
        row.setAccountType(AccountType.SELF);
        row.setFinancialYear(FinancialYear.containing(transferredOn).label());
        row.setHoldingPeriodDays(ChronoUnit.DAYS.between(acquiredOn, transferredOn));
        row.setAcquisitionMode(AcquisitionMode.PURCHASE);
        row.setCorporateActionDerived(false);
        buySide(row, request);
        sellSide(row, request);
        figures(row);
        return row;
    }

    private static void buySide(TradeOutcomeEntity row, PropertySaleRequest request) {
        double cost = TMoney.scale(request.getCostRupees());
        Map<String, Double> expenses = scaled(request.getAcquisitionExpenses());
        row.setOriginalBuyPrice(cost);
        row.setCorporateActionAdjustedBuyPrice(cost);
        row.setBuyQuantity(1.0);
        row.setBuyDate(request.getAcquiredOn());
        row.setBuyChargeBreakup(expenses);
        row.setBuyBrokerCharges(TMoney.sum(expenses.values()));
        row.setImprovements(request.getImprovements().stream()
                .map(improvement -> new PropertyImprovement(improvement.improvedOn(), TMoney.scale(improvement.costRupees())))
                .toList());
        PropertyValuation valuation = request.getValuation();
        if (valuation != null) {
            row.setValuationDate(valuation.valuedOn());
            row.setValuationFairMarketValue(TMoney.scale(valuation.fairMarketValueRupees()));
            row.setValuationStampDutyValue(valuation.stampDutyValueRupees() == null ? null
                    : TMoney.scale(valuation.stampDutyValueRupees()));
        }
    }

    private static void sellSide(TradeOutcomeEntity row, PropertySaleRequest request) {
        Map<String, Double> expenses = scaled(request.getTransferExpenses());
        row.setSellPrice(TMoney.scale(request.getConsiderationRupees()));
        row.setStampDutyValue(TMoney.scale(request.getStampDutyValueRupees()));
        PropertyAgreement agreement = request.getAgreement();
        if (agreement != null) {
            row.setAgreement(new PropertyAgreement(agreement.agreedOn(), TMoney.scale(agreement.stampDutyValueRupees()),
                    agreement.payments().stream()
                            .map(payment -> new PropertyPayment(payment.paidOn(), TMoney.scale(payment.rupees()),
                                    payment.mode()))
                            .toList()));
        }
        row.setSellQuantity(1.0);
        row.setSellDate(request.getTransferredOn());
        row.setSellChargeBreakup(expenses);
        row.setSellBrokerCharges(TMoney.sum(expenses.values()));
    }

    /** The product's own totals, as a broker trade's row carries them; the tax side does not read these. */
    private static void figures(TradeOutcomeEntity row) {
        double totalBuy = TMoney.add(row.getCorporateActionAdjustedBuyPrice(), row.getBuyBrokerCharges());
        double totalSell = TMoney.add(row.getSellPrice(), -row.getSellBrokerCharges());
        double netProfit = TMoney.add(totalSell, -totalBuy);
        row.setTotalBuyValue(totalBuy);
        row.setTotalSellValue(totalSell);
        row.setNetProfit(netProfit);
        row.setProfitPercentage(netProfit / totalBuy * 100);
    }

    private static Map<String, Double> scaled(Map<String, Double> expenses) {
        Map<String, Double> scaled = new LinkedHashMap<>();
        expenses.forEach((code, rupees) -> scaled.put(code, TMoney.scale(rupees)));
        return scaled;
    }
}
