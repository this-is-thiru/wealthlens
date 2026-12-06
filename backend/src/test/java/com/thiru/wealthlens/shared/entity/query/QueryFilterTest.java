package com.thiru.wealthlens.shared.entity.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class QueryFilterTest {

    private static List<QueryFilter> filterOn(String key, QueryFilter.FilterOperation operation) {
        return new ArrayList<>(List.of(QueryFilter.builder().filterKey(key).operation(operation).value("Lakshmi").build()));
    }

    @Test
    void validateAndSanitizationOfQueryFilters_whenTheAccountHolderIsMatchedById_keepsItsName() {
        // Given — a row names its holder by id (W-502a)
        List<QueryFilter> filters = filterOn("account_holder_id", QueryFilter.FilterOperation.EQUALS);

        // When
        QueryFilter.validateAndSanitizationOfQueryFilters(filters, UserMail.from("holder@example.com"));

        // Then — QueryBuilder turns the stored name into the property, as for every other key
        assertThat(filters).extracting(QueryFilter::getFilterKey).containsExactlyInAnyOrder("account_holder_id", "email");
    }

    @Test
    void validateAndSanitizationOfQueryFilters_whenTheAccountHolderIsNamedInWords_refuses() {
        // Given — no row keeps the holder's name since W-502b; the register does
        List<QueryFilter> filters = filterOn("account_holder", QueryFilter.FilterOperation.STARTS_WITH);

        // When / Then
        assertThatThrownBy(() -> QueryFilter.validateAndSanitizationOfQueryFilters(filters, UserMail.from("holder@example.com")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("account_holder");
    }

    @Test
    void validateAndSanitizationOfQueryFilters_whenAPlainFieldIsMatchedByPrefix_keepsItsName() {
        // Given
        List<QueryFilter> filters = filterOn("stock_code", QueryFilter.FilterOperation.STARTS_WITH);

        // When
        QueryFilter.validateAndSanitizationOfQueryFilters(filters, UserMail.from("holder@example.com"));

        // Then
        assertThat(filters).extracting(QueryFilter::getFilterKey).containsExactlyInAnyOrder("stock_code", "email");
    }
}
