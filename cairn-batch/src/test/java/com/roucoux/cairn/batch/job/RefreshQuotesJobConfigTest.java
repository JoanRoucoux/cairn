package com.roucoux.cairn.batch.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.Instrument;
import com.roucoux.cairn.domain.model.PriceSource;
import com.roucoux.cairn.domain.model.Quote;
import com.roucoux.cairn.domain.model.RefreshReport;
import com.roucoux.cairn.domain.model.event.RefreshTrigger;
import com.roucoux.cairn.domain.port.in.RefreshQuotesUseCase;
import com.roucoux.cairn.domain.port.out.LoadInstrumentsPort;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.batch.infrastructure.item.ItemReader;

class RefreshQuotesJobConfigTest {

    private static final Instrument ETF = new Instrument(
            UUID.randomUUID(), "Amundi MSCI World", null, "EUR", AssetClass.ETF, PriceSource.YAHOO, "ETF.PA", null);

    private static final Quote QUOTE_ETF =
            new Quote(ETF.id(), LocalDate.now(), new BigDecimal("456.78"), "EUR", PriceSource.YAHOO, Instant.now());

    @Test
    void readsOnlyTheRefreshableInstrumentsOfTheRequestedAssetClasses() throws Exception {
        RecordingInstrumentsPort instruments = new RecordingInstrumentsPort();

        ItemReader<Instrument> reader = new RefreshQuotesJobConfig().instrumentReader(instruments, "ETF,CRYPTO");

        assertThat(reader.read()).isNotNull();
        assertThat(instruments.requestedClasses()).containsExactlyInAnyOrder(AssetClass.ETF, AssetClass.CRYPTO);
    }

    @Test
    void theProcessorDelegatesToTheUseCase() throws Exception {
        RecordingRefreshUseCase useCase = new RecordingRefreshUseCase();

        ItemProcessor<Instrument, Quote> processor = new RefreshQuotesJobConfig().refreshQuoteProcessor(useCase);
        processor.process(ETF);

        assertThat(useCase.calls()).containsExactly(ETF.id());
    }

    private static final class RecordingInstrumentsPort implements LoadInstrumentsPort {
        private final List<Set<AssetClass>> requestedClasses = new ArrayList<>();

        @Override
        public List<Instrument> findAll() {
            return List.of(ETF);
        }

        @Override
        public Optional<Instrument> findById(UUID id) {
            return Optional.of(ETF);
        }

        @Override
        public List<Instrument> findRefreshable(Set<AssetClass> assetClasses) {
            requestedClasses.add(assetClasses);
            return List.of(ETF);
        }

        Set<AssetClass> requestedClasses() {
            return requestedClasses.getFirst();
        }
    }

    private static final class RecordingRefreshUseCase implements RefreshQuotesUseCase {
        private final List<UUID> calls = new ArrayList<>();

        @Override
        public Quote refresh(Instrument instrument) {
            calls.add(instrument.id());
            return QUOTE_ETF;
        }

        @Override
        public RefreshReport refreshAll(Set<AssetClass> assetClasses, RefreshTrigger trigger) {
            return new RefreshReport(0, 0);
        }

        List<UUID> calls() {
            return calls;
        }
    }
}
