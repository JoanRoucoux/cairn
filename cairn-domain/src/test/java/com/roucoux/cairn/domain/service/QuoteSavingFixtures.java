package com.roucoux.cairn.domain.service;

import com.roucoux.cairn.domain.model.Money;
import com.roucoux.cairn.domain.model.Portfolio;
import com.roucoux.cairn.domain.model.PriceSource;
import com.roucoux.cairn.domain.model.Quote;
import com.roucoux.cairn.domain.model.event.DomainEvent;
import com.roucoux.cairn.domain.port.out.LoadQuotesPort;
import com.roucoux.cairn.domain.port.out.SaveQuotePort;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

final class QuoteSavingFixtures {

    private QuoteSavingFixtures() {}

    static QuoteSavingService alreadyQuoted(SaveQuotePort saveQuote) {
        return service(saveQuote, id -> List.of(placeholder(id)), event -> {});
    }

    static QuoteSavingService neverQuoted(SaveQuotePort saveQuote, Consumer<DomainEvent> publisher) {
        return service(saveQuote, id -> List.of(), publisher);
    }

    private static QuoteSavingService service(
            SaveQuotePort saveQuote, Function<UUID, List<Quote>> existing, Consumer<DomainEvent> publisher) {
        AtomicInteger saves = new AtomicInteger();
        SaveQuotePort counting = new SaveQuotePort() {
            @Override
            public void upsert(Quote quote) {
                saves.incrementAndGet();
                saveQuote.upsert(quote);
            }

            @Override
            public void upsertAll(List<Quote> quotes) {
                saves.incrementAndGet();
                saveQuote.upsertAll(quotes);
            }
        };
        LoadQuotesPort loadQuotes = new LoadQuotesPort() {
            @Override
            public Map<UUID, List<Quote>> findLatestTwo(Set<UUID> instrumentIds) {
                return instrumentIds.stream().collect(Collectors.toMap(id -> id, id -> existing.apply(id)));
            }

            @Override
            public List<Quote> findBetween(UUID instrumentId, LocalDate from, LocalDate to) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Map<UUID, List<Quote>> findBetweenForAll(Set<UUID> instrumentIds, LocalDate from, LocalDate to) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Map<UUID, Quote> findLatestOnOrBefore(Set<UUID> instrumentIds, LocalDate day) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Map<UUID, LocalDate> findFirstQuoteDates(Set<UUID> instrumentIds) {
                throw new UnsupportedOperationException();
            }
        };
        PortfolioAdjustmentService adjustments = new PortfolioAdjustmentService(
                () -> new Portfolio(
                        Money.eur(BigDecimal.valueOf(saves.get() * 100L)),
                        Money.zeroEur(),
                        Optional.empty(),
                        List.of(),
                        List.of(),
                        List.of(),
                        0,
                        0,
                        0),
                publisher::accept,
                Clock.systemUTC());
        return new QuoteSavingService(counting, loadQuotes, adjustments);
    }

    private static Quote placeholder(UUID instrumentId) {
        return new Quote(
                instrumentId, LocalDate.of(2026, 1, 1), BigDecimal.ONE, "EUR", PriceSource.YAHOO, Instant.EPOCH);
    }
}
