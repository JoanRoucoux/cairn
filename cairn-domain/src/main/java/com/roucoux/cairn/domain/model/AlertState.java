package com.roucoux.cairn.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record AlertState(
        Instant lastEvaluatedAt,
        BigDecimal peak,
        Instant peakAt,
        int drawdownTier,
        LocalDate recordNotifiedOn,
        LocalDate day,
        int dayUpTier,
        int dayDownTier,
        Instant lastAdjustedAt) {}
