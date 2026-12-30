package com.thiru.wealthlens.shared.exception;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.TypeMismatchException;
import org.springframework.validation.FieldError;

/**
 * One field or parameter of a request to correct (W-908), so a form can mark it. It never holds what was sent, which may be a password.
 *
 * @param field as the caller writes it: {@code months}, {@code rules[0].perLot}
 * @param needs what the field must be, read after its name: "must be greater than 0"
 * @param accepted the values the field takes, where it takes only some; else empty
 */
public record FieldFault(String field, Reason reason, String needs, List<String> accepted) {

    /** What is wrong with the field. */
    public enum Reason {
        MISSING,
        /** The value is not one of those the field takes. */
        VALUE_NOT_ACCEPTED,
        /** Not a date, a number or whatever else the field is. */
        WRONG_FORMAT,
        TOO_SMALL,
        TOO_LARGE,
        TOO_MANY_DIGITS,
        TOO_LONG,
        /** A date before the first one an entry may have (W-952). */
        TOO_EARLY,
        /** The text holds a zero character, which no table can store (W-906). */
        ZERO_CHARACTER,
        /** The request takes no such field. */
        FIELD_NOT_KNOWN,
        NOT_VALID
    }

    static FieldFault of(String field, Reason reason, String needs) {
        return new FieldFault(field, reason, needs, List.of());
    }

    static FieldFault notOfType(String field, Class<?> type) {
        List<String> constants = type.isEnum() ? Arrays.stream(type.getEnumConstants()).map(String::valueOf).toList() : List.of();
        return new FieldFault(field, type.isEnum() ? Reason.VALUE_NOT_ACCEPTED : Reason.WRONG_FORMAT, "must be " + accepted(type), constants);
    }

    /** A value Spring could not bind is told by its type, since Spring's own text names classes (W-905); a constraint by its message. */
    static FieldFault of(FieldError error) {
        if (isOfAnotherType(error)) {
            Class<?> type = error.unwrap(TypeMismatchException.class).getRequiredType();
            return type == null ? of(error.getField(), Reason.WRONG_FORMAT, "is not valid") : notOfType(error.getField(), type);
        }
        return of(error.getField(), reasonOf(error.getCode()), error.getDefaultMessage());
    }

    static boolean isOfAnotherType(FieldError error) {
        return error.contains(TypeMismatchException.class);
    }

    /** @param part what the caller knows the field as, "Field" or "Parameter" */
    String sentence(String part) {
        return part + " '" + field + "' " + needs;
    }

    /** @param constraint the simple name of the constraint the value broke, or null where the refusal names none */
    private static Reason reasonOf(String constraint) {
        return switch (constraint) {
            case "NotNull", "NotBlank", "NotEmpty" -> Reason.MISSING;
            case "Min", "DecimalMin", "Positive", "PositiveOrZero" -> Reason.TOO_SMALL;
            case "Max", "DecimalMax" -> Reason.TOO_LARGE;
            case "Digits" -> Reason.TOO_MANY_DIGITS;
            case "Size" -> Reason.TOO_LONG;
            case "EntryDate" -> Reason.TOO_EARLY;
            case null, default -> Reason.NOT_VALID;
        };
    }

    /** What a value of {@code type} must be, in the caller's words; the formats are the ones the controllers bind. */
    private static String accepted(Class<?> type) {
        if (type.isEnum()) {
            return "one of " + Arrays.toString(type.getEnumConstants());
        }
        if (type == double.class || type == Double.class || type == BigDecimal.class) {
            return "a number";
        }
        if (type == int.class || type == Integer.class) {
            return "a whole number";
        }
        if (type == boolean.class || type == Boolean.class) {
            return "true or false";
        }
        if (type == LocalDate.class) {
            return "a date as yyyy-MM-dd";
        }
        if (type == LocalDateTime.class) {
            return "a date and time as yyyy-MM-dd'T'HH:mm:ss";
        }
        return "a " + type.getSimpleName();
    }
}
