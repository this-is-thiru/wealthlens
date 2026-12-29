package com.thiru.wealthlens.shared.entity.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.dto.FilterRefusal;
import com.thiru.wealthlens.shared.dto.FilterRefusal.Reason;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.QueryFilter.LogicalOperation;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** What a search refuses before it reaches the database; what it finds is QueryFilterSearchIntegrationTest's. */
class QueryBuilderTest {

    private static final Map<String, SearchableField> FIELDS = Map.of("stock_code", SearchableField.text("stockCode"),
            "transaction_date", SearchableField.date("transactionDate"), "broker_name", SearchableField.constant("brokerName", BrokerName.class),
            "side", SearchableField.constant("transactionType", TransactionType.class));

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

    /** W-910: beside the sentence, the code, the field as the caller names it, and the values it takes where it takes only some. */
    @Test
    void build_whenAFilterCannotBeRead_givesTheReasonAndTheField() {
        // When / Then
        assertThat(refusal(filter("account_holder", FilterOperation.EQUALS, "A"))).isEqualTo(facts(Reason.FIELD_NOT_FILTERED, "account_holder"));
        assertThat(refusal(filter(null, FilterOperation.EQUALS, "A"))).isEqualTo(facts(Reason.FIELD_NOT_FILTERED, null));
        assertThat(refusal(filter("stock_code", null, "A"))).isEqualTo(facts(Reason.OPERATION_MISSING, "stock_code"));
        assertThat(refusal(filter("stock_code", FilterOperation.EQUALS, null))).isEqualTo(facts(Reason.VALUE_MISSING, "stock_code"));
        assertThat(refusal(filter("stock_code", FilterOperation.CONTAINS, "A"))).isEqualTo(facts(Reason.VALUE_MISSING, "stock_code"));
        assertThat(refusal(filter("transaction_date", FilterOperation.EQUALS, "2024-12-3"))).isEqualTo(facts(Reason.NOT_A_DATE, "transaction_date"));
        assertThat(refusal(filter("transaction_date", FilterOperation.CONTAINS_TEXT, "2024")))
                .isEqualTo(facts(Reason.TEXT_ASKED_OF_DATE, "transaction_date"));
        assertThat(refusal(filter("side", FilterOperation.EQUALS, "HOLD")))
                .isEqualTo(new FilterRefusal(Reason.VALUE_NOT_ACCEPTED, Optional.of("side"), List.of("BUY", "SELL")));
    }

    @Test
    void build_whenFiltersAreNotJoinedAsASearchTakesThem_saysSo() {
        // Given
        QueryFilter stock = filter("stock_code", FilterOperation.EQUALS, "TCS");
        QueryFilter joinedByOr = filter("stock_code", FilterOperation.EQUALS, "TCS");
        joinedByOr.setLogicalOperation(LogicalOperation.OR);

        // When / Then
        assertThat(List.of(joinedByOr, anyOf(), anyOf(stock, anyOf(stock))))
                .allSatisfy(filter -> assertThat(refusal(filter)).isEqualTo(facts(Reason.GROUP_NOT_VALID, null)));
    }

    private static Object refusal(QueryFilter filter) {
        return RefusalFacts.of(() -> build(filter));
    }

    private static FilterRefusal facts(Reason reason, String field) {
        return new FilterRefusal(reason, Optional.ofNullable(field), List.of());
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
