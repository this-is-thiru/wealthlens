package com.thiru.wealthlens.shared.entity.query;

import com.thiru.wealthlens.shared.dto.FilterRefusal;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.QueryFilter.LogicalOperation;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.data.jpa.domain.Specification;

/**
 * Builds the {@link Specification} of one user's search from the {@link QueryFilter}s they sent (W-337e, D-949 C6a; W-663). The
 * user's own email is joined by "and" outside every group, so no filter reaches another user's rows.
 */
public final class QueryBuilder {

    private static final String EMAIL = "email";

    private QueryBuilder() {
    }

    /** @param fields the fields the searched entity may be filtered on, by the name a caller sends */
    public static <T> Specification<T> build(UserMail userMail, Map<String, SearchableField> fields, List<QueryFilter> queryFilters) {
        Specification<T> owned = (row, _, criteria) -> criteria.equal(row.get(EMAIL), userMail.getEmail());
        // An email the caller names is dropped: whose rows are read comes from the token alone
        Stream<Specification<T>> asked = queryFilters.stream().filter(filter -> !EMAIL.equals(filter.getFilterKey()))
                .map(filter -> toSpecification(fields, filter));
        return Specification.allOf(Stream.concat(Stream.of(owned), asked).toList());
    }

    /** For a table whose rows belong to nobody, such as the corporate actions (W-711); one with an owner is searched by {@link #build}. */
    public static <T> Specification<T> buildForSharedRows(Map<String, SearchableField> fields, List<QueryFilter> queryFilters) {
        return Specification.allOf(queryFilters.stream().map(filter -> QueryBuilder.<T>toSpecification(fields, filter)).toList());
    }

    private static <T> Specification<T> toSpecification(Map<String, SearchableField> fields, QueryFilter filter) {
        if (filter.getLogicalOperation() == LogicalOperation.OR || filter.getExpressionLogicalOperation() == LogicalOperation.OR) {
            throw FilterRefusal.of(FilterRefusal.Reason.GROUP_NOT_VALID, "Filters are joined by AND; put the ones of which any may hold in a group: {\"anyOf\": [...]}");
        }
        if (filter.getAnyOf() == null) {
            return condition(fields, filter);
        }
        if (filter.getFilterKey() != null || filter.getAnyOf().isEmpty()) {
            throw FilterRefusal.of(FilterRefusal.Reason.GROUP_NOT_VALID, "An anyOf group holds at least one filter and names no filterKey of its own");
        }
        return Specification.anyOf(filter.getAnyOf().stream().map(member -> QueryBuilder.<T>condition(fields, member)).toList());
    }

    private static <T> Specification<T> condition(Map<String, SearchableField> fields, QueryFilter filter) {
        if (filter.getAnyOf() != null) {
            throw FilterRefusal.of(FilterRefusal.Reason.GROUP_NOT_VALID, "An anyOf group cannot hold another group");
        }
        String filterKey = filter.getFilterKey();
        if (filterKey == null || !fields.containsKey(filterKey)) {
            throw FilterRefusal.inField(FilterRefusal.Reason.FIELD_NOT_FILTERED, filterKey, "These fields are not allowed for filtering: [" + filterKey + "]");
        }
        if (filter.getOperation() == null) {
            throw FilterRefusal.inField(FilterRefusal.Reason.OPERATION_MISSING, filterKey, "A filter on " + filterKey + " needs an operation");
        }
        SearchableField field = fields.get(filterKey);
        FilterOperation.Condition condition = filter.getOperation().on(field, filter);
        return (row, _, criteria) -> condition.on(criteria, row.get(field.property()));
    }
}
