package com.roucoux.cairn.domain.model.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public record ValuationRecorded(Instant at, BigDecimal total, BigDecimal dayChange, Optional<BigDecimal> dayChangeRatio)
        implements DomainEvent {
    public ValuationRecorded {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(total, "total");
        Objects.requireNonNull(dayChange, "dayChange");
        Objects.requireNonNull(dayChangeRatio, "dayChangeRatio");
    }
}
