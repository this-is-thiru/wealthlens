package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeHistoryFilter;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeCodeTotal;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeTotalsResponse;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeCatalogueEntity;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeCatalogueRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Adds up a user's charge history, which a caller holding one page of it cannot do (W-648). */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ChargeTotalsService {

    private final UserChargeService userChargeService;
    private final ChargeCatalogueRepository chargeCatalogueRepository;

    /** The totals of the rows {@link UserChargeService#searchHistory} pages over with the same filter. */
    public ChargeTotalsResponse totals(String email, ChargeHistoryFilter filter) {
        List<UserChargeEntity> charges = userChargeService
                .searchHistory(email, filter, PageRequest.of(0, Integer.MAX_VALUE)).getContent();
        // Retired codes too: rows recorded before a code was retired still carry it
        Map<String, ChargeCatalogueEntity> catalogue = chargeCatalogueRepository.findAll().stream()
                .collect(Collectors.toMap(ChargeCatalogueEntity::getCode, Function.identity()));

        List<ChargeCodeTotal> byCode = charges.stream()
                .flatMap(charge -> charge.getAmountByCode().entrySet().stream())
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.summingDouble(Map.Entry::getValue)))
                .entrySet().stream()
                .map(amount -> codeTotal(amount.getKey(), amount.getValue(), Optional.ofNullable(catalogue.get(amount.getKey()))))
                .sorted(Comparator.comparingDouble(ChargeCodeTotal::amount).reversed().thenComparing(ChargeCodeTotal::code))
                .toList();
        return new ChargeTotalsResponse(charges.size(), charges.stream().filter(charge -> !charge.hasFigure()).count(),
                charges.stream().mapToDouble(UserChargeEntity::getTotalCharges).sum(),
                charges.stream().mapToDouble(UserChargeEntity::getTurnover).sum(),
                charges.stream().filter(charge -> !charge.hasFigure()).mapToDouble(UserChargeEntity::getTurnover).sum(), byCode);
    }

    private static ChargeCodeTotal codeTotal(String code, double amount, Optional<ChargeCatalogueEntity> entry) {
        return new ChargeCodeTotal(code, entry.map(ChargeCatalogueEntity::getDisplayName).orElse(null),
                entry.map(ChargeCatalogueEntity::getCategory).orElse(null), amount);
    }
}
