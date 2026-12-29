package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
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

    private final Map<Name, String> stockCodesByName;
    private final Map<String, List<InstrumentAliasEntity>> isinsByStockCode;

    private RegisteredAliases(Map<Name, String> stockCodesByName, Map<String, List<InstrumentAliasEntity>> isinsByStockCode) {
        this.stockCodesByName = stockCodesByName;
        this.isinsByStockCode = isinsByStockCode;
    }

    private record Name(InstrumentAliasKind kind, String value) {
    }

    public static RegisteredAliases of(List<InstrumentAliasEntity> aliases) {
        return new RegisteredAliases(
                aliases.stream().filter(alias -> !alias.getKind().isBrokersOwn()).collect(Collectors.toMap(
                        alias -> new Name(alias.getKind(), alias.getValue()), InstrumentAliasEntity::getStockCode)),
                aliases.stream().filter(alias -> alias.getKind() == InstrumentAliasKind.ISIN)
                        .collect(Collectors.groupingBy(InstrumentAliasEntity::getStockCode)));
    }

    /** The stock an ISIN or an exchange's own name is registered to; a broker's name is asked with its broker, not here. */
    public Optional<String> stockCodeOf(InstrumentAliasKind kind, String value) {
        return Optional.ofNullable(stockCodesByName.get(new Name(kind, value)));
    }

    /** The ISIN that was the code's on the day (W-521); empty when none was, refused naming both when two were. */
    public Optional<String> isinOn(String stockCode, LocalDate day) {
        List<String> inForce = isinsOn(stockCode, day);
        if (inForce.size() > 1) {
            throw InstrumentRefusal.of(InstrumentRefusal.Reason.TWO_ISINS_ON_DAY, stockCode, "ISINs " + String.join(", ", inForce) + " are each " + stockCode + "'s on " + day
                    + "; state their days at " + InstrumentAliasService.CONFIRMATION_ROUTE);
        }
        return inForce.stream().findFirst();
    }

    /** Every ISIN registered as the code's on the day, in order; more than one while their days are not set. */
    public List<String> isinsOn(String stockCode, LocalDate day) {
        return isinsByStockCode.getOrDefault(stockCode, List.of()).stream()
                .filter(isin -> InstrumentAliasService.IsinDays.of(isin).contains(day))
                .map(InstrumentAliasEntity::getValue).sorted().toList();
    }
}
