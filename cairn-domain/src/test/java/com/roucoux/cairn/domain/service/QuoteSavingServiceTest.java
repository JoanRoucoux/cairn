package com.roucoux.cairn.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.Money;
import com.roucoux.cairn.domain.model.Portfolio;
import com.roucoux.cairn.domain.model.PriceSource;
import com.roucoux.cairn.domain.model.Quote;
import com.roucoux.cairn.domain.model.event.DomainEvent;
import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;
import com.roucoux.cairn.domain.port.out.LoadQuotesPort;
import com.roucoux.cairn.domain.port.out.SaveQuotePort;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class QuoteSavingServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-10T10:00:00Z");
    private static final UUID NORTHWIND = UUID.randomUUID();
    private static final UUID CONTOSO = UUID.randomUUID();
    private static final BigDecimal QUANTITY = new BigDecimal("10");

    private final Map<UUID, BigDecimal> prices = new HashMap<>();
    private final Map<UUID, List<Quote>> stored = new HashMap<>();
    private final List<DomainEvent> published = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();
    private int portfolioReads;

    private final SaveQuotePort saveQuote = new SaveQuotePort() {
        @Override
        public void upsert(Quote quote) {
            upsertAll(List.of(quote));
        }

        @Override
        public void upsertAll(List<Quote> quotes) {
            quotes.forEach(quote -> {
                stored.computeIfAbsent(quote.instrumentId(), id -> new ArrayList<>())
                        .add(quote);
                prices.put(quote.instrumentId(), quote.price());
                calls.add("save:" + quote.instrumentId());
            });
        }
    };

    private final LoadQuotesPort loadQuotes = new LoadQuotesPort() {
        @Override
        public Map<UUID, List<Quote>> findLatestTwo(Set<UUID> instrumentIds) {
            Map<UUID, List<Quote>> found = new HashMap<>();
            instrumentIds.forEach(id -> {
                if (stored.containsKey(id)) {
                    found.put(id, stored.get(id));
                }
            });
            return found;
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

    private final PortfolioAdjustmentService adjustments = new PortfolioAdjustmentService(
            () -> {
                portfolioReads++;
                BigDecimal total = new BigDecimal("1000");
                for (BigDecimal price : prices.values()) {
                    total = total.add(price.multiply(QUANTITY));
                }
                return new Portfolio(
                        Money.eur(total), Money.zeroEur(), Optional.empty(), List.of(), List.of(), List.of(), 0, 0, 0);
            },
            published::add,
            Clock.fixed(NOW, ZoneOffset.UTC));

    private final QuoteSavingService service = new QuoteSavingService(saveQuote, loadQuotes, adjustments);

    @Test
    void aFirstQuoteIsSavedAsAnAdjustment() {
        service.upsert(quote(NORTHWIND, "50", 1));

        assertThat(published)
                .singleElement()
                .isEqualTo(new PortfolioAdjusted(NOW, new BigDecimal("1000"), new BigDecimal("500")));
        assertThat(stored.get(NORTHWIND)).hasSize(1);
    }

    @Test
    void aQuoteOfAnAlreadyQuotedInstrumentIsNotAnAdjustment() {
        service.upsert(quote(NORTHWIND, "50", 1));
        published.clear();
        portfolioReads = 0;

        service.upsert(quote(NORTHWIND, "60", 2));

        assertThat(published).isEmpty();
        assertThat(portfolioReads).isZero();
        assertThat(stored.get(NORTHWIND)).hasSize(2);
    }

    @Test
    void aMixedBatchMeasuresOnlyTheFirstQuotes() {
        service.upsert(quote(NORTHWIND, "50", 1));
        published.clear();
        calls.clear();

        service.upsertAll(List.of(quote(NORTHWIND, "60", 2), quote(CONTOSO, "20", 2)));

        assertThat(published)
                .singleElement()
                .isEqualTo(new PortfolioAdjusted(NOW, new BigDecimal("1500"), new BigDecimal("200")));
        assertThat(calls).containsExactly("save:" + CONTOSO, "save:" + NORTHWIND);
    }

    @Test
    void aBackfilledHistoryOfANewInstrumentIsOneAdjustment() {
        List<Quote> history = IntStream.range(1, 31)
                .mapToObj(day -> quote(CONTOSO, "20", day))
                .toList();

        service.upsertAll(history);

        assertThat(published)
                .singleElement()
                .isEqualTo(new PortfolioAdjusted(NOW, new BigDecimal("1000"), new BigDecimal("200")));
        assertThat(stored.get(CONTOSO)).hasSize(30);
    }

    @Test
    void anEmptyInputCallsNothing() {
        service.upsertAll(List.of());

        assertThat(calls).isEmpty();
        assertThat(portfolioReads).isZero();
    }

    private static Quote quote(UUID instrumentId, String price, int day) {
        return new Quote(
                instrumentId, LocalDate.of(2026, 11, day), new BigDecimal(price), "EUR", PriceSource.YAHOO, NOW);
    }
}
