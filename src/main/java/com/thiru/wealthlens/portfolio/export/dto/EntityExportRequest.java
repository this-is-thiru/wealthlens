package com.thiru.wealthlens.portfolio.export.dto;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class EntityExportRequest {
    private String entityName;
    private List<String> emailAddresses = new ArrayList<>();
    private List<String> selectedColumns = new ArrayList<>();
    private List<QueryFilter> queryFilters = new ArrayList<>();
    /** For {@code assets} alone: each of its words is in the stock's code or name, whatever its case; a blank one is none (W-932). */
    private String search;
    /** For {@code assets} alone: what kind the stock is, as on file now (W-932). */
    private InstrumentKind instrumentKind;
}
