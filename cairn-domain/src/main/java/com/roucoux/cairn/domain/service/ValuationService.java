package com.roucoux.cairn.domain.service;

import com.roucoux.cairn.domain.model.IntradayValuation;
import com.roucoux.cairn.domain.model.Performance;
import com.roucoux.cairn.domain.model.PerformanceRange;
import com.roucoux.cairn.domain.model.event.ValuationRecorded;
import com.roucoux.cairn.domain.port.in.GetPerformanceUseCase;
import com.roucoux.cairn.domain.port.in.RecordValuationUseCase;
import com.roucoux.cairn.domain.port.out.PublishEventPort;
import com.roucoux.cairn.domain.port.out.SaveValuationPort;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

public class ValuationService implements RecordValuationUseCase {

    private static final Duration RETENTION = Duration.ofDays(30);

    private final GetPerformanceUseCase getPerformance;
    private final SaveValuationPort saveValuation;
    private final PublishEventPort publishEvent;

    public ValuationService(
            GetPerformanceUseCase getPerformance, SaveValuationPort saveValuation, PublishEventPort publishEvent) {
        this.getPerformance = getPerformance;
        this.saveValuation = saveValuation;
        this.publishEvent = publishEvent;
    }

    @Override
    public IntradayValuation record(Instant at) {
        Instant truncated = at.truncatedTo(ChronoUnit.MINUTES);
        Performance day = getPerformance.performance(PerformanceRange.D1);
        IntradayValuation valuation =
                new IntradayValuation(truncated, day.total().amount());

        saveValuation.upsert(valuation);
        publishEvent.publish(new ValuationRecorded(
                truncated, day.total().amount(), day.change().amount(), day.changeRatio()));

        saveValuation.deleteBefore(truncated.minus(RETENTION));

        return valuation;
    }
}
