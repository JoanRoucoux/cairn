package com.roucoux.cairn.domain.model.event;

import java.math.BigDecimal;
import java.time.Instant;

public record AllTimeHighAlert(Instant at, BigDecimal total, BigDecimal previousPeak) implements Alert {}
