package com.thiru.wealthlens.portfolio.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.dto.HoldingsReconciliation;
import com.thiru.wealthlens.portfolio.dto.HoldingsReconciliation.Line;
import com.thiru.wealthlens.portfolio.dto.StockLastTrade;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.dto.enums.ReconciliationStatus;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class HoldingsReconciliationServiceTest {

    private static final String EMAIL = "holder@example.com";
    private static final String HOLDER = "Holder One";
    private static final LocalDate STATEMENT_DATE = LocalDate.of(2026, 11, 1);

    @Mock
    private InstrumentAliasService instrumentAliasService;

    @Mock
    private PortfolioRepository portfolioRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @InjectMocks
    private HoldingsReconciliationService service;

    /** A Fyers statement dated 01/11/2026 whose holdings start on line 6. */
    private static MockMultipartFile fyers(String... holdings) {
        String text = "Report Title,Holding statements report\nDate,01/11/2026\n\n"
                + "Name,Qty,Buy price,Invested value,Current value,Unrealised P&L,Unrealised P&L %,Previous close,ISIN\n"
                + String.join("\n", holdings) + "\n";
        return new MockMultipartFile("file", "holdings.csv", "text/csv", text.getBytes(StandardCharsets.UTF_8));
    }

    private static String holding(String symbol, String quantity, String price, String invested, String isin) {
        return "NSE:" + symbol + "-EQ," + quantity + "," + price + ",\"" + invested + "\",0.00,0.00,0.00,0.00," + isin;
    }

    private static AssetEntity lot(String stockCode, double quantity, double price) {
        AssetEntity lot = new AssetEntity();
        lot.setStockCode(stockCode);
        lot.setQuantity(quantity);
        lot.setPrice(price);
        return lot;
    }

    private void registered(String isin, String stockCode) {
        when(instrumentAliasService.stockCodeOf(eq(InstrumentAliasKind.ISIN), isNull(), eq(isin))).thenReturn(Optional.ofNullable(stockCode));
    }

    @Test
    void reconcile_whenEachCaseIsPresent_answersOneLinePerInstrumentInFileOrderThenTheAppsOwn() {
        // Given — ACME equal (6 + 4 = 10), BETA 4 at the broker against 3, ZETA not registered, EPSILON at the broker only,
        // GAMMA in the app only; a sold ACME lot (quantity 0) counts for nothing
        registered("INE000A01011", "ACME");
        registered("INE000B01011", "BETA");
        registered("INE000Z01011", null);
        registered("INE000E01011", "EPSILON");
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolder(EMAIL, BrokerName.FYERS, HOLDER)).thenReturn(List.of(
                lot("ACME", 6, 100), lot("ACME", 4, 110), lot("ACME", 0, 90), lot("BETA", 3, 200), lot("GAMMA", 5, 50)));
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.FYERS, HOLDER)).thenReturn(List.of(
                new StockLastTrade("ACME", LocalDate.of(2026, 6, 1)), new StockLastTrade("GAMMA", LocalDate.of(2026, 11, 15))));
        when(transactionRepository.findTradeDatesAfter(EMAIL, BrokerName.FYERS, HOLDER, STATEMENT_DATE))
                .thenReturn(List.of(LocalDate.of(2026, 11, 15)));
        MockMultipartFile file = fyers(holding("ACME", "10.00", "100.00", "1,000.00", "INE000A01011"),
                holding("BETA", "4.00", "190.00", "760.00", "INE000B01011"),
                holding("ZETA", "1.00", "10.00", "10.00", "INE000Z01011"),
                holding("EPSILON", "2.00", "5.00", "10.00", "INE000E01011"));

        // When
        HoldingsReconciliation answer = service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, HOLDER, file);

        // Then
        assertThat(answer.statementDate()).isEqualTo(STATEMENT_DATE);
        assertThat(answer.recordedThrough()).contains(LocalDate.of(2026, 11, 15));
        assertThat(answer.tradeDatesAfterStatement()).containsExactly(LocalDate.of(2026, 11, 15));
        assertThat(answer.lines()).extracting(Line::status).containsExactly(ReconciliationStatus.EQUAL,
                ReconciliationStatus.QUANTITY_DIFFERS, ReconciliationStatus.UNREGISTERED, ReconciliationStatus.ONLY_AT_BROKER,
                ReconciliationStatus.ONLY_IN_APP);
        Line acme = answer.lines().get(0);
        assertMoney(10.0, acme.app().orElseThrow().openQuantity());
        // (6 × 100 + 4 × 110) ÷ 10 = 104
        assertMoney(104.0, acme.app().orElseThrow().averagePrice().orElseThrow());
        assertThat(acme.app().orElseThrow().lastTrade()).contains(LocalDate.of(2026, 6, 1));
        assertMoney(0.0, acme.quantityGap().orElseThrow());
        assertMoney(1.0, answer.lines().get(1).quantityGap().orElseThrow());
        assertThat(answer.lines().get(1).app().orElseThrow().lastTrade()).isEmpty();
        Line zeta = answer.lines().get(2);
        assertThat(zeta.stockCode()).isEmpty();
        assertThat(zeta.app()).isEmpty();
        assertThat(zeta.quantityGap()).isEmpty();
        assertThat(zeta.broker().orElseThrow().isin()).isEqualTo("INE000Z01011");
        Line epsilon = answer.lines().get(3);
        assertMoney(0.0, epsilon.app().orElseThrow().openQuantity());
        assertThat(epsilon.app().orElseThrow().averagePrice()).isEmpty();
        assertMoney(2.0, epsilon.quantityGap().orElseThrow());
        Line gamma = answer.lines().get(4);
        assertThat(gamma.stockCode()).contains("GAMMA");
        assertThat(gamma.broker()).isEmpty();
        assertMoney(-5.0, gamma.quantityGap().orElseThrow());
    }

    @Test
    void reconcile_whenTheAppHoldsNoTrade_answersNoRecordedThroughDate() {
        // Given
        registered("INE000A01011", "ACME");
        when(transactionRepository.findTradeDatesAfter(any(), any(), any(), any())).thenReturn(List.of());

        // When
        HoldingsReconciliation answer = service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, HOLDER,
                fyers(holding("ACME", "1.00", "10.00", "10.00", "INE000A01011")));

        // Then
        assertThat(answer.recordedThrough()).isEmpty();
        assertThat(answer.lines()).extracting(Line::status).containsExactly(ReconciliationStatus.ONLY_AT_BROKER);
    }

    @Test
    void reconcile_whenTheAppHoldsAFractionBelowTheStatementsScale_comparesAtTheStatementsTwoDecimals() {
        // Given — 9.996 is 10.00 at two decimals, half up
        registered("INE000A01011", "ACME");
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolder(EMAIL, BrokerName.FYERS, HOLDER))
                .thenReturn(List.of(lot("ACME", 9.996, 100)));

        // When
        HoldingsReconciliation answer = service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, HOLDER,
                fyers(holding("ACME", "10.00", "100.00", "1,000.00", "INE000A01011")));

        // Then
        assertThat(answer.lines()).extracting(Line::status).containsExactly(ReconciliationStatus.EQUAL);
    }

    @Test
    void reconcile_whenTwoIsinsNameOneStock_refusesTheStatement() {
        // Given
        registered("INE000A01011", "ACME");
        registered("INE000A01029", "ACME");

        // When / Then
        assertThatThrownBy(() -> service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, HOLDER,
                fyers(holding("ACME", "1.00", "10.00", "10.00", "INE000A01011"),
                        holding("ACMENEW", "1.00", "10.00", "10.00", "INE000A01029"))))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Rows 5 and 6").hasMessageContaining("both name ACME");
    }

    @Test
    void reconcile_whenTheBrokersStatementHasNotBeenRead_refusesIt() {
        // When / Then
        assertThatThrownBy(() -> service.reconcile(UserMail.from(EMAIL), BrokerName.UPSTOX, HOLDER, fyers()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("No UPSTOX holdings statement is accepted yet");
    }

    @Test
    void reconcile_whenTheBrokerIsZerodha_readsTheFileAsAZerodhaWorkbook() {
        // When / Then — a Fyers CSV is not the workbook Zerodha's statement is
        assertThatThrownBy(() -> service.reconcile(UserMail.from(EMAIL), BrokerName.ZERODHA, HOLDER, fyers()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a valid OOXML");
    }

    @Test
    void reconcile_whenNoHolderIsNamed_refusesIt() {
        // When / Then
        assertThatThrownBy(() -> service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, " ", fyers()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("accountHolder is required");
    }
}
