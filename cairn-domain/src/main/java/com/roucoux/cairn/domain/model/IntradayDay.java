package com.roucoux.cairn.domain.model;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

public record IntradayDay(LocalDate date, List<IntradayPoint> points) {

    public IntradayDay {
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(points, "points");
    }
}
