package com.thiru.wealthlens.shared.entity.query;

import com.thiru.wealthlens.shared.dto.FilterRefusal;
import com.thiru.wealthlens.shared.util.time.TLocalDate;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/**
 * One field a caller may filter a table on: the entity's property and the type its values are read as (W-663). Each searched
 * entity declares its own, keyed by the name a caller sends.
 */
public record SearchableField(String property, Class<?> type) {

    public static SearchableField text(String property) {
        return new SearchableField(property, String.class);
    }

    public static SearchableField date(String property) {
        return new SearchableField(property, LocalDate.class);
    }

    public static SearchableField constant(String property, Class<? extends Enum<?>> type) {
        return new SearchableField(property, type);
    }

    /** The caller's value as the field's own type, so a value of another kind is refused before the query runs. */
    Object read(String filterKey, Object value) {
        String text = textOf(filterKey, value);
        if (isDate()) {
            return readDate(filterKey, text);
        }
        if (isConstant()) {
            return constantsNamed(text::equals).stream().findFirst().orElseThrow(() -> FilterRefusal.notAccepted(filterKey,
                    constantsNamed(_ -> true).stream().map(constant -> ((Enum<?>) constant).name()).toList(), filterKey + " must be one of " + Arrays.toString(type.getEnumConstants()) + "; got '" + text + "'"));
        }
        return text;
    }

    String textOf(String filterKey, Object value) {
        if (value == null) {
            throw FilterRefusal.inField(FilterRefusal.Reason.VALUE_MISSING, filterKey, "A filter on " + filterKey + " needs a value");
        }
        return value.toString();
    }

    boolean isDate() {
        return type == LocalDate.class;
    }

    boolean isConstant() {
        return type.isEnum();
    }

    List<?> constantsNamed(Predicate<String> name) {
        return Arrays.stream(type.getEnumConstants()).filter(constant -> name.test(((Enum<?>) constant).name())).toList();
    }

    private static LocalDate readDate(String filterKey, String text) {
        try {
            return TLocalDate.convertToDate(text);
        } catch (DateTimeParseException notADate) {
            // The caller's value, so a 400 naming it (W-415), not the parser's 500
            throw FilterRefusal.inField(FilterRefusal.Reason.NOT_A_DATE, filterKey, "A date filter's value must be a date as yyyy-MM-dd; got '"
                    + text + "' for " + filterKey);
        }
    }
}
