package com.thiru.wealthlens.portfolio.event.service;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionLegDto;
import com.thiru.wealthlens.portfolio.event.dto.SplitRatio;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionLegKind;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.springframework.util.StringUtils;

/**
 * Validates corporate action windows, tender terms and typed leg shapes, and derives canonical legs from legacy fields when an
 * admin payload omits {@code legs} (W-540c2; {@code plans/W-540.md (tag docs-history-m6)} §B2).
 */
public final class CorporateActionLegShapes {

    private static final String WHOLE_RATIO = "[1-9][0-9]{0,8}:[1-9][0-9]{0,8}";
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private CorporateActionLegShapes() {
    }

    public static void validateWindow(LocalDate opens, LocalDate closes, LocalDate settles) {
        if (opens != null && closes != null && opens.isAfter(closes)) {
            throw new IllegalArgumentException("Window opens date must not be after window closes date");
        }
        if (closes != null && settles != null && closes.isAfter(settles)) {
            throw new IllegalArgumentException("Window closes date must not be after window settles date");
        }
        if (opens != null && settles != null && opens.isAfter(settles)) {
            throw new IllegalArgumentException("Window opens date must not be after window settles date");
        }
    }

    public static List<CorporateActionLegEntity> resolveAndValidate(
            CorporateActionDto dto, String corporateActionId, Consumer<String> isinValidator) {
        validateWindow(dto.getWindowOpens(), dto.getWindowCloses(), dto.getWindowSettles());
        List<CorporateActionLegDto> legs = dto.getLegs();
        if (legs == null || legs.isEmpty()) {
            legs = deriveFromLegacy(dto);
            if (legs.isEmpty() && (CorporateActionType.CONVERSION_ACTIONS.contains(dto.getType())
                    || dto.getType() == CorporateActionType.RIGHTS_ENTITLEMENT_LAPSE
                    || dto.getType() == CorporateActionType.BOND_FACE_VALUE_REDUCTION)) {
                throw new IllegalArgumentException("A " + dto.getType() + " requires its typed legs");
            }
        } else {
            validateExplicitLegs(dto.getType(), legs, isinValidator);
            validateEventDate(dto, legs);
        }
        if (CorporateActionType.TENDER_ACTIONS.contains(dto.getType())) {
            validateTenderTerms(dto, legs);
        }
        return toEntities(legs, corporateActionId);
    }

    private static void validateTenderTerms(CorporateActionDto dto, List<CorporateActionLegDto> legs) {
        if (dto.getWindowOpens() == null) {
            throw new IllegalArgumentException("A " + dto.getType() + " requires windowOpens");
        }
        if (dto.getWindowSettles() == null) {
            throw new IllegalArgumentException("A " + dto.getType() + " requires windowSettles");
        }
        if (legs.stream().noneMatch(leg -> leg.kind() == CorporateActionLegKind.CASH_PER_UNIT)) {
            requirePositiveOfferPrice(dto);
        }
    }

    private static void requirePositiveOfferPrice(CorporateActionDto dto) {
        String message = "A " + dto.getType() + " requires a positive offer price in actionPrice or a CASH_PER_UNIT leg";
        double price;
        try {
            price = new BigDecimal(Objects.requireNonNullElse(dto.getActionPrice(), "").strip()).doubleValue();
        } catch (NumberFormatException invalidPrice) {
            throw new IllegalArgumentException(message, invalidPrice);
        }
        if (!Double.isFinite(price) || price <= 0) {
            throw new IllegalArgumentException(message);
        }
    }

    static List<CorporateActionLegDto> deriveFromLegacy(CorporateActionDto dto) {
        return switch (dto.getType()) {
            case STOCK_SPLIT -> List.of(toInstrument(
                    dto.getStockCode(), dto.getStockName(), dto.getToIsin(), dto.getRatio(), HUNDRED, null));
            case BONUS -> List.of(toInstrument(
                    dto.getStockCode(), dto.getStockName(), null, dto.getRatio(), null, dto.getAllotmentDate()));
            case NAME_OR_SYMBOL_CHANGE -> List.of(toInstrument(
                    dto.getToStockCode(), dto.getToStockName(), dto.getToIsin(), "1:1", HUNDRED, null));
            case ISIN_CHANGE -> List.of(toInstrument(
                    dto.getStockCode(), dto.getStockName(), dto.getToIsin(), "1:1", HUNDRED, null));
            case DEMERGER -> deriveDemergerLegs(dto);
            default -> List.of();
        };
    }

    private static List<CorporateActionLegDto> deriveDemergerLegs(CorporateActionDto dto) {
        CorporateActionDto.DemergerDetailDto demerger = dto.getDemergerDetail();
        if (demerger == null) {
            return List.of();
        }
        String[] costParts = demerger.demergerPriceRatio().split(":");
        String parentCode = StringUtils.hasText(demerger.mainStockCode()) ? demerger.mainStockCode() : dto.getStockCode();
        String parentName = StringUtils.hasText(demerger.mainStockName()) ? demerger.mainStockName() : dto.getStockName();
        List<CorporateActionLegDto> legs = new ArrayList<>();
        legs.add(toInstrument(parentCode, parentName, dto.getToIsin(), null, new BigDecimal(costParts[0]), null));
        List<CorporateActionDto.DemergerStockDto> children = demerger.demergerStocks();
        for (int i = 0; i < children.size(); i++) {
            CorporateActionDto.DemergerStockDto child = children.get(i);
            legs.add(toInstrument(child.stockCode(), child.stockName(), child.isin(),
                    demerger.demergerRatio(), new BigDecimal(costParts[i + 1]), dto.getAllotmentDate()));
        }
        return legs;
    }

    private static void validateExplicitLegs(
            CorporateActionType type, List<CorporateActionLegDto> legs, Consumer<String> isinValidator) {
        for (int i = 0; i < legs.size(); i++) {
            validateLegFields(legs.get(i), i, isinValidator);
        }
        switch (type) {
            case STOCK_SPLIT -> validateSplitLegs(legs);
            case BONUS -> validateBonusLegs(legs);
            case DEMERGER -> validateDemergerLegs(legs);
            case NAME_OR_SYMBOL_CHANGE -> validateRenameLegs(legs);
            case ISIN_CHANGE -> validateIsinChangeLegs(legs);
            case MERGER -> validateMergerLegs(legs);
            case SCHEME_MERGER -> validateSchemeMergerLegs(legs);
            case CONSOLIDATION_WITH_CASH -> validateConsolidationLegs(legs);
            case SEGREGATED_PORTFOLIO -> validateSegregatedPortfolioLegs(legs);
            default -> validateAdditionalLegs(type, legs);
        }
    }

    private static void validateAdditionalLegs(CorporateActionType type, List<CorporateActionLegDto> legs) {
        switch (type) {
            case RIGHTS_ENTITLEMENT -> validateRightsLegs(legs);
            case RIGHTS_ENTITLEMENT_LAPSE -> requireKinds(legs, CorporateActionLegKind.LAPSE, null);
            case PARTLY_PAID_CALL -> validateCallLegs(legs);
            case BOND_FACE_VALUE_REDUCTION -> requireKinds(legs, CorporateActionLegKind.FACE_VALUE_TO, CorporateActionLegKind.CASH_PER_UNIT);
            default -> { }
        }
    }

    private static void validateEventDate(CorporateActionDto dto, List<CorporateActionLegDto> legs) {
        for (CorporateActionLegDto leg : legs) {
            if (leg.kind() == CorporateActionLegKind.LAPSE && dto.getType() == CorporateActionType.RIGHTS_ENTITLEMENT_LAPSE
                    && !leg.lapseDate().equals(dto.getExDate())
                    || leg.kind() == CorporateActionLegKind.CALL && dto.getType() == CorporateActionType.PARTLY_PAID_CALL
                    && !leg.callDueDate().equals(dto.getExDate())) {
                throw new IllegalArgumentException("The leg date must equal the action ex-date");
            }
        }
    }

    private static void requireKinds(List<CorporateActionLegDto> legs, CorporateActionLegKind required, CorporateActionLegKind optional) {
        if (legs.stream().filter(leg -> leg.kind() == required).count() != 1
                || legs.size() > (optional == null ? 1 : 2)
                || legs.stream().anyMatch(leg -> leg.kind() != required && leg.kind() != optional)) {
            throw new IllegalArgumentException("Invalid legs: requires one " + required + " and at most one " + optional);
        }
    }

    private static void validateRightsLegs(List<CorporateActionLegDto> legs) {
        requireKinds(legs, CorporateActionLegKind.TO_INSTRUMENT, null);
        CorporateActionLegDto leg = legs.getFirst();
        requireWholeRatio(leg, "A RIGHTS_ENTITLEMENT");
        if (leg.costSharePercent() != null && leg.costSharePercent().compareTo(BigDecimal.ZERO) != 0) {
            throw new IllegalArgumentException("A rights entitlement must have zero cost share");
        }
    }

    private static void validateCallLegs(List<CorporateActionLegDto> legs) {
        requireKinds(legs, CorporateActionLegKind.CALL, CorporateActionLegKind.TO_INSTRUMENT);
        for (CorporateActionLegDto leg : toInstrumentLegs(legs)) {
            if (!"1:1".equals(leg.ratio())) {
                throw new IllegalArgumentException("A call conversion requires a 1:1 ratio");
            }
            requireWholeCostShare(leg, "A PARTLY_PAID_CALL");
        }
    }

    private static void validateLegFields(CorporateActionLegDto leg, int index, Consumer<String> isinValidator) {
        if (leg == null || leg.kind() == null) {
            throw new IllegalArgumentException("Leg " + index + " must name its kind");
        }
        switch (leg.kind()) {
            case TO_INSTRUMENT -> validateToInstrumentLeg(leg, index, isinValidator);
            case CASH_PER_UNIT -> requirePositive(leg.cashPerUnit(), "CASH_PER_UNIT leg " + index + " must name cashPerUnit > 0");
            case FACE_VALUE_TO -> requirePositive(leg.faceValueTo(), "FACE_VALUE_TO leg " + index + " must name faceValueTo > 0");
            case CALL -> validateCallLeg(leg, index);
            case LAPSE -> {
                if (leg.lapseDate() == null) {
                    throw new IllegalArgumentException("LAPSE leg " + index + " must name lapseDate");
                }
            }
        }
    }

    private static void validateToInstrumentLeg(CorporateActionLegDto leg, int index, Consumer<String> isinValidator) {
        if (!StringUtils.hasText(leg.targetStockCode())) {
            throw new IllegalArgumentException("TO_INSTRUMENT leg " + index + " must name targetStockCode");
        }
        if (leg.targetIsin() != null) {
            if (!StringUtils.hasText(leg.targetIsin())) {
                throw new IllegalArgumentException("TO_INSTRUMENT leg " + index + " has a blank targetIsin");
            }
            isinValidator.accept(leg.targetIsin());
        }
    }

    private static void validateCallLeg(CorporateActionLegDto leg, int index) {
        requirePositive(leg.callAmount(), "CALL leg " + index + " must name callAmount > 0");
        if (leg.callDueDate() == null) {
            throw new IllegalArgumentException("CALL leg " + index + " must name callDueDate");
        }
    }

    private static void validateSplitLegs(List<CorporateActionLegDto> legs) {
        List<CorporateActionLegDto> instruments = toInstrumentLegs(legs);
        if (instruments.isEmpty()) {
            throw new IllegalArgumentException("A STOCK_SPLIT requires at least one TO_INSTRUMENT leg");
        }
        for (CorporateActionLegDto leg : instruments) {
            SplitRatio.parse(leg.ratio());
        }
    }

    private static void validateBonusLegs(List<CorporateActionLegDto> legs) {
        List<CorporateActionLegDto> instruments = toInstrumentLegs(legs);
        if (instruments.isEmpty()) {
            throw new IllegalArgumentException("A BONUS requires at least one TO_INSTRUMENT leg");
        }
        for (CorporateActionLegDto leg : instruments) {
            if (leg.ratio() == null || !leg.ratio().matches(WHOLE_RATIO)) {
                throw new IllegalArgumentException("A BONUS TO_INSTRUMENT leg requires a whole ratio such as 1:1");
            }
        }
    }

    private static void validateDemergerLegs(List<CorporateActionLegDto> legs) {
        List<CorporateActionLegDto> instruments = toInstrumentLegs(legs);
        if (instruments.size() < 2) {
            throw new IllegalArgumentException("A DEMERGER requires at least two TO_INSTRUMENT legs (parent and demerged)");
        }
        BigDecimal total = BigDecimal.ZERO;
        for (CorporateActionLegDto leg : instruments) {
            requirePositive(leg.costSharePercent(), "Every DEMERGER TO_INSTRUMENT leg must have costSharePercent > 0");
            total = total.add(leg.costSharePercent());
        }
        if (total.compareTo(HUNDRED) != 0) {
            throw new IllegalArgumentException("DEMERGER TO_INSTRUMENT costSharePercent values must sum to 100, got " + total);
        }
    }

    private static void validateRenameLegs(List<CorporateActionLegDto> legs) {
        if (legs.size() != 1 || legs.getFirst().kind() != CorporateActionLegKind.TO_INSTRUMENT
                || !StringUtils.hasText(legs.getFirst().targetStockName())) {
            throw new IllegalArgumentException("A NAME_OR_SYMBOL_CHANGE requires one TO_INSTRUMENT leg naming targetStockCode and targetStockName");
        }
    }

    private static void validateIsinChangeLegs(List<CorporateActionLegDto> legs) {
        if (legs.size() != 1 || legs.getFirst().kind() != CorporateActionLegKind.TO_INSTRUMENT
                || !StringUtils.hasText(legs.getFirst().targetIsin())) {
            throw new IllegalArgumentException("An ISIN_CHANGE requires one TO_INSTRUMENT leg naming targetIsin");
        }
    }

    /**
     * A merger carries one {@code TO_INSTRUMENT} leg naming the target stock, its ratio {@code new:old} and the whole cost:
     * the source lots become target lots of the same cost (W-540i1).
     */
    private static void validateMergerLegs(List<CorporateActionLegDto> legs) {
        CorporateActionLegDto instrument = requireSingleInstrumentLeg(legs, "A MERGER requires exactly one TO_INSTRUMENT leg");
        requireWholeRatio(instrument, "A MERGER");
        requireWholeCostShare(instrument, "A MERGER");
    }

    /** A scheme merger has the merger's shape but fractional units: a mutual fund's units need not be whole (W-540i1). */
    private static void validateSchemeMergerLegs(List<CorporateActionLegDto> legs) {
        CorporateActionLegDto instrument = requireSingleInstrumentLeg(legs, "A SCHEME_MERGER requires exactly one TO_INSTRUMENT leg");
        requireWholeRatio(instrument, "A SCHEME_MERGER");
        requireWholeCostShare(instrument, "A SCHEME_MERGER");
    }

    /** A consolidation carries the consolidation leg plus the cash paid per unit, as a fact for later tax rules (W-540i1). */
    private static void validateConsolidationLegs(List<CorporateActionLegDto> legs) {
        List<CorporateActionLegDto> instruments = toInstrumentLegs(legs);
        if (instruments.size() != 1) {
            throw new IllegalArgumentException("A CONSOLIDATION_WITH_CASH requires exactly one TO_INSTRUMENT leg");
        }
        requireWholeRatio(instruments.getFirst(), "A CONSOLIDATION_WITH_CASH");
        requireWholeCostShare(instruments.getFirst(), "A CONSOLIDATION_WITH_CASH");
        long cashLegs = legs.stream().filter(leg -> leg.kind() == CorporateActionLegKind.CASH_PER_UNIT).count();
        if (legs.size() != 2 || cashLegs != 1) {
            throw new IllegalArgumentException("A CONSOLIDATION_WITH_CASH requires exactly one CASH_PER_UNIT leg beside its"
                    + " TO_INSTRUMENT leg");
        }
    }

    /** A segregated portfolio splits one scheme's cost across the main and the segregated scheme, 100 % in all (W-540i1). */
    private static void validateSegregatedPortfolioLegs(List<CorporateActionLegDto> legs) {
        if (legs.size() != 2 || legs.stream().anyMatch(leg -> leg.kind() != CorporateActionLegKind.TO_INSTRUMENT)) {
            throw new IllegalArgumentException("A SEGREGATED_PORTFOLIO requires exactly two TO_INSTRUMENT legs"
                    + " (the main scheme and the segregated scheme)");
        }
        BigDecimal total = BigDecimal.ZERO;
        for (CorporateActionLegDto leg : legs) {
            requirePositive(leg.costSharePercent(), "Every SEGREGATED_PORTFOLIO TO_INSTRUMENT leg must have costSharePercent > 0");
            total = total.add(leg.costSharePercent());
        }
        if (total.compareTo(HUNDRED) != 0) {
            throw new IllegalArgumentException("SEGREGATED_PORTFOLIO TO_INSTRUMENT costSharePercent values must sum to 100, got " + total);
        }
    }

    private static CorporateActionLegDto requireSingleInstrumentLeg(List<CorporateActionLegDto> legs, String message) {
        if (legs.size() != 1 || legs.getFirst().kind() != CorporateActionLegKind.TO_INSTRUMENT) {
            throw new IllegalArgumentException(message);
        }
        return legs.getFirst();
    }

    private static void requireWholeRatio(CorporateActionLegDto leg, String action) {
        if (leg.ratio() == null || !leg.ratio().matches(WHOLE_RATIO)) {
            throw new IllegalArgumentException(action + " TO_INSTRUMENT leg requires a whole ratio new:old such as 1:1");
        }
    }

    private static void requireWholeCostShare(CorporateActionLegDto leg, String action) {
        if (leg.costSharePercent() == null || leg.costSharePercent().compareTo(HUNDRED) != 0) {
            throw new IllegalArgumentException(action + " TO_INSTRUMENT leg must carry costSharePercent 100");
        }
    }

    private static List<CorporateActionLegDto> toInstrumentLegs(List<CorporateActionLegDto> legs) {
        return legs.stream().filter(leg -> leg.kind() == CorporateActionLegKind.TO_INSTRUMENT).toList();
    }

    private static void requirePositive(BigDecimal value, String message) {
        if (value == null || value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(message);
        }
    }

    private static CorporateActionLegDto toInstrument(
            String stockCode, String stockName, String isin, String ratio, BigDecimal costSharePercent, LocalDate creditedOn) {
        return new CorporateActionLegDto(CorporateActionLegKind.TO_INSTRUMENT, stockCode, stockName, isin, ratio,
                costSharePercent, creditedOn, null, null, null, null, null);
    }

    private static List<CorporateActionLegEntity> toEntities(List<CorporateActionLegDto> dtos, String corporateActionId) {
        List<CorporateActionLegEntity> entities = new ArrayList<>(dtos.size());
        for (int i = 0; i < dtos.size(); i++) {
            entities.add(dtos.get(i).toEntity(corporateActionId, i));
        }
        return entities;
    }
}
