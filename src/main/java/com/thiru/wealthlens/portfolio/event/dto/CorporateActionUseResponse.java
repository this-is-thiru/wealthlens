package com.thiru.wealthlens.portfolio.event.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * What rests on a recorded action, and so what may still be done to it (W-811): a used one is neither deleted, reordered nor corrected
 * beyond its name, description and announcement date; one that put an ISIN on file is not deleted.
 *
 * @param used whether it was performed or is on a recorded trade or lot, whoever holds it
 * @param isinsPutOnFile the ISINs recording it put on file
 */
public record CorporateActionUseResponse(boolean used, List<IsinPutOnFile> isinsPutOnFile) {

    public CorporateActionUseResponse {
        isinsPutOnFile = List.copyOf(isinsPutOnFile);
    }

    /** An ISIN, the stock it names and the day from which it does. */
    public record IsinPutOnFile(String stockCode, String isin, LocalDate from) {
    }
}
