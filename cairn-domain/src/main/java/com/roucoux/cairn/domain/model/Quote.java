package com.roucoux.cairn.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

public record Quote(
        UUID instrumentId,
        LocalDate asOf,
        BigDecimal price,
        String currency,
        PriceSource source,
        Instant fetchedAt,
        Instant firstFetchedAt) {

    public Quote {
        Objects.requireNonNull(instrumentId, "instrumentId");
        Objects.requireNonNull(asOf, "asOf");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(fetchedAt, "fetchedAt");
        Objects.requireNonNull(firstFetchedAt, "firstFetchedAt");
    }

    public Quote(
            UUID instrumentId,
            LocalDate asOf,
            BigDecimal price,
            String currency,
            PriceSource source,
            Instant fetchedAt) {
        this(instrumentId, asOf, price, currency, source, fetchedAt, fetchedAt);
    }

    public static Quote atPar(UUID instrumentId, String currency, LocalDate asOf, Instant fetchedAt) {
        return new Quote(instrumentId, asOf, BigDecimal.ONE, currency, PriceSource.MANUAL, fetchedAt);
    }
}
