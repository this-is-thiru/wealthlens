package com.thiru.wealthlens.shared.entity.query;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One filter of a search as the caller sends it: a condition on one field, or a group in {@link #anyOf} of which one must hold.
 * {@link QueryBuilder} checks it and turns it into the query.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QueryFilter {

    private String filterKey;
    private FilterOperation operation;
    private Object value;
    private List<Object> values;
    /** Conditions of which at least one must hold; a filter that has it names no field of its own (W-663). */
    private List<QueryFilter> anyOf;
    /** Filters are joined by "and": OR is refused, naming {@link #anyOf} (W-663). */
    private LogicalOperation logicalOperation;
    private LogicalOperation expressionLogicalOperation;
    // Still sent by the front end and not read: a body with a property the request lacks is refused
    private Boolean allowEmptyOrNull;
    private Boolean caseSensitive;
    private Boolean isDateField;

    public enum LogicalOperation {
        AND, OR
    }
}
