package com.roucoux.cairn.domain.service;

import com.roucoux.cairn.domain.model.Quote;
import com.roucoux.cairn.domain.port.out.LoadQuotesPort;
import com.roucoux.cairn.domain.port.out.SaveQuotePort;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public class QuoteSavingService {

    private final SaveQuotePort saveQuote;
    private final LoadQuotesPort loadQuotes;
    private final PortfolioAdjustmentService adjustments;

    public QuoteSavingService(
            SaveQuotePort saveQuote, LoadQuotesPort loadQuotes, PortfolioAdjustmentService adjustments) {
        this.saveQuote = saveQuote;
        this.loadQuotes = loadQuotes;
        this.adjustments = adjustments;
    }

    public void upsert(Quote quote) {
        upsertAll(List.of(quote));
    }

    public void upsertAll(List<Quote> quotes) {
        if (quotes.isEmpty()) {
            return;
        }
        Set<UUID> ids = quotes.stream().map(Quote::instrumentId).collect(Collectors.toSet());
        Map<UUID, List<Quote>> latest = loadQuotes.findLatestTwo(ids);
        Set<UUID> unquoted = new HashSet<>();
        for (UUID id : ids) {
            List<Quote> existing = latest.get(id);
            if (existing == null || existing.isEmpty()) {
                unquoted.add(id);
            }
        }
        if (unquoted.isEmpty()) {
            saveQuote.upsertAll(quotes);
            return;
        }
        Map<Boolean, List<Quote>> split =
                quotes.stream().collect(Collectors.partitioningBy(quote -> unquoted.contains(quote.instrumentId())));
        List<Quote> first = split.get(true);
        List<Quote> rest = split.get(false);
        adjustments.measure(() -> saveQuote.upsertAll(first));
        if (!rest.isEmpty()) {
            saveQuote.upsertAll(rest);
        }
    }
}
