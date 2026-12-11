package com.roucoux.cairn.domain.model.event;

import java.math.BigDecimal;
import java.time.Instant;

public record DayMoveAlert(
        Instant at, BigDecimal total, BigDecimal dayChange, BigDecimal dayChangeRatio, int tierPercent)
        implements Alert {}
