package com.roucoux.cairn.domain.service;

import com.roucoux.cairn.domain.model.Money;
import com.roucoux.cairn.domain.model.Portfolio;
import com.roucoux.cairn.domain.model.Quote;
import com.roucoux.cairn.domain.port.out.LoadQuotesPort;
import com.roucoux.cairn.domain.port.out.SaveQuotePort;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

final class QuoteSavingFixtures {

    private QuoteSavingFixtures() {}

    static QuoteSavingService alreadyQuoted(SaveQuotePort saveQuote) {
        LoadQuotesPort loadQuotes = new LoadQuotesPort() {
            @Override
            public Map<UUID, List<Quote>> findLatestTwo(Set<UUID> instrumentIds) {
                return instrumentIds.stream().collect(Collectors.toMap(id -> id, id -> List.of(placeholder(id))));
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
                        Money.zeroEur(), Money.zeroEur(), Optional.empty(), List.of(), List.of(), List.of(), 0, 0, 0),
                event -> {},
                Clock.systemUTC());
        return new QuoteSavingService(saveQuote, loadQuotes, adjustments);
    }

    private static Quote placeholder(UUID instrumentId) {
        return new Quote(
                instrumentId,
                LocalDate.of(2026, 1, 1),
                java.math.BigDecimal.ONE,
                "EUR",
                com.roucoux.cairn.domain.model.PriceSource.YAHOO,
                java.time.Instant.EPOCH);
    }
}
