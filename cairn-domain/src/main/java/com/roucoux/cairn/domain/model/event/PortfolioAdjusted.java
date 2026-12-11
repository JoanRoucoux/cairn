package com.roucoux.cairn.domain.model.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record PortfolioAdjusted(Instant at, BigDecimal delta) implements DomainEvent {
    public PortfolioAdjusted {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(delta, "delta");
    }
}
