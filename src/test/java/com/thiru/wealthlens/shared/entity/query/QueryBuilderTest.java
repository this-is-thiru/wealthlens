package com.thiru.wealthlens.shared.entity.query;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.QueryFilter.LogicalOperation;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** What a search refuses before it reaches the database; what it finds is QueryFilterSearchIntegrationTest's. */
class QueryBuilderTest {

    private static final Map<String, SearchableField> FIELDS = Map.of("stock_code", SearchableField.text("stockCode"),
            "transaction_date", SearchableField.date("transactionDate"), "broker_name", SearchableField.constant("brokerName", BrokerName.class));

    @ParameterizedTest
    @MethodSource("refusedFilters")
    void build_whenAFilterCannotBeRead_refusesNamingWhy(QueryFilter filter, String reason) {
        // When / Then
        assertThatThrownBy(() -> build(filter)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(reason);
    }

    private static Stream<Arguments> refusedFilters() {
        QueryFilter stock = filter("stock_code", FilterOperation.EQUALS, "TCS");
        return Stream.of(
                // No row keeps the holder's name since W-502b; the register does
                Arguments.of(filter("account_holder", FilterOperation.STARTS_WITH, "Lakshmi"), "not allowed for filtering: [account_holder]"),
                Arguments.of(filter(null, FilterOperation.EQUALS, "TCS"), "not allowed for filtering"),
                Arguments.of(filter("stock_code", null, "TCS"), "stock_code needs an operation"),
                Arguments.of(filter("stock_code", FilterOperation.EQUALS, null), "stock_code needs a value"),
                Arguments.of(filter("stock_code", FilterOperation.CONTAINS, "TCS"), "needs its values as a list in 'values'"),
                Arguments.of(filter("broker_name", FilterOperation.EQUALS, "Nobody"), "broker_name must be one of"),
                Arguments.of(filter("transaction_date", FilterOperation.EQUALS, "2024-12-3"), "got '2024-12-3' for transaction_date"),
                Arguments.of(filter("transaction_date", FilterOperation.CONTAINS_TEXT, "2024"), "transaction_date is a date"),
                Arguments.of(QueryFilter.builder().filterKey("stock_code").operation(FilterOperation.EQUALS).value("TCS")
                        .logicalOperation(LogicalOperation.OR).build(), "anyOf"),
                Arguments.of(QueryFilter.builder().filterKey("stock_code").operation(FilterOperation.EQUALS).value("TCS")
                        .expressionLogicalOperation(LogicalOperation.OR).build(), "anyOf"),
                Arguments.of(anyOf(), "at least one filter"),
                Arguments.of(QueryFilter.builder().filterKey("stock_code").anyOf(List.of(stock)).build(), "names no filterKey"),
                Arguments.of(anyOf(stock, anyOf(stock)), "cannot hold another group"),
                Arguments.of(anyOf(stock, filter("email", FilterOperation.EQUALS, "other@example.com")), "not allowed for filtering: [email]"));
    }

    @Test
    void build_whenAFilterNamesAnEmail_dropsItRatherThanRefusing() {
        // When / Then — as before W-663: whose rows are read comes from the token
        assertThatCode(() -> build(filter("email", FilterOperation.EQUALS, "other@example.com"))).doesNotThrowAnyException();
    }

    private static void build(QueryFilter filter) {
        QueryBuilder.build(UserMail.from("holder@example.com"), FIELDS, List.of(filter));
    }

    private static QueryFilter filter(String key, FilterOperation operation, String value) {
        return QueryFilter.builder().filterKey(key).operation(operation).value(value).build();
    }

    private static QueryFilter anyOf(QueryFilter... filters) {
        return QueryFilter.builder().anyOf(List.of(filters)).build();
    }
}
