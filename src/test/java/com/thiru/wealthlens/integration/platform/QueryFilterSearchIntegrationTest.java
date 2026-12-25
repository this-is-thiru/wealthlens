package com.thiru.wealthlens.integration.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.entity.query.FilterOperation;
import com.thiru.wealthlens.shared.entity.query.QueryBuilder;
import com.thiru.wealthlens.shared.entity.query.QueryFilter;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.domain.Specification;

/**
 * The ad-hoc {@code QueryFilter} / {@link QueryBuilder} search path, ported from MongoDB's {@code Criteria} to a
 * JPA {@link Specification} (W-337e, D-949 C6a). Renamed from {@code MongoTemplateIntegrationTest} — the service it
 * exercised, {@code MongoTemplateService}, is removed.
 */
public class QueryFilterSearchIntegrationTest extends AbstractIntegrationTest {

    private static final String TEST_EMAIL = "queryfilter@test.com";
    private static final String OTHER_EMAIL = "other@test.com";

    @Autowired
    private TransactionRepository transactionRepository;

    @Test
    void search_whenValidFilters_shouldReturnResults() {
        // GIVEN
        String email = TEST_EMAIL;

        TransactionEntity txn = new TransactionEntity();
        txn.setEmail(email);
        txn.setAccountHolderId(ownHolderId(email));
        txn.setStockCode("RELIANCE");
        txn.setStockName("Reliance Industries");
        txn.setPrice(2500.0);
        txn.setQuantity(10.0);
        txn.setTransactionType(TransactionType.BUY);
        txn.setTransactionDate(LocalDate.of(2024, 1, 15));
        txn.setBrokerName(BrokerName.ZERODHA);
        transactionRepository.save(onFile(txn));

        List<QueryFilter> filters = new ArrayList<>(List.of(
                QueryFilter.builder()
                        .filterKey("stock_code")
                        .operation(FilterOperation.EQUALS)
                        .value("RELIANCE")
                        .isDateField(false)
                        .build()
        ));

        // WHEN
        List<TransactionEntity> results = search(email, filters);

        // THEN
        assertEquals(1, results.size());
        assertEquals("RELIANCE", results.get(0).getStockCode());
    }

    @Test
    void search_whenInvalidFilter_shouldThrow() {
        // GIVEN
        String email = TEST_EMAIL;

        List<QueryFilter> filters = new ArrayList<>(List.of(
                QueryFilter.builder()
                        .filterKey("invalidField")
                        .operation(FilterOperation.EQUALS)
                        .value("test")
                        .build()
        ));

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> search(email, filters));
    }

    @Test
    void search_whenOtherUser_shouldNotLeakData() {
        // GIVEN
        String email1 = TEST_EMAIL;
        String email2 = OTHER_EMAIL;

        TransactionEntity txn1 = new TransactionEntity();
        txn1.setEmail(email1);
        txn1.setAccountHolderId(ownHolderId(email1));
        txn1.setStockCode("TCS");
        txn1.setStockName("Tata Consultancy Services");
        txn1.setPrice(3800.0);
        txn1.setQuantity(5.0);
        txn1.setTransactionType(TransactionType.BUY);
        txn1.setTransactionDate(LocalDate.now());
        txn1.setBrokerName(BrokerName.ZERODHA);
        transactionRepository.save(onFile(txn1));

        TransactionEntity txn2 = new TransactionEntity();
        txn2.setEmail(email2);
        txn2.setAccountHolderId(ownHolderId(email2));
        txn2.setStockCode("INFY");
        txn2.setStockName("Infosys Ltd");
        txn2.setPrice(1500.0);
        txn2.setQuantity(10.0);
        txn2.setTransactionType(TransactionType.BUY);
        txn2.setTransactionDate(LocalDate.now());
        txn2.setBrokerName(BrokerName.ZERODHA);
        transactionRepository.save(onFile(txn2));

        // WHEN
        List<TransactionEntity> email1Results = search(email1, new ArrayList<>());
        List<TransactionEntity> email2Results = search(email2, new ArrayList<>());

        // THEN
        assertEquals(1, email1Results.size());
        assertEquals("TCS", email1Results.get(0).getStockCode());
        assertEquals(1, email2Results.size());
        assertEquals("INFY", email2Results.get(0).getStockCode());
        assertEquals(0, email1Results.stream()
                .filter(t -> t.getStockCode().equals("INFY"))
                .count());
    }

    @Test
    void search_whenEmptyFilters_shouldReturnAllForUser() {
        // GIVEN
        String email = TEST_EMAIL;

        TransactionEntity txn1 = new TransactionEntity();
        txn1.setEmail(email);
        txn1.setAccountHolderId(ownHolderId(email));
        txn1.setStockCode("RELIANCE");
        txn1.setStockName("Reliance Industries");
        txn1.setPrice(2500.0);
        txn1.setQuantity(10.0);
        txn1.setTransactionType(TransactionType.BUY);
        txn1.setTransactionDate(LocalDate.of(2024, 1, 15));
        txn1.setBrokerName(BrokerName.ZERODHA);
        transactionRepository.save(onFile(txn1));

        TransactionEntity txn2 = new TransactionEntity();
        txn2.setEmail(email);
        txn2.setAccountHolderId(ownHolderId(email));
        txn2.setStockCode("TCS");
        txn2.setStockName("Tata Consultancy Services");
        txn2.setPrice(3800.0);
        txn2.setQuantity(5.0);
        txn2.setTransactionType(TransactionType.BUY);
        txn2.setTransactionDate(LocalDate.of(2024, 2, 20));
        txn2.setBrokerName(BrokerName.ZERODHA);
        transactionRepository.save(onFile(txn2));

        // WHEN
        List<TransactionEntity> results = search(email, new ArrayList<>());

        // THEN
        assertEquals(2, results.size());
    }

    @Test
    void search_whenAGroupMatchesAnotherUsersRow_answersTheCallersOwnAlone() {
        // Given — W-663: the group is wide open, and the email check sits outside it
        saveTransaction("TCS");
        saveTransaction("INFY");
        saveTransactionOf(OTHER_EMAIL, "WIPRO");
        QueryFilter anyStock = anyOf(filter("stock_code", FilterOperation.EQUALS, "WIPRO"), filter("stock_code", FilterOperation.IS_NOT_NULL, null));

        // When
        List<TransactionEntity> found = search(TEST_EMAIL, List.of(anyStock));

        // Then
        assertThat(found).extracting(TransactionEntity::getStockCode).containsExactlyInAnyOrder("TCS", "INFY");
    }

    @Test
    void search_whenAFilterStandsBesideAGroup_needsBothToHold() {
        // Given
        saveTransaction("TCS");
        saveTransaction("INFY");
        saveTransaction("WIPRO");
        QueryFilter either = anyOf(filter("stock_code", FilterOperation.CONTAINS_TEXT, "nf"), filter("stock_code", FilterOperation.EQUALS, "TCS"));

        // When
        List<TransactionEntity> found = search(TEST_EMAIL, List.of(either, filter("stock_code", FilterOperation.NOT_EQUALS, "TCS")));

        // Then
        assertThat(found).extracting(TransactionEntity::getStockCode).containsExactly("INFY");
    }

    @ParameterizedTest
    @CsvSource({"stock_code, CONTAINS_TEXT, fY, 1", "stock_code, CONTAINS_TEXT, %, 0", "broker_name, CONTAINS_TEXT, erod, 1",
        "broker_name, STARTS_WITH, ZER, 1", "broker_name, CONTAINS_TEXT, nobroker, 0", "broker_name, EQUALS, ZERODHA, 1",
        "broker_name, NOT_EQUALS, ZERODHA, 0", "transaction_type, EQUALS, SELL, 0", "transaction_date, EQUALS, 2024-01-15, 1",
        "transaction_date, GREATER_THAN, 2024-01-15, 0", "transaction_date, GREATER_THAN_OR_EQUAL_TO, 2024-01-15, 1",
        "transaction_date, LESSER_THAN, 2024-01-15, 0", "transaction_date, LESSER_THAN_OR_EQUAL_TO, 2024-01-15, 1"})
    void search_whenOneFilterIsSent_readsItsValueAsTheFieldsOwnType(String key, FilterOperation operation, String value, int found) {
        // Given — one trade: INFY, Zerodha, a buy on 2024-01-15
        saveTransaction("INFY");

        // When / Then
        assertThat(search(TEST_EMAIL, List.of(filter(key, operation, value)))).hasSize(found);
    }

    @Test
    void search_whenAListIsSent_findsTheRowsHoldingOneOfItsValues() {
        // Given
        saveTransaction("TCS");
        saveTransaction("INFY");

        // When / Then
        assertThat(search(TEST_EMAIL, List.of(oneOf("stock_code", "TCS", "WIPRO")))).hasSize(1);
        assertThat(search(TEST_EMAIL, List.of(oneOf("broker_name", "ZERODHA", "UPSTOX")))).hasSize(2);
        assertThat(search(TEST_EMAIL, List.of(oneOf("stock_code")))).isEmpty();
    }

    @Test
    void search_whenStartsWithCarriesAWildcard_matchesItLiterally() {
        // Given — W-388a (D-1092): the caller's % and _ were LIKE wildcards, so "%CS" found TCS
        saveTransaction("TCS");
        saveTransaction("INFY");

        // When
        List<TransactionEntity> wildcard = search(TEST_EMAIL, startsWith("%CS"));
        List<TransactionEntity> underscore = search(TEST_EMAIL, startsWith("T_S"));
        List<TransactionEntity> prefix = search(TEST_EMAIL, startsWith("TC"));

        // Then
        assertEquals(0, wildcard.size());
        assertEquals(0, underscore.size());
        assertEquals(1, prefix.size());
        assertEquals("TCS", prefix.get(0).getStockCode());
    }

    private void saveTransaction(String stockCode) {
        saveTransactionOf(TEST_EMAIL, stockCode);
    }

    private void saveTransactionOf(String email, String stockCode) {
        TransactionEntity txn = new TransactionEntity();
        txn.setEmail(email);
        txn.setAccountHolderId(ownHolderId(email));
        txn.setStockCode(stockCode);
        txn.setStockName(stockCode);
        txn.setPrice(100.0);
        txn.setQuantity(1.0);
        txn.setTransactionType(TransactionType.BUY);
        txn.setTransactionDate(LocalDate.of(2024, 1, 15));
        txn.setBrokerName(BrokerName.ZERODHA);
        transactionRepository.save(onFile(txn));
    }

    private static List<QueryFilter> startsWith(String prefix) {
        return List.of(filter("stock_code", FilterOperation.STARTS_WITH, prefix));
    }

    private static QueryFilter filter(String key, FilterOperation operation, String value) {
        return QueryFilter.builder().filterKey(key).operation(operation).value(value).build();
    }

    private static QueryFilter oneOf(String key, Object... values) {
        return QueryFilter.builder().filterKey(key).operation(FilterOperation.CONTAINS).values(List.of(values)).build();
    }

    private static QueryFilter anyOf(QueryFilter... filters) {
        return QueryFilter.builder().anyOf(List.of(filters)).build();
    }

    private List<TransactionEntity> search(String email, List<QueryFilter> filters) {
        return transactionRepository.findAll(QueryBuilder.build(UserMail.from(email), TransactionEntity.SEARCHABLE_FIELDS, filters));
    }
}
