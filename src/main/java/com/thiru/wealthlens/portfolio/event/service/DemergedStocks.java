package com.thiru.wealthlens.portfolio.event.service;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto.DemergerStockDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionEntryRefusal;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionEntryRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationRequest.Identifier;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentConfirmationService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Puts the stocks a demerger allots on file with what each one is (W-783). The register alone keeps the kind, so the recorded action does not
 * repeat it.
 */
@Component
@RequiredArgsConstructor
class DemergedStocks {

    private final InstrumentService instrumentService;
    private final InstrumentConfirmationService instrumentConfirmationService;

    /**
     * A stock allotted with no ISIN and no kind is left for the owner to confirm before the action is performed.
     *
     * @param issued what the action puts on file, by which each new stock's ISIN is dated
     * @throws IllegalArgumentException where a new stock states only one of the two, or a stock on file is of another kind
     */
    void putOnFile(CorporateActionDto action, List<IssuedIsin> issued) {
        if (action.getDemergerDetail() == null) {
            return;
        }
        for (DemergerStockDto stock : action.getDemergerDetail().demergerStocks()) {
            if (instrumentService.isOnFile(stock.stockCode())) {
                requireSameKind(stock);
            } else if (stock.isin() != null || stock.instrumentKind() != null) {
                requireDescribed(stock);
                List<Identifier> isins = issued.stream().filter(isin -> isin.stockCode().equals(stock.stockCode()))
                        .map(isin -> new Identifier(InstrumentAliasKind.ISIN, null, isin.isin(), isin.from(), null)).toList();
                instrumentConfirmationService.confirm(List.of(new InstrumentConfirmationRequest(stock.stockCode(), stock.stockName(),
                        stock.instrumentKind(), null, null, isins, null, null)));
            }
        }
    }

    private void requireSameKind(DemergerStockDto stock) {
        Optional<InstrumentKind> onFile = instrumentService.kindOf(stock.stockCode());
        if (stock.instrumentKind() != null && !onFile.equals(Optional.of(stock.instrumentKind()))) {
            throw CorporateActionEntryRefusal.of(Reason.KIND_DIFFERS, "demergerDetail.demergerStocks.instrumentKind",
                    "Demerged stock " + stock.stockCode() + " is on file as " + onFile.map(InstrumentKind::name)
                    .orElse("having no kind") + ", not " + stock.instrumentKind());
        }
    }

    private static void requireDescribed(DemergerStockDto stock) {
        String missing = stock.isin() == null ? "isin" : stock.instrumentKind() == null ? "instrumentKind" : "stockName";
        if (stock.isin() == null || stock.instrumentKind() == null || !StringUtils.hasText(stock.stockName())) {
            throw CorporateActionEntryRefusal.of(Reason.MISSING, "demergerDetail.demergerStocks." + missing,
                    "Demerged stock " + stock.stockCode() + " is not on file, so it needs its stockName, isin and"
                    + " instrumentKind, such as COMPANY_SHARE");
        }
    }
}
