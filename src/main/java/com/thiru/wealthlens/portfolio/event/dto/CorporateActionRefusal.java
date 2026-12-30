package com.thiru.wealthlens.portfolio.event.dto;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionUseResponse.IsinPutOnFile;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionRefusalReason;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.util.List;

/**
 * Why a company event was refused, as facts beside the sentence (W-849, W-870).
 *
 * @param fields the fields a correction of a used event may not change, else empty
 * @param isins the ISINs it put on file, when they are the reason, else empty
 * @param otherActionIds the events that have its type and day, or its order number, when they are the reason, else empty
 */
public record CorporateActionRefusal(CorporateActionRefusalReason reason, List<String> fields, List<IsinPutOnFile> isins,
        List<String> otherActionIds) implements RefusalFacts {

    public CorporateActionRefusal {
        fields = List.copyOf(fields);
        isins = List.copyOf(isins);
        otherActionIds = List.copyOf(otherActionIds);
    }

    public static ExplainedRefusalException of(CorporateActionRefusalReason reason, String message) {
        return new ExplainedRefusalException(message, new CorporateActionRefusal(reason, List.of(), List.of(), List.of()));
    }

    public static ExplainedRefusalException ofUsedFields(List<String> fields, String message) {
        return new ExplainedRefusalException(message,
                new CorporateActionRefusal(CorporateActionRefusalReason.ALREADY_USED, fields, List.of(), List.of()));
    }

    public static ExplainedRefusalException ofIsins(List<IsinPutOnFile> isins, String message) {
        return new ExplainedRefusalException(message,
                new CorporateActionRefusal(CorporateActionRefusalReason.ISIN_PUT_ON_FILE, List.of(), isins, List.of()));
    }

    public static ExplainedRefusalException ofOthers(CorporateActionRefusalReason reason, List<String> otherActionIds, String message) {
        return new ExplainedRefusalException(message, new CorporateActionRefusal(reason, List.of(), List.of(), otherActionIds));
    }
}
