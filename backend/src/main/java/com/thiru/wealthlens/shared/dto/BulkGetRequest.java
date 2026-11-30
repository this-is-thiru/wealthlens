package com.thiru.wealthlens.shared.dto;

import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

@Data
public class BulkGetRequest {
	private DateRangeFilter dateRange;
	private List<@Valid QueryFilter> queryFilters = new ArrayList<>();
}
