package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.dto.EntryRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyAgreement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyImprovement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyPayment;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyPreviousOwner;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRefusal;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleResponse;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleTotals;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyValuation;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PropertyExpense;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PropertySaleRefusalReason;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
 * <p>A purchase, or a property received by gift, will or inheritance with its previous owner's date, cost, expenses and
 * improvements (W-226); whether those are the seller's for the tax is the tax side's rule data. The row's id is a digest of the sale's identity, so the same sale posted twice is refused rather than taxed twice; a
 * sale entered wrongly is removed and entered again (W-225, D-1200).
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class PropertySaleService {

    private static final List<String> EXPENSE_CODES = Arrays.stream(PropertyExpense.values()).map(Enum::name).toList();

    /** The modes this entry takes: a purchase, or a receipt that has a previous owner (W-226, W-453c). */
    private static final Set<AcquisitionMode> RECEIVED = Set.of(AcquisitionMode.GIFT, AcquisitionMode.WILL,
            AcquisitionMode.INHERITANCE, AcquisitionMode.PARTITION, AcquisitionMode.LIQUIDATION, AcquisitionMode.DISSOLUTION);

    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final AccountHolders accountHolders;
    private final Clock clock;

    /**
     * Saves the sale's row.
     *
     * @return a sentence naming what was recorded
     * @throws BadRequestException if the sale is malformed or already recorded
     */
    public String recordSale(UserMail userMail, PropertySaleRequest request) {
        return "Property sale recorded: " + saved(userMail, request).getStockCode();
    }

    /** {@link #recordSale}, answering the sale as it is listed (W-933). */
    public PropertySaleResponse record(UserMail userMail, PropertySaleRequest request) {
        return PropertySaleResponse.from(saved(userMail, request));
    }

    private TradeOutcomeEntity saved(UserMail userMail, PropertySaleRequest request) {
        requireWellFormed(request);
        if (request.getTransferredOn().isAfter(LocalDate.now(clock))) {
            throw EntryRefusal.of(EntryRefusalReason.DATED_IN_THE_FUTURE,
                    "A property sale cannot be dated in the future: " + request.getTransferredOn());
        }
        AccountHolderEntity holder = accountHolders.resolve(userMail.getEmail(), Optional.ofNullable(request.getAccountHolderId()));
        TradeOutcomeEntity row = rowOf(userMail.getEmail(), request, holder);
        if (tradeOutcomeRepository.existsById(row.getId())) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.ALREADY_RECORDED, "The sale of " + row.getStockCode() + " bought on " + row.getBuyDate()
                    + " and sold on " + row.getSellDate() + " is already recorded");
        }
        tradeOutcomeRepository.save(row);
        log.info("Recorded a property sale: {}", row.getId());
        return row;
    }

    /** The user's property sales that hold {@code search} and were acquired in {@code acquisitionMode}, where given (W-729): the latest sale first, the id breaking a tie. */
    @Transactional(readOnly = true)
    public Page<PropertySaleResponse> sales(UserMail userMail, Optional<String> search, Optional<AcquisitionMode> acquisitionMode, Pageable pageable) {
        Pageable latestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Order.desc("sellDate"), Sort.Order.asc("id")));
        return tradeOutcomeRepository.findAll(new PropertySaleSearch(userMail, search, acquisitionMode).matching(), latestFirst)
                .map(PropertySaleResponse::from);
    }

    /** What the sales {@link #sales} would list for the same search add up to, over every page (W-837). */
    @Transactional(readOnly = true)
    public PropertySaleTotals totals(UserMail userMail, Optional<String> search, Optional<AcquisitionMode> acquisitionMode) {
        return PropertySaleTotals.of(tradeOutcomeRepository.findAll(new PropertySaleSearch(userMail, search, acquisitionMode).matching()));
    }

    /**
     * Removes one of the user's property sales — its one row; nothing else was written for it.
     *
     * @return a sentence naming what was removed
     * @throws BadRequestException if the user has no property sale with that id
     */
    public String removeSale(UserMail userMail, String id) {
        TradeOutcomeEntity row = owned(userMail, id);
        delete(row);
        return "Property sale removed: " + row.getStockCode();
    }

    /** {@link #removeSale}, answering the sale as it was listed (W-933). */
    public PropertySaleResponse remove(UserMail userMail, String id) {
        TradeOutcomeEntity row = owned(userMail, id);
        PropertySaleResponse removed = PropertySaleResponse.from(row);
        delete(row);
        return removed;
    }

    private TradeOutcomeEntity owned(UserMail userMail, String id) {
        return tradeOutcomeRepository
                .findByIdAndEmailAndAssetType(id, userMail.getEmail(), AssetType.LAND_OR_BUILDING)
                .orElseThrow(() -> PropertySaleRefusal.of(PropertySaleRefusalReason.NOT_ON_FILE, "No property sale " + id + " of yours"));
    }

    private void delete(TradeOutcomeEntity row) {
        tradeOutcomeRepository.delete(row);
        log.info("Removed a property sale: {}", row.getId());
    }

    private static void requireWellFormed(PropertySaleRequest request) {
        if (request.getPropertyName() == null || request.getPropertyName().isBlank()) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.NAME_MISSING, "A property sale needs the property's name");
        }
        if (request.getAcquiredOn() == null || request.getTransferredOn() == null) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.DATES_MISSING, "A property sale needs both the date it was bought and the date it was sold");
        }
        if (!request.getTransferredOn().isAfter(request.getAcquiredOn())) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.SOLD_BY_THE_PURCHASE_DAY, "A property is sold after it is bought, but it was bought on "
                    + request.getAcquiredOn() + " and sold on " + request.getTransferredOn());
        }
        if (request.getConsiderationRupees() <= 0) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.SALE_PRICE_MISSING, "A property sale needs a sale price above nil");
        }
        if (request.getStampDutyValueRupees() == null || request.getStampDutyValueRupees() <= 0) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.STAMP_DUTY_VALUE_MISSING, "A property sale needs its stamp duty value above nil: the value the stamp"
                    + " authority adopted or assessed for the sale");
        }
        requireExpenses(request.getAcquisitionExpenses());
        requireExpenses(request.getTransferExpenses());
        requireAcquisition(request);
        requireImprovements(request);
        requireValuation(request.getValuation());
        requireAgreement(request);
        if (request.getTaxedOnReceiptRupees() != null && request.getTaxedOnReceiptRupees() <= 0) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.TAXED_ON_RECEIPT_NOT_ABOVE_NIL, "The amount taxed as your income when you received the property must be above"
                    + " nil; leave it out where none was taxed");
        }
    }

    /** An agreement, where entered, dated by the sale with a value above nil; whether it is taken is the tax side's (W-088g6b). */
    private static void requireAgreement(PropertySaleRequest request) {
        PropertyAgreement agreement = request.getAgreement();
        if (agreement == null) {
            return;
        }
        if (agreement.agreedOn() == null || agreement.stampDutyValueRupees() <= 0 || agreement.payments() == null) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.AGREEMENT_INCOMPLETE, "An agreement needs its date, the stamp duty value on that date above nil and its"
                    + " payments; leave the payments empty if there were none");
        }
        if (agreement.agreedOn().isAfter(request.getTransferredOn())) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.AGREEMENT_AFTER_SALE, "An agreement fixing the price comes on or before the sale, but it is dated "
                    + agreement.agreedOn() + " and the sale " + request.getTransferredOn());
        }
        requirePayments(agreement.payments(), request);
    }

    /** Each payment dated by the sale, above nil and in a named mode, and together no more than the price (W-088g6b). */
    private static void requirePayments(List<PropertyPayment> payments, PropertySaleRequest request) {
        for (PropertyPayment payment : payments) {
            if (payment == null || payment.paidOn() == null || payment.rupees() <= 0 || payment.mode() == null) {
                throw PropertySaleRefusal.of(PropertySaleRefusalReason.PAYMENT_INCOMPLETE, "A payment needs the date it was made, an amount above nil and its mode");
            }
            if (payment.paidOn().isAfter(request.getTransferredOn())) {
                throw PropertySaleRefusal.of(PropertySaleRefusalReason.PAYMENT_AFTER_SALE, "A payment towards the price is made by the sale on "
                        + request.getTransferredOn() + ", but one is dated " + payment.paidOn());
            }
        }
        double paid = payments.stream().mapToDouble(PropertyPayment::rupees).sum();
        if (paid > request.getConsiderationRupees()) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.PAYMENTS_ABOVE_PRICE, "The payments towards the price add up to more than the sale price");
        }
    }

    /** A valuation, where entered, dated and above nil; whether it can be taken as the cost is the tax side's (W-088g8). */
    private static void requireValuation(PropertyValuation valuation) {
        if (valuation != null && (valuation.valuedOn() == null || valuation.fairMarketValueRupees() <= 0
                || valuation.stampDutyValueRupees() != null && valuation.stampDutyValueRupees() <= 0)) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.VALUATION_INCOMPLETE, "A valuation needs the date it is for, a fair market value above nil and, where"
                    + " one is given, a stamp-duty value above nil");
        }
    }

    /**
     * A purchase with its cost and no previous owner, or a property received by gift, will or inheritance with a previous
     * owner and no cost or acquisition expense of the user's own, since the law costs it at the previous owner's (W-226).
     */
    private static void requireAcquisition(PropertySaleRequest request) {
        AcquisitionMode mode = modeOf(request);
        PropertyPreviousOwner previousOwner = request.getPreviousOwner();
        if (mode == AcquisitionMode.PURCHASE) {
            if (request.getCostRupees() <= 0) {
                throw PropertySaleRefusal.of(PropertySaleRefusalReason.COST_MISSING, "A property bought needs its cost above nil");
            }
            if (previousOwner != null) {
                throw PropertySaleRefusal.of(PropertySaleRefusalReason.PREVIOUS_OWNER_NOT_EXPECTED, "A property bought has no previous owner to enter; one is entered only for"
                        + " a property received by gift, will or inheritance");
            }
            return;
        }
        if (!RECEIVED.contains(mode)) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.ACQUISITION_MODE_NOT_TAKEN, "A property is acquired by PURCHASE, GIFT, WILL, INHERITANCE, PARTITION, LIQUIDATION or DISSOLUTION, not " + mode);
        }
        if (request.getCostRupees() != 0 || !request.getAcquisitionExpenses().isEmpty()) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.OWN_COST_NOT_EXPECTED, "A property received by " + mode + " has no cost or acquisition expense of"
                    + " your own: enter the previous owner's under previousOwner");
        }
        requirePreviousOwner(previousOwner, request);
    }

    /**
     * The previous owner dated before the user received the property, with their cost above nil or, where it cannot be
     * ascertained, the fair market value on the day they acquired it — one of the two (W-226, W-453a).
     */
    private static void requirePreviousOwner(PropertyPreviousOwner previousOwner, PropertySaleRequest request) {
        if (previousOwner == null) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.PREVIOUS_OWNER_MISSING, "A property received by " + modeOf(request) + " needs its previous owner: the"
                    + " date they acquired it and what it cost them");
        }
        Double cost = previousOwner.costRupees();
        Double value = previousOwner.fairMarketValueRupees();
        if (previousOwner.acquiredOn() == null || previousOwner.improvements() == null || cost != null && cost <= 0
                || value != null && value <= 0) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.PREVIOUS_OWNER_INCOMPLETE, "A previous owner needs the date they acquired the property, a cost or value"
                    + " above nil and their improvements; leave the improvements empty if there were none");
        }
        if ((cost == null) == (value == null)) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.PREVIOUS_OWNER_COST_OR_VALUE, "A previous owner needs either what the property cost them or, where that cannot"
                    + " be ascertained, its fair market value on the day they acquired it; give one, not both");
        }
        if (previousOwner.acquiredOn().isAfter(request.getAcquiredOn())) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.PREVIOUS_OWNER_AFTER_RECEIPT, "The previous owner acquired the property before you received it on "
                    + request.getAcquiredOn() + ", but their date is " + previousOwner.acquiredOn());
        }
        requireExpenses(previousOwner.acquisitionExpenses());
        requireImprovementsBetween(previousOwner.improvements(), previousOwner.acquiredOn(), request.getAcquiredOn());
    }

    private static AcquisitionMode modeOf(PropertySaleRequest request) {
        return request.getAcquisitionMode() == null ? AcquisitionMode.PURCHASE : request.getAcquisitionMode();
    }

    /** Each improvement dated within the ownership and above nil; whether it counts is the tax side's (W-088g7). */
    private static void requireImprovements(PropertySaleRequest request) {
        if (request.getImprovements() == null) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.IMPROVEMENTS_MISSING, "A property sale's improvements are a list of date and cost; leave it out or"
                    + " empty if there were none");
        }
        requireImprovementsBetween(request.getImprovements(), request.getAcquiredOn(), request.getTransferredOn());
    }

    /** Each improvement dated within {@code from} – {@code to}, the ownership it was made in, and above nil. */
    private static void requireImprovementsBetween(List<PropertyImprovement> improvements, LocalDate from, LocalDate to) {
        for (PropertyImprovement improvement : improvements) {
            if (improvement == null || improvement.improvedOn() == null || improvement.costRupees() <= 0) {
                throw PropertySaleRefusal.of(PropertySaleRefusalReason.IMPROVEMENT_INCOMPLETE, "An improvement needs the date it was made and a cost above nil");
            }
            if (improvement.improvedOn().isBefore(from) || improvement.improvedOn().isAfter(to)) {
                throw PropertySaleRefusal.of(PropertySaleRefusalReason.IMPROVEMENT_OUTSIDE_OWNERSHIP, "An improvement is made while the property is owned, between " + from
                        + " and " + to + ", but one is dated " + improvement.improvedOn());
            }
        }
    }

    private static void requireExpenses(Map<String, Double> expenses) {
        if (expenses == null) {
            throw PropertySaleRefusal.of(PropertySaleRefusalReason.EXPENSES_MISSING, "A property sale's expenses are a map of code to rupees; leave it out or"
                    + " empty if there were none");
        }
        expenses.forEach((code, rupees) -> {
            if (!EXPENSE_CODES.contains(code)) {
                throw PropertySaleRefusal.of(PropertySaleRefusalReason.EXPENSE_NOT_KNOWN, "The expense " + code + " is not one of " + EXPENSE_CODES);
            }
            if (rupees == null || rupees < 0) {
                throw PropertySaleRefusal.of(PropertySaleRefusalReason.EXPENSE_AMOUNT_MISSING, "The expense " + code + " needs an amount of nil or more");
            }
        });
    }

    private static TradeOutcomeEntity rowOf(String email, PropertySaleRequest request, AccountHolderEntity holder) {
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
        row.setAccountHolderId(holder.getId());
        row.setFinancialYear(FinancialYear.containing(transferredOn).label());
        row.setHoldingPeriodDays(ChronoUnit.DAYS.between(acquiredOn, transferredOn));
        row.setAcquisitionMode(modeOf(request));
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
        PropertyPreviousOwner previousOwner = request.getPreviousOwner();
        if (previousOwner != null) {
            row.setPreviousOwner(new PropertyPreviousOwner(previousOwner.acquiredOn(),
                    scaledOrLeftOut(previousOwner.costRupees()), scaledOrLeftOut(previousOwner.fairMarketValueRupees()),
                    scaled(previousOwner.acquisitionExpenses()),
                    previousOwner.improvements().stream()
                            .map(improvement -> new PropertyImprovement(improvement.improvedOn(),
                                    TMoney.scale(improvement.costRupees())))
                            .toList()));
        }
        row.setTaxedOnReceipt(scaledOrLeftOut(request.getTaxedOnReceiptRupees()));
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

    /**
     * The product's own totals, as a broker trade's row carries them; the tax side does not read these. A property received
     * by gift, will or inheritance has no cost of the user's own, so its buy side is the previous owner's (W-226): their
     * cost and expenses, or the value entered where their cost cannot be ascertained, which stands for both (W-453a). An
     * amount taxed as the user's income on receipt is added to what they paid and stands for the rest (W-453b).
     */
    private static void figures(TradeOutcomeEntity row) {
        PropertyPreviousOwner previousOwner = row.getPreviousOwner();
        double ownBuy = TMoney.add(row.getCorporateActionAdjustedBuyPrice(), row.getBuyBrokerCharges());
        double totalBuy = row.getTaxedOnReceipt() != null
                ? TMoney.add(row.getCorporateActionAdjustedBuyPrice(), row.getTaxedOnReceipt())
                : previousOwner == null ? ownBuy : previousOwnersBuyOf(previousOwner);
        double totalSell = TMoney.add(row.getSellPrice(), -row.getSellBrokerCharges());
        double netProfit = TMoney.add(totalSell, -totalBuy);
        row.setTotalBuyValue(totalBuy);
        row.setTotalSellValue(totalSell);
        row.setNetProfit(netProfit);
        row.setProfitPercentage(netProfit / totalBuy * 100);
    }

    private static double previousOwnersBuyOf(PropertyPreviousOwner previousOwner) {
        return previousOwner.costRupees() == null ? previousOwner.fairMarketValueRupees()
                : TMoney.add(previousOwner.costRupees(), TMoney.sum(previousOwner.acquisitionExpenses().values()));
    }

    /** An amount to paise, or left out as entered. */
    private static Double scaledOrLeftOut(Double rupees) {
        return rupees == null ? null : TMoney.scale(rupees);
    }

    private static Map<String, Double> scaled(Map<String, Double> expenses) {
        Map<String, Double> scaled = new LinkedHashMap<>();
        expenses.forEach((code, rupees) -> scaled.put(code, TMoney.scale(rupees)));
        return scaled;
    }
}
