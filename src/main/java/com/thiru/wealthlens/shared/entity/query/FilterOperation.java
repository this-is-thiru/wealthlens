package com.thiru.wealthlens.shared.entity.query;

import com.thiru.wealthlens.shared.dto.FilterRefusal;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import java.util.List;
import java.util.Locale;
import java.util.function.BiPredicate;

/**
 * What a filter asks of its field, each with its own rule (W-663): the rule reads the caller's value first, so a mistake is refused
 * before the query runs, and answers the condition the database applies.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public enum FilterOperation {

    EQUALS(withValue((criteria, column, value) -> criteria.equal(column, value))),
    NOT_EQUALS(withValue((criteria, column, value) -> criteria.notEqual(column, value))),
    GREATER_THAN(withValue((criteria, column, value) -> criteria.greaterThan(column, (Comparable) value))),
    LESSER_THAN(withValue((criteria, column, value) -> criteria.lessThan(column, (Comparable) value))),
    GREATER_THAN_OR_EQUAL_TO(withValue((criteria, column, value) -> criteria.greaterThanOrEqualTo(column, (Comparable) value))),
    LESSER_THAN_OR_EQUAL_TO(withValue((criteria, column, value) -> criteria.lessThanOrEqualTo(column, (Comparable) value))),
    /** The field begins with the text, in the case it was typed. */
    STARTS_WITH(withText(String::startsWith,
            (criteria, column, text) -> criteria.like(column, literal((String) text) + "%", escape()))),
    /** The text is anywhere in the field, whatever its case. */
    CONTAINS_TEXT(withText((name, text) -> lower(name).contains(lower(text)),
            (criteria, column, text) -> criteria.like(criteria.lower(column), "%" + literal(lower((String) text)) + "%", escape()))),
    /** The field is one of the listed values. */
    CONTAINS((field, filter) -> {
        if (filter.getValues() == null) {
            throw FilterRefusal.inField(FilterRefusal.Reason.VALUE_MISSING, filter.getFilterKey(), "CONTAINS on " + filter.getFilterKey() + " needs its values as a list in 'values'");
        }
        List<Object> values = filter.getValues().stream().map(value -> field.read(filter.getFilterKey(), value)).toList();
        return (criteria, column) -> oneOf(criteria, column, values);
    }),
    IS_NULL((_, _) -> CriteriaBuilder::isNull),
    IS_NOT_NULL((_, _) -> CriteriaBuilder::isNotNull);

    private final Rule rule;

    FilterOperation(Rule rule) {
        this.rule = rule;
    }

    Condition on(SearchableField field, QueryFilter filter) {
        return rule.read(field, filter);
    }

    /** What the database checks on the field's column. */
    interface Condition {
        Predicate on(CriteriaBuilder criteria, Path column);
    }

    private interface Rule {
        Condition read(SearchableField field, QueryFilter filter);
    }

    private interface Comparison {
        Predicate compare(CriteriaBuilder criteria, Path column, Object value);
    }

    private static Rule withValue(Comparison comparison) {
        return (field, filter) -> {
            Object value = field.read(filter.getFilterKey(), filter.getValue());
            return (criteria, column) -> comparison.compare(criteria, column, value);
        };
    }

    /** A constant is matched by its name here, since its column cannot be read as text; a date holds no text to match. */
    private static Rule withText(BiPredicate<String, String> nameMatches, Comparison comparison) {
        return (field, filter) -> {
            if (field.isDate()) {
                throw FilterRefusal.inField(FilterRefusal.Reason.TEXT_ASKED_OF_DATE, filter.getFilterKey(), filter.getOperation() + " needs a text field; " + filter.getFilterKey() + " is a date");
            }
            String text = field.textOf(filter.getFilterKey(), filter.getValue());
            if (field.isConstant()) {
                List<?> named = field.constantsNamed(name -> nameMatches.test(name, text));
                return (criteria, column) -> oneOf(criteria, column, named);
            }
            return (criteria, column) -> comparison.compare(criteria, column, text);
        };
    }

    private static Predicate oneOf(CriteriaBuilder criteria, Path column, List<?> values) {
        return values.isEmpty() ? criteria.disjunction() : column.in(values);
    }

    private static String lower(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    /** The caller's text as literal LIKE text: its own % and _ match themselves, not any text (W-388a, D-1092). */
    private static String literal(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static char escape() {
        return '\\';
    }
}
