package com.thiru.wealthlens.portfolio.importing.service.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.portfolio.importing.dto.BrokerTradebook;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal.Reason;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.testsupport.RefusalFacts;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Dispatch and startup validation for the registered broker tradebook readers (W-540l1). */
class BrokerTradebookRegistryTest {

    @Test
    void read_whenBrokerIsZerodha_dispatchesToZerodhaReader() {
        assertDispatches(BrokerName.ZERODHA);
    }

    @Test
    void read_whenBrokerIsUpstox_dispatchesToUpstoxReader() {
        assertDispatches(BrokerName.UPSTOX);
    }

    @Test
    void read_whenBrokerIsFyers_dispatchesToFyersReader() {
        assertDispatches(BrokerName.FYERS);
    }

    @Test
    void construction_whenABrokerHasTwoReaders_failsFastNamingIt() {
        // Given
        List<BrokerTradebookReader> duplicated = new ArrayList<>(allBrokers());
        duplicated.add(new StubReader(BrokerName.UPSTOX, false));

        // When / Then
        assertThatThrownBy(() -> new BrokerTradebookRegistry(duplicated))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("UPSTOX");
    }

    @Test
    void construction_whenABrokerHasNoReader_failsFastNamingIt() {
        // Given — every broker but ZERODHA is served
        List<BrokerTradebookReader> incomplete = List.of(
                new StubReader(BrokerName.UPSTOX, false), new StubReader(BrokerName.FYERS, true));

        // When / Then
        assertThatThrownBy(() -> new BrokerTradebookRegistry(incomplete))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ZERODHA");
    }

    @Test
    void read_whenANonExchangeBrokerReceivesExchangeName_refusesItWithExactMessage() {
        // Given
        BrokerTradebookRegistry registry = realRegistry();

        // When / Then
        assertThatThrownBy(() -> registry.read(BrokerName.ZERODHA, Optional.of("NSE"), InputStream.nullInputStream(), false))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("exchangeName is for a Fyers file only; a ZERODHA file names each trade's exchange");
    }

    @Test
    void read_whenFyersExchangeNameIsMissing_refusesItNamingBothExchanges() {
        // Given
        BrokerTradebookRegistry registry = realRegistry();

        // When / Then
        assertThatThrownBy(() -> registry.read(BrokerName.FYERS, Optional.empty(), InputStream.nullInputStream(), false))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("exchangeName is required for a Fyers file, which names no exchange: NSE or BSE");
    }

    @Test
    void read_whenFyersExchangeNameIsNotSupported_refusesItNamingValueAndSet() {
        // Given
        BrokerTradebookRegistry registry = realRegistry();

        // When / Then
        assertThatThrownBy(() -> registry.read(BrokerName.FYERS, Optional.of("BMF"), InputStream.nullInputStream(), false))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("BMF")
                .hasMessageContaining("NSE")
                .hasMessageContaining("BSE");
    }

    private static void assertDispatches(BrokerName broker) {
        StubReader target = new StubReader(broker, broker == BrokerName.FYERS);
        List<BrokerTradebookReader> readers = new ArrayList<>();
        for (BrokerName candidate : BrokerName.values()) {
            readers.add(candidate == broker ? target : new StubReader(candidate, candidate == BrokerName.FYERS));
        }
        BrokerTradebookRegistry registry = new BrokerTradebookRegistry(readers);
        Optional<String> exchangeName = broker == BrokerName.FYERS ? Optional.of("BSE") : Optional.empty();

        BrokerTradebook result = registry.read(broker, exchangeName, InputStream.nullInputStream(), false);

        assertThat(result).isSameAs(target.result);
        assertThat(target.invoked).isTrue();
        assertThat(target.exchangeSeen).isEqualTo(exchangeName);
    }

    private static List<BrokerTradebookReader> allBrokers() {
        return List.of(new StubReader(BrokerName.ZERODHA, false), new StubReader(BrokerName.UPSTOX, false),
                new StubReader(BrokerName.FYERS, true));
    }

    private static BrokerTradebookRegistry realRegistry() {
        return new BrokerTradebookRegistry(List.of(
                new ZerodhaTradebookReader(), new UpstoxTradebookReader(), new FyersTradebookReader()));
    }

    private static final class StubReader implements BrokerTradebookReader {

        private final BrokerName broker;
        private final boolean requiresFileExchange;
        private final BrokerTradebook result = new BrokerTradebook(new ArrayList<>(), new ArrayList<>());
        private boolean invoked;
        private Optional<String> exchangeSeen = Optional.empty();

        private StubReader(BrokerName broker, boolean requiresFileExchange) {
            this.broker = broker;
            this.requiresFileExchange = requiresFileExchange;
        }

        @Override
        public BrokerName broker() {
            return broker;
        }

        @Override
        public boolean requiresFileExchange() {
            return requiresFileExchange;
        }

        @Override
        public BrokerTradebook read(InputStream in, Optional<String> exchangeName, boolean allowEmpty) {
            invoked = true;
            exchangeSeen = exchangeName;
            return result;
        }
    }

    @Test
    void read_whenTheExchangeDoesNotFitTheBroker_saysWhetherOneIsNeededOrNotTaken() {
        // Given
        BrokerTradebookRegistry registry = realRegistry();
        InputStream file = InputStream.nullInputStream();

        // When / Then
        assertThat(RefusalFacts.of(() -> registry.read(BrokerName.FYERS, Optional.empty(), file, false)))
                .extracting(facts -> ((FileRefusal) facts).reason()).isEqualTo(Reason.EXCHANGE_NEEDED);
        assertThat(RefusalFacts.of(() -> registry.read(BrokerName.FYERS, Optional.of("BMF"), file, false)))
                .extracting(facts -> ((FileRefusal) facts).reason()).isEqualTo(Reason.EXCHANGE_NEEDED);
        assertThat(RefusalFacts.of(() -> registry.read(BrokerName.ZERODHA, Optional.of("NSE"), file, false)))
                .extracting(facts -> ((FileRefusal) facts).reason()).isEqualTo(Reason.EXCHANGE_NOT_TAKEN);
    }
}
