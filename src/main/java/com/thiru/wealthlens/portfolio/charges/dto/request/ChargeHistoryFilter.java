package com.thiru.wealthlens.portfolio.charges.dto.request;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.util.StringUtils;

/**
 * What a caller narrows the charge history and its totals to, the same for both (W-743). Each part is optional and a blank one is as
 * if left out; a row kept matches every part given.
 *
 * @param from     the first trade day kept; both days or neither, since guessing which end was meant returns a short list that looks
 *                 like missing charges
 * @param search   kept where the stock, trade id, broker or rate card contains it, whatever its case (W-660)
 * @param gapsOnly kept where the charges could not be fully assessed (W-664)
 */
public record ChargeHistoryFilter(@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, AssetType assetType, String accountHolderId, String search,
        Boolean gapsOnly, InstrumentKind instrumentKind) {

    public ChargeHistoryFilter {
        accountHolderId = StringUtils.hasText(accountHolderId) ? accountHolderId : null;
        search = StringUtils.hasText(search) ? search.strip() : null;
        gapsOnly = Boolean.TRUE.equals(gapsOnly);
    }
}
