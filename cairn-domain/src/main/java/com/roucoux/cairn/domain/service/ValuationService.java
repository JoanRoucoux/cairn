package com.roucoux.cairn.domain.service;

import com.roucoux.cairn.domain.model.IntradayValuation;
import com.roucoux.cairn.domain.model.Performance;
import com.roucoux.cairn.domain.model.PerformanceRange;
import com.roucoux.cairn.domain.model.Portfolio;
import com.roucoux.cairn.domain.model.event.ValuationRecorded;
import com.roucoux.cairn.domain.port.in.GetPerformanceUseCase;
import com.roucoux.cairn.domain.port.in.GetPortfolioUseCase;
import com.roucoux.cairn.domain.port.in.RecordValuationUseCase;
import com.roucoux.cairn.domain.port.out.PublishEventPort;
import com.roucoux.cairn.domain.port.out.SaveValuationPort;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

public class ValuationService implements RecordValuationUseCase {

    private static final Duration RETENTION = Duration.ofDays(30);

    private final GetPortfolioUseCase getPortfolio;
    private final GetPerformanceUseCase getPerformance;
    private final SaveValuationPort saveValuation;
    private final PublishEventPort publishEvent;

    public ValuationService(
            GetPortfolioUseCase getPortfolio,
            GetPerformanceUseCase getPerformance,
            SaveValuationPort saveValuation,
            PublishEventPort publishEvent) {
        this.getPortfolio = getPortfolio;
        this.getPerformance = getPerformance;
        this.saveValuation = saveValuation;
        this.publishEvent = publishEvent;
    }

    @Override
    public IntradayValuation record(Instant at) {
        Instant truncated = at.truncatedTo(ChronoUnit.MINUTES);
        Portfolio portfolio = getPortfolio.get();
        IntradayValuation valuation =
                new IntradayValuation(truncated, portfolio.total().amount());

        saveValuation.upsert(valuation);

        Performance day = getPerformance.performance(PerformanceRange.D1);
        publishEvent.publish(new ValuationRecorded(
                truncated, valuation.totalEur(), day.change().amount(), day.changeRatio()));

        saveValuation.deleteBefore(truncated.minus(RETENTION));

        return valuation;
    }
}
