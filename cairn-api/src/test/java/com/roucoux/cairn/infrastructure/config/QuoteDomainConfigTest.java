package com.roucoux.cairn.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.Instrument;
import com.roucoux.cairn.domain.model.Money;
import com.roucoux.cairn.domain.model.Portfolio;
import com.roucoux.cairn.domain.model.PriceSource;
import com.roucoux.cairn.domain.model.Quote;
import com.roucoux.cairn.domain.model.event.DomainEvent;
import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;
import com.roucoux.cairn.domain.model.event.RefreshCompleted;
import com.roucoux.cairn.domain.model.event.RefreshTrigger;
import com.roucoux.cairn.domain.port.in.AnnounceQuotesUseCase;
import com.roucoux.cairn.domain.port.out.LoadInstrumentsPort;
import com.roucoux.cairn.domain.port.out.LoadQuotesPort;
import com.roucoux.cairn.domain.port.out.SaveQuotePort;
import com.roucoux.cairn.domain.service.PortfolioAdjustmentService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class QuoteDomainConfigTest {

    private static final Instrument LIVRET_A = new Instrument(
            UUID.randomUUID(), "Livret A", null, "EUR", AssetClass.CASH, PriceSource.MANUAL, null, "Regulated savings");

    private final QuoteDomainConfig config = new QuoteDomainConfig();

    @Test
    void wiresTheAnnouncementThroughSoAManualQuotePublishesItsPriceAndAManualRefresh() {
        List<DomainEvent> published = new ArrayList<>();
        List<Quote> saved = new ArrayList<>();
        LoadInstrumentsPort loadInstruments = new LoadInstrumentsPort() {
            @Override
            public List<Instrument> findAll() {
                return List.of(LIVRET_A);
            }

            @Override
            public Optional<Instrument> findById(UUID id) {
                return LIVRET_A.id().equals(id) ? Optional.of(LIVRET_A) : Optional.empty();
            }

            @Override
            public List<Instrument> findRefreshable(Set<AssetClass> assetClasses) {
                return List.of();
            }
        };
        SaveQuotePort saveQuote = new SaveQuotePort() {
            @Override
            public void upsert(Quote quote) {
                saved.add(quote);
            }

            @Override
            public void upsertAll(List<Quote> quotes) {
                saved.addAll(quotes);
            }
        };
        AnnounceQuotesUseCase announceQuotes = config.announceQuotes(published::add);
        LoadQuotesPort loadQuotes = Mockito.mock(LoadQuotesPort.class);
        PortfolioAdjustmentService adjustments = new PortfolioAdjustmentService(
                () -> new Portfolio(
                        Money.eur(new BigDecimal(1000 + saved.size() * 100)),
                        Money.zeroEur(),
                        Optional.empty(),
                        List.of(),
                        List.of(),
                        List.of(),
                        0,
                        0,
                        0),
                published::add,
                Clock.systemUTC());

        Quote quote = config.quoteRecordingService(
                        loadInstruments, config.quoteSavingService(saveQuote, loadQuotes, adjustments), announceQuotes)
                .record(LIVRET_A.id(), LocalDate.of(2026, 8, 20), new BigDecimal("57.48"));

        assertThat(saved).containsExactly(quote);
        assertThat(published).hasSize(2);
        assertThat(published.get(0)).isInstanceOf(PortfolioAdjusted.class);
        assertThat(published.get(1))
                .isEqualTo(new RefreshCompleted(Set.of(AssetClass.CASH), 1, 0, RefreshTrigger.MANUAL));
    }
}
