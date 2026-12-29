package com.thiru.wealthlens.portfolio.charges.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertMoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.FeeCalculationRefusal;
import com.thiru.wealthlens.portfolio.charges.dto.FeeCalculationRefusal.Reason;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.charges.dto.context.LotSlice;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AmountBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeCategory;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeRuleSource;
import com.thiru.wealthlens.portfolio.charges.dto.request.BrokerComparisonRequest;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeSimulationRequest;
import com.thiru.wealthlens.portfolio.charges.dto.response.BrokerComparison;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeBreakdownResponse;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeEngine;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeScheduleResolver;
import com.thiru.wealthlens.portfolio.charges.engine.InstrumentAttributes;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeLine;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.lang.reflect.Field;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * The dry run behind {@code POST /api/v1/me/charges/simulate}.
 *
 * <p>It exists so the engine can be exercised — from the API collection, from a UI asking "what
 * will this cost?" — without writing a charge to anybody's history. That is the property most worth
 * protecting here, so it is asserted structurally rather than described in a comment: the service
 * holds no repository and no recording service, which makes persistence impossible rather than
 * merely absent today.
 *
 * <p>The rest of the work is turning a JSON request into a {@link ChargeContext} the engine can
 * price. The one piece of judgement in that translation is the base amount: a cash trade's is
 * price × quantity, but a derivatives trade carries several and the caller must be able to state
 * them, because an option priced on notional rather than premium is wrong by orders of magnitude.
 */
@ExtendWith(MockitoExtension.class)
class ChargeSimulationServiceTest {

    private static final String CALLER = "caller@example.com";

    @Mock
    private ChargeScheduleResolver scheduleResolver;

    @Mock
    private InstrumentAttributes instrumentAttributes;

    @Mock
    private ChargeEngine chargeEngine;

    @Mock
    private AccountHolders accountHolders;

    private ChargeSimulationService chargeSimulationService;

    @BeforeEach
    void setUp() {
        chargeSimulationService = new ChargeSimulationService(scheduleResolver, instrumentAttributes, chargeEngine, accountHolders);
    }

    @Test
    void simulate_pricesTheRequestedTradeThroughTheEngine() {
        // Given
        when(chargeEngine.compute(any())).thenReturn(computation(
                line("BROKERAGE", 20.00), line("STT", 100.00)));

        // When
        ChargeBreakdownResponse response = chargeSimulationService.simulate(CALLER, sellRequest());

        // Then
        assertThat(response.getResolution()).isEqualTo(ChargeResolution.RESOLVED);
        assertThat(response.getScheduleCode()).isEqualTo("zerodha-equity-2025");
        assertThat(response.getLines()).extracting(ChargeLine::getCode).containsExactly("BROKERAGE", "STT");
        assertThat(response.getAmountByCode()).containsExactly(
                Map.entry("BROKERAGE", 20.00), Map.entry("STT", 100.00));
        assertMoney(120.00, response.getTotalCharges());
    }

    @Test
    void simulate_whenCalled_pricesAgainstTheCallersOwnCharges() {
        // Given
        when(chargeEngine.compute(any())).thenReturn(computation());

        // When
        chargeSimulationService.simulate(CALLER, sellRequest());

        // Then -- W-382a: the user is the token's, so a scoped charge reads only the caller's records
        assertThat(capturedContext().email()).isEqualTo(CALLER);
    }

    @Test
    void simulate_whenNoBaseAmountsGiven_derivesTurnoverFromPriceAndQuantity() {
        // Given
        when(chargeEngine.compute(any())).thenReturn(computation());

        // When
        chargeSimulationService.simulate(CALLER, sellRequest());

        // Then
        assertMoney(100_000.00, capturedContext().amount(AmountBasis.TURNOVER));
    }

    @Test
    void simulate_whenLotSizeIsGiven_multipliesItIntoTheDerivedTurnover() {
        // Given — a derivatives lot is priced per unit but traded whole
        when(chargeEngine.compute(any())).thenReturn(computation());
        ChargeSimulationRequest request = sellRequest();
        request.setPrice(50.0);
        request.setQuantity(2);
        request.setLotSize(75);

        // When
        chargeSimulationService.simulate(CALLER, request);

        // Then
        assertMoney(7_500.00, capturedContext().amount(AmountBasis.TURNOVER));
        assertThat(capturedContext().lotSize()).isEqualTo(75);
    }

    @Test
    void simulate_whenBaseAmountsAreGiven_usesThemUntouched() {
        // Given — an option is charged on premium, never on the notional it controls
        when(chargeEngine.compute(any())).thenReturn(computation());
        ChargeSimulationRequest request = sellRequest();
        request.setBaseAmounts(Map.of(AmountBasis.PREMIUM, 12_500.00, AmountBasis.NOTIONAL, 9_00_000.00));

        // When
        chargeSimulationService.simulate(CALLER, request);

        // Then — not overwritten by price × quantity, which would be neither of them
        ChargeContext context = capturedContext();
        assertMoney(12_500.00, context.amount(AmountBasis.PREMIUM));
        assertMoney(9_00_000.00, context.amount(AmountBasis.NOTIONAL));
        assertMoney(0.00, context.amount(AmountBasis.TURNOVER));
    }

    @Test
    void simulate_whenLotSizeIsUnset_defaultsToOne() {
        // Given — zero would multiply every notional-based charge down to nothing
        when(chargeEngine.compute(any())).thenReturn(computation());
        ChargeSimulationRequest request = sellRequest();
        request.setLotSize(0);

        // When
        chargeSimulationService.simulate(CALLER, request);

        // Then
        assertThat(capturedContext().lotSize()).isEqualTo(1);
        assertMoney(100_000.00, capturedContext().amount(AmountBasis.TURNOVER));
    }

    @Test
    void simulate_whenAttributesAreAbsent_passesAnEmptyMapRatherThanNull() {
        // Given — every eligibility predicate reads attributes; null there is a crash, not a default
        when(chargeEngine.compute(any())).thenReturn(computation());

        // When
        chargeSimulationService.simulate(CALLER, sellRequest());

        // Then
        assertThat(capturedContext().attributes()).isNotNull().isEmpty();
        assertThat(capturedContext().lots()).isNotNull().isEmpty();
    }

    // ------------------------------------------------------- FIFO lots (AC-6 through the API)

    @Test
    void simulate_whenLotsAreSupplied_passesThemToTheEngine() {
        // Given — a charge conditioned on holding period is answered per lot, and the engine can
        // only do that if the caller can say which lots the disposal consumed. Without them a
        // perLot rule evaluates zero times and exit load silently prices at nothing.
        when(chargeEngine.compute(any())).thenReturn(computation());
        ChargeSimulationRequest request = sellRequest();
        request.setPrice(100.0);
        request.setQuantity(1000);
        request.setLots(List.of(
                new LotSlice(600, LocalDate.of(2024, 2, 1), 100, null, null),
                new LotSlice(400, LocalDate.of(2025, 3, 1), 100, null, null)));

        // When
        chargeSimulationService.simulate(CALLER, request);

        // Then
        assertThat(capturedContext().lots()).hasSize(2);
        assertThat(capturedContext().lots().getFirst().holdingDays(request.getTransactionDate()))
                .isEqualTo(487);
    }

    @Test
    void simulate_whenLotQuantitiesDoNotSumToTheTrade_isRejected() {
        // Given — 1,000 units disposed of but only 900 accounted for. Priced as given, the shortfall
        // is charged nothing and the answer looks like a smaller exit load rather than a bad
        // request, which is the failure this endpoint exists to avoid producing confidently.
        ChargeSimulationRequest request = sellRequest();
        request.setQuantity(1000);
        request.setLots(List.of(
                new LotSlice(500, LocalDate.of(2024, 2, 1), 100, null, null),
                new LotSlice(400, LocalDate.of(2025, 3, 1), 100, null, null)));

        // When / Then
        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("900")
                .hasMessageContaining("1000");
    }

    @Test
    void simulate_whenLotQuantitiesSumToExactlyTheTolerance_isAccepted() {
        // Given — the boundary itself. Mutual fund units are quoted to four decimals, so a holding
        // reassembled from its parts can miss by exactly one unit of that precision; rejecting it
        // would make the endpoint unusable for the very asset class exit load belongs to.
        when(chargeEngine.compute(any())).thenReturn(computation());
        ChargeSimulationRequest request = sellRequest();
        request.setQuantity(100);
        request.setLots(List.of(
                new LotSlice(50.0, LocalDate.of(2025, 1, 1), 100, null, null),
                new LotSlice(50.0001, LocalDate.of(2025, 2, 1), 100, null, null)));

        // When / Then — inclusive, and asserted as such because it is a boundary a card's author
        // will sit on rather than near
        assertThat(chargeSimulationService.simulate(CALLER, request)).isNotNull();
    }

    @Test
    void simulate_whenLotQuantitiesMissByMoreThanTheTolerance_isRejected() {
        // Given — twice the tolerance is a real discrepancy, not rounding
        ChargeSimulationRequest request = sellRequest();
        request.setQuantity(100);
        request.setLots(List.of(
                new LotSlice(50.0, LocalDate.of(2025, 1, 1), 100, null, null),
                new LotSlice(50.0002, LocalDate.of(2025, 2, 1), 100, null, null)));

        // When / Then
        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("100.0002");
    }

    @Test
    void simulate_whenALotIsNull_isRejected() {
        // Given — a JSON array with a hole in it deserialises to exactly this
        ChargeSimulationRequest request = sellRequest();
        request.setLots(Collections.singletonList(null));

        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("must not be null");
    }

    @Test
    void simulate_whenALotHasNoQuantity_isRejected() {
        // Given — a zero-unit lot contributes nothing to the sum check either, so without this the
        // request is rejected for a reason that does not name the actual mistake
        ChargeSimulationRequest request = sellRequest();
        request.setLots(List.of(new LotSlice(0, LocalDate.of(2025, 1, 1), 100, null, null)));

        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("quantity greater than zero");
    }

    @Test
    void simulate_whenEarlierSalesTookMoreThanTheLotHeld_isRejected() {
        // Given
        ChargeSimulationRequest request = sellRequest();
        request.setLots(List.of(new LotSlice(100, LocalDate.of(2025, 1, 1), 100, 120.0, 30.0)));

        // When / Then
        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("unitsAllotted must cover");
    }

    @Test
    void simulate_whenALotsUnitsSoldBeforeIsNegative_isRejected() {
        // Given
        ChargeSimulationRequest request = sellRequest();
        request.setLots(List.of(new LotSlice(100, LocalDate.of(2025, 1, 1), 100, 100.0, -1.0)));

        // When / Then
        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("unitsSoldBefore must not be negative");
    }

    @Test
    void simulate_whenALotPriceIsZero_isAccepted() {
        // Given — the same boundary the trade itself has. Bonus units are allotted free, so a lot
        // acquired at nothing is real input rather than a missing field; it simply contributes no
        // turnover of its own. Mutation testing asked for this one: >= 0 mutated to > 0 and every
        // other test still passed.
        when(chargeEngine.compute(any())).thenReturn(computation());
        ChargeSimulationRequest request = sellRequest();
        request.setLots(List.of(new LotSlice(100, LocalDate.of(2025, 1, 1), 0, null, null)));

        // When / Then
        assertThat(chargeSimulationService.simulate(CALLER, request)).isNotNull();
        assertThat(capturedContext().lots()).hasSize(1);
    }

    @Test
    void simulate_whenALotPriceIsNegative_isRejected() {
        // Given — the lot's own price sets its turnover, so a negative one produces a negative
        // charge: money back on a redemption
        ChargeSimulationRequest request = sellRequest();
        request.setLots(List.of(new LotSlice(100, LocalDate.of(2025, 1, 1), -1, null, null)));

        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("price must not be negative");
    }

    @Test
    void simulate_whenALotWasAcquiredAfterTheTrade_isRejected() {
        // Given — a negative holding period. A band of [0, 365) does not cover it, so the charge
        // quietly disappears instead of the impossible input being reported.
        ChargeSimulationRequest request = sellRequest();
        request.setLots(List.of(new LotSlice(100, request.getTransactionDate().plusDays(1), 100, null, null)));

        // When / Then
        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("acquired");
    }

    @Test
    void simulate_whenALotHasNoAcquisitionDate_isRejected() {
        // Given — the one field the whole per-lot mechanism reads
        ChargeSimulationRequest request = sellRequest();
        request.setLots(List.of(new LotSlice(100, null, 100, null, null)));

        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("acquisitionDate");
    }

    @Test
    void simulate_whenTheLotsDoNotAddUpAndTheQuantitiesAreFractional_saysSoInTheCallersUnits() {
        // Given — fund units are fractional, and a message that rounded them to whole numbers would
        // report "100 units against 100" for a genuine shortfall
        ChargeSimulationRequest request = sellRequest();
        request.setQuantity(100.5);
        request.setLots(List.of(new LotSlice(99.25, LocalDate.of(2025, 1, 1), 100, null, null)));

        // When / Then
        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("99.25")
                .hasMessageContaining("100.5");
    }

    @Test
    void simulate_whenTheRequestIsNull_isRejected() {
        // Given / When / Then — the guard existed and nothing exercised it; the branch gate found
        // that when the lot checks were added beside it
        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("must be supplied");
    }

    @Test
    void simulate_whenNoLotsAreSupplied_stillPrices() {
        // Given — lots are optional. A purchase consumes none, and most charges do not read them.
        when(chargeEngine.compute(any())).thenReturn(computation(line("STT", 100.00)));

        // When
        ChargeBreakdownResponse response = chargeSimulationService.simulate(CALLER, sellRequest());

        // Then
        assertMoney(100.00, response.getTotalCharges());
        assertThat(capturedContext().lots()).isEmpty();
    }

    @Test
    void simulate_whenBrokerIsMissing_isRejectedNamingTheField() {
        // Given
        ChargeSimulationRequest request = sellRequest();
        request.setBrokerName(null);

        // When / Then
        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("brokerName");
    }

    @Test
    void simulate_whenAssetTypeIsMissing_isRejectedNamingTheField() {
        ChargeSimulationRequest request = sellRequest();
        request.setAssetType(null);

        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("assetType");
    }

    @Test
    void simulate_whenEventIsMissing_isRejectedNamingTheField() {
        ChargeSimulationRequest request = sellRequest();
        request.setEvent(null);

        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("event");
    }

    @Test
    void simulate_whenTransactionDateIsMissing_isRejectedNamingTheField() {
        // Given — the date picks the rate card, so a default of today would silently price a
        // backfilled trade against the wrong one
        ChargeSimulationRequest request = sellRequest();
        request.setTransactionDate(null);

        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("transactionDate");
    }

    @Test
    void simulate_whenQuantityIsNotPositive_isRejected() {
        ChargeSimulationRequest request = sellRequest();
        request.setQuantity(0);

        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("quantity");
    }

    @Test
    void simulate_whenPriceIsNegative_isRejected() {
        ChargeSimulationRequest request = sellRequest();
        request.setPrice(-1.0);

        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("price");
    }

    @Test
    void simulate_whenPriceIsZero_isAccepted() {
        // Given — bonus shares and split allotments are issued free and still attract charges, so
        // zero is a real price rather than missing input. Mutation testing found this: the boundary
        // was stated in a comment and asserted nowhere, and >= 0 mutated to > 0 with every test
        // still passing.
        when(chargeEngine.compute(any())).thenReturn(computation(line("DP", 13.50)));
        ChargeSimulationRequest request = sellRequest();
        request.setPrice(0.0);

        // When
        ChargeBreakdownResponse response = chargeSimulationService.simulate(CALLER, request);

        // Then
        assertMoney(13.50, response.getTotalCharges());
        assertMoney(0.00, capturedContext().amount(AmountBasis.TURNOVER));
    }

    @Test
    void simulate_whenPriceIsMissing_isRejectedNamingTheField() {
        // Given — W-365: a primitive price read an absent one as 0, a turnover of nothing
        ChargeSimulationRequest request = sellRequest();
        request.setPrice(null);

        // When / Then
        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("price is required");
    }

    @Test
    void simulate_whenASellNamesNoStock_isRejectedNamingTheField() {
        // Given — W-365: with no stock code no instrument is found, so a fund's exit load would be silently absent
        ChargeSimulationRequest request = sellRequest();
        request.setAssetType(AssetType.MUTUAL_FUND);
        request.setStockCode(" ");

        // When / Then
        assertThatThrownBy(() -> chargeSimulationService.simulate(CALLER, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("stockCode");
    }

    @Test
    void simulate_whenAShareIsNotNamed_isPricedWithNoStock() {
        // Given -- W-771: a share has no charge of its own
        when(chargeEngine.compute(any())).thenReturn(computation(line("STT", 100.00)));
        ChargeSimulationRequest request = sellRequest();
        request.setStockCode(" ");

        // When
        ChargeBreakdownResponse response = chargeSimulationService.simulate(CALLER, request);

        // Then -- a blank name is none, and a trade nobody made carries no charge typed for it
        assertMoney(100.00, response.getTotalCharges());
        assertThat(capturedContext().stockCode()).isNull();
        assertThat(response.getEnteredCharges()).isEmpty();
    }

    @Test
    void compareBrokers_whenBuying_answersEachBrokerOnceWithThePriceThatCoversBothTrades() {
        // Given -- 100 units at 1,000: buying costs 100, selling 115.93, so 215.93 over 100 units is 2.1593 on the price
        when(chargeEngine.compute(any())).thenAnswer(call -> {
            ChargeContext context = call.getArgument(0);
            return computation(line("STT", context.event() == ChargeEvent.BUY ? 100.00 : 115.93));
        });

        // When
        List<BrokerComparison> compared = chargeSimulationService.compareBrokers(CALLER,
                new BrokerComparisonRequest(List.of(BrokerName.UPSTOX, BrokerName.ZERODHA, BrokerName.UPSTOX), unplaced(ChargeEvent.BUY)));

        // Then
        assertThat(compared).extracting(BrokerComparison::brokerName).containsExactly(BrokerName.UPSTOX, BrokerName.ZERODHA);
        assertMoney(100.00, compared.getFirst().charges().getTotalCharges());
        assertMoney(115.93, compared.getFirst().sellingCharges().orElseThrow());
        assertThat(compared.getFirst().breakEvenPrice().orElseThrow()).isCloseTo(1_002.1593, within(0.00001));
    }

    @Test
    void compareBrokers_whenBuyingAFund_sellsItAsOneLotBoughtThatDay() {
        // Given -- an exit load is charged per lot by how long it was held, so a sale with no lot would leave it out
        when(chargeEngine.compute(any())).thenReturn(computation(line("EXIT_LOAD", 1.00)));
        ChargeSimulationRequest fund = unplaced(ChargeEvent.BUY);
        fund.setAssetType(AssetType.MUTUAL_FUND);

        // When
        chargeSimulationService.compareBrokers(CALLER,
                new BrokerComparisonRequest(List.of(BrokerName.ZERODHA), fund));

        // Then
        ArgumentCaptor<ChargeContext> priced = ArgumentCaptor.forClass(ChargeContext.class);
        Mockito.verify(chargeEngine, Mockito.times(3)).compute(priced.capture());
        ChargeContext sale = priced.getAllValues().getLast();
        assertThat(sale.event()).isEqualTo(ChargeEvent.SELL);
        assertMoney(1000.02, sale.price());
        assertMoney(1000.00, sale.lots().getFirst().price());
        assertThat(sale.lots()).extracting(LotSlice::quantity, LotSlice::acquisitionDate)
                .containsExactly(tuple(100.0, LocalDate.of(2025, 6, 2)));
    }

    @Test
    void compareBrokers_whenTheSaleCannotBeRepriced_leavesThePriceOut() {
        // Given — a stated premium has no conversion to a new turnover
        ChargeSimulationRequest trade = unplaced(ChargeEvent.BUY);
        trade.setBaseAmounts(Map.of(AmountBasis.PREMIUM, 500.0));
        when(chargeEngine.compute(any())).thenReturn(computation(line("STT", 1.0)));

        // When
        BrokerComparison quote = chargeSimulationService.compareBrokers(CALLER,
                new BrokerComparisonRequest(List.of(BrokerName.ZERODHA), trade)).getFirst();

        // Then
        assertMoney(1.0, quote.sellingCharges().orElseThrow());
        assertThat(quote.breakEvenPrice()).isEmpty();
    }

    @Test
    void compareBrokers_whenTheCoveringSaleIsUnpriced_withholdsTheEstimate() {
        // Given — the higher price has no matching slab
        when(chargeEngine.compute(any())).thenAnswer(call -> {
            ChargeContext context = call.getArgument(0);
            return context.price() > 1000 ? ChargeComputation.empty(ChargeResolution.RULE_NOT_PRICED)
                    : computation(line("STT", 1.00));
        });

        // When
        BrokerComparison quote = chargeSimulationService.compareBrokers(CALLER,
                new BrokerComparisonRequest(List.of(BrokerName.ZERODHA), unplaced(ChargeEvent.BUY))).getFirst();

        // Then
        assertMoney(1.00, quote.sellingCharges().orElseThrow());
        assertThat(quote.breakEvenPrice()).isEmpty();
    }

    @Test
    void compareBrokers_whenSelling_hasNoBreakEvenPrice() {
        // Given
        when(chargeEngine.compute(any())).thenReturn(computation(line("STT", 100.00)));

        // When
        List<BrokerComparison> compared = chargeSimulationService.compareBrokers(CALLER,
                new BrokerComparisonRequest(List.of(BrokerName.ZERODHA), unplaced(ChargeEvent.SELL)));

        // Then
        assertThat(compared.getFirst().sellingCharges()).isEmpty();
        assertThat(compared.getFirst().breakEvenPrice()).isEmpty();
    }

    @Test
    void compareBrokers_whenSellingLotsWhosePricesAreGiven_answersThePriceWithNoLoss() {
        // Given -- 60 units bought at 900 and 40 at 950 cost 92,000; buying is charged 0.1%, 54 + 38 = 92; the sale 115.93 at any price:
        // 92,207.93 over 100 units is 922.0793
        when(chargeEngine.compute(any())).thenAnswer(call -> {
            ChargeContext context = call.getArgument(0);
            return computation(line("STT", context.event() == ChargeEvent.BUY ? context.amount(AmountBasis.TURNOVER) / 1000 : 115.93));
        });
        ChargeSimulationRequest sale = unplaced(ChargeEvent.SELL);
        sale.setAccountHolderId("own-id");
        List<LotSlice> lots = List.of(new LotSlice(60, LocalDate.of(2024, 6, 3), 900, null, null),
                new LotSlice(40, LocalDate.of(2025, 1, 6), 950, null, null));
        sale.setLots(lots);

        // When
        BrokerComparison quote = chargeSimulationService.compareBrokers(CALLER,
                new BrokerComparisonRequest(List.of(BrokerName.ZERODHA), sale)).getFirst();

        // Then
        assertThat(quote.sellingCharges()).isEmpty();
        assertMoney(92.00, quote.buyingCharges().orElseThrow());
        assertThat(quote.breakEvenPrice().orElseThrow()).isCloseTo(922.0793, within(0.00001));
        ArgumentCaptor<ChargeContext> priced = ArgumentCaptor.forClass(ChargeContext.class);
        Mockito.verify(chargeEngine, Mockito.atLeast(4)).compute(priced.capture());
        assertThat(priced.getAllValues()).filteredOn(context -> context.event() == ChargeEvent.BUY)
                .extracting(ChargeContext::transactionDate, ChargeContext::quantity, ChargeContext::accountHolderId)
                .containsExactly(tuple(LocalDate.of(2024, 6, 3), 60.0, null), tuple(LocalDate.of(2025, 1, 6), 40.0, null));
        ChargeContext covering = priced.getAllValues().getLast();
        assertThat(covering.price()).isCloseTo(922.0793, within(0.00001));
        assertThat(covering.lots()).isEqualTo(lots);
        assertThat(covering.accountHolderId()).isEqualTo("own-id");
    }

    @Test
    void compareBrokers_whenTheSalePriceIsWellAboveTheCost_answersTheLowestPriceWithNoLoss() {
        // Given -- 100 units bought at 900 with no charge; a sale is charged 0.1% of what it fetches. 90,000 / 0.999 / 100 = 900.9009009,
        // so 900.9010. The charge at the 1,000 typed, 100, would give 901
        when(chargeEngine.compute(any())).thenAnswer(call -> {
            ChargeContext context = call.getArgument(0);
            return computation(line("STT", context.event() == ChargeEvent.BUY ? 0 : context.amount(AmountBasis.TURNOVER) / 1000));
        });
        ChargeSimulationRequest sale = unplaced(ChargeEvent.SELL);
        sale.setLots(List.of(new LotSlice(100, LocalDate.of(2024, 6, 3), 900, null, null)));

        // When
        BrokerComparison quote = chargeSimulationService.compareBrokers(CALLER,
                new BrokerComparisonRequest(List.of(BrokerName.ZERODHA), sale)).getFirst();

        // Then
        assertThat(quote.breakEvenPrice().orElseThrow()).isCloseTo(900.9010, within(0.00001));
    }

    @Test
    void compareBrokers_whenTheLotSoldWasAllottedFree_chargesNoPurchase() {
        // Given -- a bonus cost nothing, so only the sale's 115.93 is to be covered: 1.1593 for each of 100 units
        when(chargeEngine.compute(any())).thenReturn(computation(line("STT", 115.93)));
        ChargeSimulationRequest sale = unplaced(ChargeEvent.SELL);
        sale.setLots(List.of(new LotSlice(100, LocalDate.of(2024, 6, 3), 0, null, null)));

        // When
        BrokerComparison quote = chargeSimulationService.compareBrokers(CALLER,
                new BrokerComparisonRequest(List.of(BrokerName.ZERODHA), sale)).getFirst();

        // Then
        assertMoney(0.00, quote.buyingCharges().orElseThrow());
        assertThat(quote.breakEvenPrice().orElseThrow()).isCloseTo(1.1593, within(0.00001));
    }

    @Test
    void compareBrokers_whenALotsDayHasNoRates_answersNeitherFigure() {
        // Given
        when(chargeEngine.compute(any())).thenAnswer(call -> {
            ChargeContext context = call.getArgument(0);
            return context.event() == ChargeEvent.BUY ? ChargeComputation.empty(ChargeResolution.NO_SCHEDULE)
                    : computation(line("STT", 115.93));
        });
        ChargeSimulationRequest sale = unplaced(ChargeEvent.SELL);
        sale.setLots(List.of(new LotSlice(100, LocalDate.of(2001, 1, 1), 900, null, null)));

        // When
        BrokerComparison quote = chargeSimulationService.compareBrokers(CALLER,
                new BrokerComparisonRequest(List.of(BrokerName.ZERODHA), sale)).getFirst();

        // Then
        assertThat(quote.buyingCharges()).isEmpty();
        assertThat(quote.breakEvenPrice()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = ChargeEvent.class, names = {"BUY", "SELL"})
    void compareBrokers_whenOneSideHasNoRateCard_hasNoBreakEvenPrice(ChargeEvent unpriced) {
        // Given -- a nil nobody stands behind is not a free trade
        when(chargeEngine.compute(any())).thenAnswer(call -> {
            ChargeContext context = call.getArgument(0);
            return context.event() == unpriced
                    ? new ChargeComputation(null, null, null, null, null, ChargeResolution.NO_SCHEDULE, List.of(), 0)
                    : computation(line("STT", 100.00));
        });

        // When
        List<BrokerComparison> compared = chargeSimulationService.compareBrokers(CALLER,
                new BrokerComparisonRequest(List.of(BrokerName.ZERODHA), unplaced(ChargeEvent.BUY)));

        // Then
        assertThat(compared.getFirst().sellingCharges()).isEmpty();
        assertThat(compared.getFirst().breakEvenPrice()).isEmpty();
    }

    @Test
    void compareBrokers_whenTheTradeNamesABrokerToo_isRejected() {
        // Given
        BrokerComparisonRequest request = new BrokerComparisonRequest(List.of(BrokerName.UPSTOX), sellRequest());

        // When / Then
        assertThatThrownBy(() -> chargeSimulationService.compareBrokers(CALLER, request))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("brokerNames");
    }

    @Test
    void simulate_whenAnAccountEventNamesNoStock_isPriced() {
        // Given — an annual maintenance cycle concerns the account, not a scrip
        when(chargeEngine.compute(any())).thenReturn(computation(line("AMC", 300.00)));
        ChargeSimulationRequest request = sellRequest();
        request.setEvent(ChargeEvent.AMC_CYCLE);
        request.setStockCode(null);

        // When
        ChargeBreakdownResponse response = chargeSimulationService.simulate(CALLER, request);

        // Then
        assertMoney(300.00, response.getTotalCharges());
    }

    @Test
    void simulate_cannotPersist_becauseItHoldsNothingThatCould() {
        // Given / When — the structural guarantee behind "persists nothing"
        List<Class<?>> dependencies = Arrays.stream(ChargeSimulationService.class.getDeclaredFields())
                .filter(field -> !field.isSynthetic())
                .<Class<?>>map(Field::getType)
                .toList();

        // Then
        assertThat(dependencies)
                .as("a dry run must not be able to write; it holds the engine and nothing else")
                .doesNotContain(UserChargeRepository.class, UserChargeService.class)
                .allSatisfy(type -> assertThat(type.getPackageName()).doesNotContain(".repository"));
    }

    // ---------------------------------------------------------------- fixtures

    private ChargeContext capturedContext() {
        ArgumentCaptor<ChargeContext> captor = ArgumentCaptor.forClass(ChargeContext.class);
        Mockito.verify(chargeEngine).compute(captor.capture());
        return captor.getValue();
    }

    /** The trade with no broker chosen yet. */
    private static ChargeSimulationRequest unplaced(ChargeEvent event) {
        ChargeSimulationRequest request = sellRequest();
        request.setBrokerName(null);
        request.setEvent(event);
        return request;
    }

    private static ChargeSimulationRequest sellRequest() {
        ChargeSimulationRequest request = new ChargeSimulationRequest();
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAssetType(AssetType.EQUITY);
        request.setSegment(TradeSegment.DELIVERY);
        request.setExchange("NSE");
        request.setEvent(ChargeEvent.SELL);
        request.setTransactionDate(LocalDate.of(2025, 6, 2));
        request.setStockCode("INFY");
        request.setPrice(1000.0);
        request.setQuantity(100);
        return request;
    }

    private static ChargeComputation computation(ChargeLine... lines) {
        double total = Arrays.stream(lines).mapToDouble(ChargeLine::getAmount).sum();
        return new ChargeComputation("sched-1", "zerodha-equity-2025", null, null, null,
                ChargeResolution.RESOLVED, List.of(lines), total);
    }

    private static ChargeLine line(String code, double amount) {
        return new ChargeLine(code, code, ChargeCategory.BROKERAGE, ChargeBasis.FLAT,
                ChargeRuleSource.SCHEDULE, null, 0.0, amount, true);
    }


    @Test
    void simulate_whenAFieldIsMissingOrWrong_givesTheReasonAndTheField() {
        // When / Then
        assertThat(refused(trade -> trade.setBrokerName(null))).isEqualTo(refusal(Reason.MISSING, "brokerName"));
        assertThat(refused(trade -> trade.setAssetType(null))).isEqualTo(refusal(Reason.MISSING, "assetType"));
        assertThat(refused(trade -> trade.setEvent(null))).isEqualTo(refusal(Reason.MISSING, "event"));
        assertThat(refused(trade -> trade.setTransactionDate(null))).isEqualTo(refusal(Reason.MISSING, "transactionDate"));
        assertThat(refused(trade -> trade.setQuantity(0))).isEqualTo(refusal(Reason.NOT_ABOVE_NIL, "quantity"));
        assertThat(refused(trade -> trade.setPrice(null))).isEqualTo(refusal(Reason.MISSING, "price"));
        assertThat(refused(trade -> trade.setPrice(-1.0))).isEqualTo(refusal(Reason.BELOW_NIL, "price"));
        assertThat(refused(trade -> {
            trade.setAssetType(AssetType.MUTUAL_FUND);
            trade.setStockCode(null);
        })).isEqualTo(refusal(Reason.MISSING, "stockCode"));
        assertThat(RefusalFacts.of(() -> chargeSimulationService.compareBrokers(CALLER,
                new BrokerComparisonRequest(List.of(BrokerName.UPSTOX), sellRequest())))).isEqualTo(refusal(Reason.NOT_EXPECTED, "brokerName"));
    }

    @Test
    void simulate_whenAPurchaseOfTheSaleIsWrong_givesItsPlaceToo() {
        // Given
        LocalDate bought = LocalDate.of(2025, 1, 1);

        // When / Then — the first purchase of 60 is sound, the second is not
        assertThat(secondLot(null)).isEqualTo(ofSecond(Reason.MISSING, "lots"));
        assertThat(secondLot(new LotSlice(40, null, 100, null, null))).isEqualTo(ofSecond(Reason.MISSING, "acquisitionDate"));
        assertThat(secondLot(new LotSlice(40, LocalDate.of(2025, 6, 3), 100, null, null))).isEqualTo(ofSecond(Reason.BOUGHT_AFTER_THE_SALE, "acquisitionDate"));
        assertThat(secondLot(new LotSlice(0, bought, 100, null, null))).isEqualTo(ofSecond(Reason.NOT_ABOVE_NIL, "quantity"));
        assertThat(secondLot(new LotSlice(40, bought, -1, null, null))).isEqualTo(ofSecond(Reason.BELOW_NIL, "price"));
        assertThat(secondLot(new LotSlice(40, bought, 100, 50.0, -1.0))).isEqualTo(ofSecond(Reason.BELOW_NIL, "unitsSoldBefore"));
        assertThat(secondLot(new LotSlice(40, bought, 100, 50.0, 20.0))).isEqualTo(ofSecond(Reason.MORE_SOLD_THAN_ALLOTTED, "unitsAllotted"));
        assertThat(secondLot(new LotSlice(30, bought, 100, null, null))).isEqualTo(refusal(Reason.LOTS_DO_NOT_ADD_UP, "lots"));
    }

    private Object secondLot(LotSlice second) {
        return refused(trade -> trade.setLots(Arrays.asList(new LotSlice(60, LocalDate.of(2025, 1, 1), 100, null, null), second)));
    }

    private Object refused(Consumer<ChargeSimulationRequest> mistake) {
        ChargeSimulationRequest request = sellRequest();
        mistake.accept(request);
        return RefusalFacts.of(() -> chargeSimulationService.simulate(CALLER, request));
    }

    private static FeeCalculationRefusal refusal(Reason reason, String field) {
        return new FeeCalculationRefusal(reason, field, Optional.empty());
    }

    private static FeeCalculationRefusal ofSecond(Reason reason, String field) {
        return new FeeCalculationRefusal(reason, field, Optional.of(1));
    }
}
