package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Aliases already read from the registry, answering what they name without another read (W-540q7): a caller with a whole list to
 * resolve reads the registry once instead of once per row. {@link InstrumentAliasService} answers one value by the same rules.
 */
public final class RegisteredAliases {

    private final Map<String, List<InstrumentAliasEntity>> namesByValue;
    private final Map<String, List<InstrumentAliasEntity>> isinsByStockCode;

    private RegisteredAliases(Map<String, List<InstrumentAliasEntity>> namesByValue,
            Map<String, List<InstrumentAliasEntity>> isinsByStockCode) {
        this.namesByValue = namesByValue;
        this.isinsByStockCode = isinsByStockCode;
    }

    public static RegisteredAliases of(List<InstrumentAliasEntity> aliases) {
        return new RegisteredAliases(
                aliases.stream().filter(alias -> alias.getKind() != InstrumentAliasKind.ISIN)
                        .collect(Collectors.groupingBy(InstrumentAliasEntity::getValue)),
                aliases.stream().filter(alias -> alias.getKind() == InstrumentAliasKind.ISIN)
                        .collect(Collectors.groupingBy(InstrumentAliasEntity::getStockCode)));
    }

    /** The stock code a scrip code or broker symbol names; empty when none is registered or brokers disagree (W-540q2). */
    public Optional<String> stockCodeOfValue(String value) {
        List<String> codes = namesByValue.getOrDefault(value, List.of()).stream()
                .map(InstrumentAliasEntity::getStockCode).distinct().toList();
        return codes.size() == 1 ? Optional.of(codes.getFirst()) : Optional.empty();
    }

    /** The ISIN that was the code's on the day (W-521); empty when none was, refused naming both when two were. */
    public Optional<String> isinOn(String stockCode, LocalDate day) {
        List<String> inForce = isinsByStockCode.getOrDefault(stockCode, List.of()).stream()
                .filter(isin -> InstrumentAliasService.IsinDays.of(isin).contains(day))
                .map(InstrumentAliasEntity::getValue).sorted().toList();
        if (inForce.size() > 1) {
            throw new BadRequestException("ISINs " + String.join(", ", inForce) + " are each " + stockCode + "'s on " + day
                    + "; set their days at " + InstrumentAliasService.VALIDITY_ROUTE.formatted("<isin>"));
        }
        return inForce.stream().findFirst();
    }
}
