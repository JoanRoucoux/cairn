package com.roucoux.cairn.domain.model.event;

import java.math.BigDecimal;
import java.time.Instant;

public record DrawdownAlert(
        Instant at, BigDecimal total, BigDecimal peak, Instant peakAt, BigDecimal drawdownRatio, int tierPercent)
        implements Alert {}
