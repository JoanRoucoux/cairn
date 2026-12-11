package com.roucoux.cairn.domain.model.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record PortfolioAdjusted(Instant at, BigDecimal totalBefore, BigDecimal delta) implements DomainEvent {
    public PortfolioAdjusted {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(totalBefore, "totalBefore");
        Objects.requireNonNull(delta, "delta");
    }
}
