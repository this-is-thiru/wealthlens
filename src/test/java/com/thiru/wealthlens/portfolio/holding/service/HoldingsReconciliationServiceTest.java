package com.thiru.wealthlens.portfolio.holding.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsReconciliation;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsReconciliation.Line;
import com.thiru.wealthlens.portfolio.holding.dto.enums.ReconciliationCause;
import com.thiru.wealthlens.portfolio.holding.dto.enums.ReconciliationStatus;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.StockLastTrade;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class HoldingsReconciliationServiceTest {

    private static final String EMAIL = "holder@example.com";
    private static final String HOLDER = "Holder One";
    private static final String HOLDER_ID = "holder-one";
    private static final LocalDate STATEMENT_DATE = LocalDate.of(2026, 11, 1);

    @Mock
    private InstrumentAliasService instrumentAliasService;

    @Mock
    private InstrumentService instrumentService;

    @Mock
    private PortfolioRepository portfolioRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private HoldingLedger holdingLedger;

    @Mock
    private AccountHolders accountHolders;

    @Mock
    private HoldingRebuildDryRun holdingRebuildDryRun;

    @Mock
    private PendingTradeRepository pendingTradeRepository;

    @Mock
    private CorporateActionRepository corporateActionRepository;

    @Mock
    private AppliedCorporateActionRepository appliedCorporateActionRepository;

    @Spy
    private Clock clock = Clock.fixed(Instant.parse("2026-11-01T04:30:00Z"), ZoneOffset.UTC);

    @InjectMocks
    private HoldingsReconciliationService service;

    @BeforeEach
    void setUp() {
        AccountHolderEntity holder = new AccountHolderEntity();
        holder.setId(HOLDER_ID);
        holder.setEmail(EMAIL);
        holder.setName(HOLDER);
        lenient().when(accountHolders.resolve(EMAIL, Optional.of(HOLDER_ID))).thenReturn(holder);
    }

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

    /** An Upstox statement, header on row 12 from column A; each row its first eight cells, Value Date, Rate and Valuation added. */
    private static MockMultipartFile upstox(Object[]... rows) {
        try (Workbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("HOLDING");
            sheet.createRow(0).createCell(0).setCellValue("UPSTOX SECURITIES PRIVATE LIMITED");
            Row date = sheet.createRow(8);
            date.createCell(0).setCellValue("Report Date Till");
            date.createCell(1).setCellValue("02-12-2026");
            Row header = sheet.createRow(11);
            List<String> columns = List.of("ISIN", "Scrip Name", "Current Qty", "Free Qty", "Freeze Qty", "Locked Qty", "Pledge Qty",
                    "Remat Qty", "Value Date", "Rate", "Valuation");
            for (int column = 0; column < columns.size(); column++) {
                header.createCell(column).setCellValue(columns.get(column));
            }
            for (int index = 0; index < rows.length; index++) {
                Row row = sheet.createRow(12 + index);
                row.createCell(0).setCellValue((String) rows[index][0]);
                row.createCell(1).setCellValue((String) rows[index][1]);
                for (int column = 2; column < 8; column++) {
                    row.createCell(column).setCellValue((Double) rows[index][column]);
                }
                row.createCell(8).setCellValue(LocalDate.of(2026, 12, 1));
                row.createCell(9).setCellValue(18.9);
                row.createCell(10).setCellValue(1.0);
            }
            book.write(out);
            return new MockMultipartFile("file", "holdings.xlsx", null, out.toByteArray());
        } catch (IOException unwritable) {
            throw new UncheckedIOException(unwritable);
        }
    }

    private static AssetEntity lot(String stockCode, double quantity, double price, AssetType assetType) {
        AssetEntity lot = lot(stockCode, quantity, price);
        lot.setAssetType(assetType);
        return lot;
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
        if (stockCode != null) {
            lenient().when(instrumentAliasService.isinOn(eq(stockCode), any())).thenReturn(Optional.of(isin));
        }
    }

    @Test
    void reconcile_whenEachCaseIsPresent_answersOneLinePerInstrumentInFileOrderThenTheAppsOwn() {
        // Given — ACME equal (6 + 4 = 10), BETA 4 at the broker against 3, ZETA not registered, EPSILON at the broker only,
        // GAMMA in the app only; a sold ACME lot (quantity 0) counts for nothing
        registered("INE000A01011", "ACME");
        registered("INE000B01011", "BETA");
        registered("INE000Z01011", null);
        registered("INE000E01011", "EPSILON");
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.FYERS, HOLDER_ID)).thenReturn(List.of(
                lot("ACME", 6, 100), lot("ACME", 4, 110), lot("ACME", 0, 90), lot("BETA", 3, 200), lot("GAMMA", 5, 50)));
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.FYERS, HOLDER_ID)).thenReturn(List.of(
                new StockLastTrade("ACME", LocalDate.of(2026, 6, 1)), new StockLastTrade("GAMMA", LocalDate.of(2026, 11, 15))));
        when(transactionRepository.findTradeDatesAfter(EMAIL, BrokerName.FYERS, HOLDER_ID, STATEMENT_DATE))
                .thenReturn(List.of(LocalDate.of(2026, 11, 15)));
        when(instrumentService.labelsOf(Set.of("ACME", "BETA", "EPSILON", "GAMMA"))).thenReturn(Map.of(
                "ACME", new InstrumentLabel("Acme Limited", InstrumentKind.COMPANY_SHARE), "GAMMA", new InstrumentLabel("Gamma Trust", InstrumentKind.REIT)));
        MockMultipartFile file = fyers(holding("ACME", "10.00", "100.00", "1,000.00", "INE000A01011"),
                holding("BETA", "4.00", "190.00", "760.00", "INE000B01011"),
                holding("ZETA", "1.00", "10.00", "10.00", "INE000Z01011"),
                holding("EPSILON", "2.00", "5.00", "10.00", "INE000E01011"));

        // When
        HoldingsReconciliation answer = service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, Optional.of(HOLDER_ID), file);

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
        assertThat(answer.lines()).extracting(Line::stockName).containsExactly(Optional.of("Acme Limited"), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of("Gamma Trust"));
        assertThat(gamma.instrumentKind()).contains(InstrumentKind.REIT);
        assertThat(answer.lines()).extracting(Line::isinMismatch).containsOnly(Optional.empty());
    }

    @Test
    void reconcile_whenTheKeyCannotBeReplayed_isUnexplainedNotATransfer() {
        // Given — ACME 20 at the broker against 10 in the app, and no replay of the key (the dry run answers none)
        registered("INE000A01011", "ACME");
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.FYERS, HOLDER_ID))
                .thenReturn(List.of(lot("ACME", 10, 100)));
        when(transactionRepository.findTradeDatesAfter(any(), any(), any(), any())).thenReturn(List.of());

        // When
        HoldingsReconciliation answer = service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, Optional.of(HOLDER_ID),
                fyers(holding("ACME", "20.00", "100.00", "2,000.00", "INE000A01011")));

        // Then — no replay ran, so nothing says a transfer is missing
        Line acme = answer.lines().getFirst();
        assertThat(acme.app().orElseThrow().replayedQuantity()).isEmpty();
        assertThat(acme.likelyCauses()).containsExactly(ReconciliationCause.UNEXPLAINED);
    }

    @Test
    void reconcile_whenTheAppHoldsNoTrade_answersNoRecordedThroughDate() {
        // Given
        registered("INE000A01011", "ACME");
        when(transactionRepository.findTradeDatesAfter(any(), any(), any(), any())).thenReturn(List.of());

        // When
        HoldingsReconciliation answer = service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, Optional.of(HOLDER_ID),
                fyers(holding("ACME", "1.00", "10.00", "10.00", "INE000A01011")));

        // Then
        assertThat(answer.recordedThrough()).isEmpty();
        assertThat(answer.lines()).extracting(Line::status).containsExactly(ReconciliationStatus.ONLY_AT_BROKER);
    }

    @Test
    void reconcile_whenTheAppHoldsAFractionBelowTheStatementsScale_comparesAtTheStatementsTwoDecimals() {
        // Given — 9.996 is 10.00 at two decimals, half up
        registered("INE000A01011", "ACME");
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.FYERS, HOLDER_ID))
                .thenReturn(List.of(lot("ACME", 9.996, 100)));

        // When
        HoldingsReconciliation answer = service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, Optional.of(HOLDER_ID),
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
        assertThatThrownBy(() -> service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, Optional.of(HOLDER_ID),
                fyers(holding("ACME", "1.00", "10.00", "10.00", "INE000A01011"),
                        holding("ACMENEW", "1.00", "10.00", "10.00", "INE000A01029"))))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Rows 5 and 6").hasMessageContaining("both name ACME")
                .extracting(refused -> ((ExplainedRefusalException) refused).getFacts()).isEqualTo(new FileRefusal(
                        FileRefusal.Reason.HOLDING_LISTED_TWICE, Optional.empty(), Optional.of(6), Optional.empty()));
    }

    @Test
    void reconcile_whenUpstoxCutsAFundsUnits_countsUnitsWithinOneHundredthEqualAndShowsTheGap() {
        // Given — the app holds 886.357 units; Upstox writes 886.35: 0.007 apart, under 0.01 (C5a)
        registered("INF000A01AB1", "ACME_FUND");
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.UPSTOX, HOLDER_ID))
                .thenReturn(List.of(lot("ACME_FUND", 886.357, 18, AssetType.MUTUAL_FUND)));

        // When
        HoldingsReconciliation answer = service.reconcile(UserMail.from(EMAIL), BrokerName.UPSTOX, Optional.of(HOLDER_ID),
                upstox(new Object[] {"INF000A01AB1", "ACME NS250IF D-GROW", 886.35, 886.35, 0.0, 0.0, 0.0, 0.0}));

        // Then — 886.35 − 886.357 = −0.007
        assertThat(answer.lines()).extracting(Line::status).containsExactly(ReconciliationStatus.EQUAL);
        assertMoney(-0.007, answer.lines().getFirst().quantityGap().orElseThrow());
        assertThat(answer.lines().getFirst().broker().orElseThrow().averagePrice()).isEmpty();
    }

    @Test
    void reconcile_whenUpstoxsFundUnitsDifferByAHundredthOrMore_reportsTheDifference() {
        // Given — 886.37 against 886.35: 0.02 apart
        registered("INF000A01AB1", "ACME_FUND");
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.UPSTOX, HOLDER_ID))
                .thenReturn(List.of(lot("ACME_FUND", 886.37, 18, AssetType.MUTUAL_FUND)));

        // When
        HoldingsReconciliation answer = service.reconcile(UserMail.from(EMAIL), BrokerName.UPSTOX, Optional.of(HOLDER_ID),
                upstox(new Object[] {"INF000A01AB1", "ACME NS250IF D-GROW", 886.35, 886.35, 0.0, 0.0, 0.0, 0.0}));

        // Then
        assertThat(answer.lines()).extracting(Line::status).containsExactly(ReconciliationStatus.QUANTITY_DIFFERS);
    }

    @Test
    void reconcile_whenUpstoxListsShares_comparesThemExactly() {
        // Given — shares are whole on both sides, so the hundredth allowed a fund does not apply
        registered("INE000A01011", "ACME");
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.UPSTOX, HOLDER_ID))
                .thenReturn(List.of(lot("ACME", 2, 200, AssetType.EQUITY)));

        // When
        HoldingsReconciliation answer = service.reconcile(UserMail.from(EMAIL), BrokerName.UPSTOX, Optional.of(HOLDER_ID),
                upstox(new Object[] {"INE000A01011", "ACME LTD -EQ", 3.0, 3.0, 0.0, 0.0, 0.0, 0.0}));

        // Then
        assertThat(answer.lines()).extracting(Line::status).containsExactly(ReconciliationStatus.QUANTITY_DIFFERS);
        assertMoney(1.0, answer.lines().getFirst().quantityGap().orElseThrow());
    }

    @Test
    void reconcile_whenTheBrokerIsZerodha_readsTheFileAsAZerodhaWorkbook() {
        // When / Then — a Fyers CSV is not the workbook Zerodha's statement is
        assertThatThrownBy(() -> service.reconcile(UserMail.from(EMAIL), BrokerName.ZERODHA, Optional.of(HOLDER_ID), fyers()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("not an .xlsx workbook");
    }


    @Test
    void reconcile_whenTheHolderIsNotTheAccounts_refusesBeforeReadingTheStatement() {
        // Given
        when(accountHolders.resolve(EMAIL, Optional.of("another-login's-holder")))
                .thenThrow(new BadRequestException("No account holder of this account has that id"));

        // When / Then
        assertThatThrownBy(() -> service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, Optional.of("another-login's-holder"),
                fyers())).isInstanceOf(BadRequestException.class).hasMessageContaining("No account holder of this account");
    }

    @Test
    void reconcile_whenStatementIsinIsNotInForceOnStatementDate_keepsStatusAndSetsIsinNotice() {
        // Given — statement lists old ISIN INE000A01011 on 2026-11-01 when INE000A01029 is in force
        registered("INE000A01011", "ACME");
        when(instrumentAliasService.isinOn("ACME", STATEMENT_DATE)).thenReturn(Optional.of("INE000A01029"));
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.FYERS, HOLDER_ID))
                .thenReturn(List.of(lot("ACME", 10, 100)));

        // When
        HoldingsReconciliation answer = service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, Optional.of(HOLDER_ID),
                fyers(holding("ACME", "10.00", "100.00", "1,000.00", "INE000A01011")));

        // Then
        Line acme = answer.lines().getFirst();
        assertThat(acme.status()).isEqualTo(ReconciliationStatus.EQUAL);
        assertThat(acme.isinNotice()).isPresent();
        assertThat(acme.isinNotice().orElseThrow()).contains("INE000A01011", "2026-11-01", "INE000A01029");
        assertThat(acme.isinMismatch()).contains(new HoldingsReconciliation.IsinMismatch("INE000A01011", Optional.of("INE000A01029")));
    }

    @Test
    void reconcile_whenNoIsinIsInForceOnStatementDate_notesNoneInForce() {
        // Given
        registered("INE000A01011", "ACME");
        when(instrumentAliasService.isinOn("ACME", STATEMENT_DATE)).thenReturn(Optional.empty());
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(EMAIL, BrokerName.FYERS, HOLDER_ID))
                .thenReturn(List.of(lot("ACME", 10, 100)));

        // When
        HoldingsReconciliation answer = service.reconcile(UserMail.from(EMAIL), BrokerName.FYERS, Optional.of(HOLDER_ID),
                fyers(holding("ACME", "10.00", "100.00", "1,000.00", "INE000A01011")));

        // Then
        Line acme = answer.lines().getFirst();
        assertThat(acme.status()).isEqualTo(ReconciliationStatus.EQUAL);
        assertThat(acme.isinNotice()).isPresent();
        assertThat(acme.isinNotice().orElseThrow()).contains("INE000A01011", "2026-11-01", "no ISIN is in force");
        assertThat(acme.isinMismatch()).contains(new HoldingsReconciliation.IsinMismatch("INE000A01011", Optional.empty()));
    }
}
