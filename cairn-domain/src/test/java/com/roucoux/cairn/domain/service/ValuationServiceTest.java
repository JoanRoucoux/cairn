package com.roucoux.cairn.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.IntradayValuation;
import com.roucoux.cairn.domain.model.Money;
import com.roucoux.cairn.domain.model.Performance;
import com.roucoux.cairn.domain.model.PerformanceRange;
import com.roucoux.cairn.domain.model.event.DomainEvent;
import com.roucoux.cairn.domain.model.event.ValuationRecorded;
import com.roucoux.cairn.domain.port.in.GetPerformanceUseCase;
import com.roucoux.cairn.domain.port.out.PublishEventPort;
import com.roucoux.cairn.domain.port.out.SaveValuationPort;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ValuationServiceTest {

    @Test
    void writesAPointTruncatedToTheMinuteWithThePortfolioTotal() {
        List<IntradayValuation> saved = new ArrayList<>();
        SaveValuationPort savePort = new SaveValuationPort() {
            @Override
            public void upsert(IntradayValuation valuation) {
                saved.add(valuation);
            }

            @Override
            public void deleteBefore(Instant cutoff) {}
        };
        ValuationService service = serviceWith(savePort, event -> {});

        IntradayValuation recorded = service.record(Instant.parse("2026-09-24T13:47:31Z"));

        assertThat(recorded.at()).isEqualTo(Instant.parse("2026-09-24T13:47:00Z"));
        assertThat(recorded.totalEur()).isEqualByComparingTo("25950");
        assertThat(saved).containsExactly(recorded);
    }

    @Test
    void purgesPointsOlderThanThirtyDays() {
        List<Instant> cutoffs = new ArrayList<>();
        SaveValuationPort savePort = new SaveValuationPort() {
            @Override
            public void upsert(IntradayValuation valuation) {}

            @Override
            public void deleteBefore(Instant cutoff) {
                cutoffs.add(cutoff);
            }
        };
        ValuationService service = serviceWith(savePort, event -> {});

        service.record(Instant.parse("2026-09-24T13:47:31Z"));

        assertThat(cutoffs)
                .containsExactly(Instant.parse("2026-09-24T13:47:00Z").minus(Duration.ofDays(30)));
    }

    @Test
    void writesThenPurgesInOrder() {
        List<String> order = new ArrayList<>();
        SaveValuationPort savePort = new SaveValuationPort() {
            @Override
            public void upsert(IntradayValuation valuation) {
                order.add("upsert");
            }

            @Override
            public void deleteBefore(Instant cutoff) {
                order.add("deleteBefore");
            }
        };
        ValuationService service = serviceWith(savePort, event -> {});

        service.record(Instant.parse("2026-09-24T13:47:31Z"));

        assertThat(order).containsExactly("upsert", "deleteBefore");
    }

    @Test
    void recordPublishesTheValuationWithTheDayFiguresOfTheD1Performance() {
        List<DomainEvent> published = new ArrayList<>();
        List<PerformanceRange> ranges = new ArrayList<>();
        GetPerformanceUseCase getPerformance = new GetPerformanceUseCase() {
            @Override
            public Performance performance(PerformanceRange range) {
                ranges.add(range);
                return performanceOf("120.5", Optional.of(new BigDecimal("0.012")));
            }

            @Override
            public Performance performanceSince(LocalDate baseline) {
                throw new UnsupportedOperationException();
            }
        };
        ValuationService service = new ValuationService(getPerformance, noopSave(), published::add);

        service.record(Instant.parse("2026-09-24T13:47:31Z"));

        assertThat(ranges).containsExactly(PerformanceRange.D1);
        assertThat(published).hasSize(1);
        ValuationRecorded event = (ValuationRecorded) published.getFirst();
        assertThat(event.at()).isEqualTo(Instant.parse("2026-09-24T13:47:00Z"));
        assertThat(event.total()).isEqualByComparingTo("25950");
        assertThat(event.dayChange()).isEqualByComparingTo("120.5");
        assertThat(event.dayChangeRatio())
                .hasValueSatisfying(ratio -> assertThat(ratio).isEqualByComparingTo("0.012"));
    }

    @Test
    void theSavedTotalAndThePublishedTotalAreThePerformanceTotal() {
        List<IntradayValuation> saved = new ArrayList<>();
        List<DomainEvent> published = new ArrayList<>();
        SaveValuationPort savePort = new SaveValuationPort() {
            @Override
            public void upsert(IntradayValuation valuation) {
                saved.add(valuation);
            }

            @Override
            public void deleteBefore(Instant cutoff) {}
        };
        Performance performance = performanceOf("120.5", Optional.empty());
        ValuationService service = new ValuationService(stubbing(performance), savePort, published::add);

        service.record(Instant.parse("2026-09-24T13:47:31Z"));

        assertThat(saved.getFirst().totalEur()).isEqualTo(performance.total().amount());
        assertThat(((ValuationRecorded) published.getFirst()).total())
                .isEqualTo(performance.total().amount());
    }

    @Test
    void recordPublishesAnEmptyRatioWhenThePerformanceHasNone() {
        List<DomainEvent> published = new ArrayList<>();
        ValuationService service =
                new ValuationService(stubbing(performanceOf("0", Optional.empty())), noopSave(), published::add);

        service.record(Instant.parse("2026-09-24T13:47:31Z"));

        assertThat(((ValuationRecorded) published.getFirst()).dayChangeRatio()).isEmpty();
    }

    @Test
    void recordPublishesAfterTheUpsert() {
        List<String> order = new ArrayList<>();
        SaveValuationPort savePort = new SaveValuationPort() {
            @Override
            public void upsert(IntradayValuation valuation) {
                order.add("upsert");
            }

            @Override
            public void deleteBefore(Instant cutoff) {}
        };
        ValuationService service = serviceWith(savePort, event -> order.add("publish"));

        service.record(Instant.parse("2026-09-24T13:47:31Z"));

        assertThat(order).containsExactly("upsert", "publish");
    }

    private static ValuationService serviceWith(SaveValuationPort savePort, PublishEventPort publishEvent) {
        return new ValuationService(stubbing(performanceOf("1", Optional.empty())), savePort, publishEvent);
    }

    private static GetPerformanceUseCase stubbing(Performance performance) {
        return new GetPerformanceUseCase() {
            @Override
            public Performance performance(PerformanceRange range) {
                return performance;
            }

            @Override
            public Performance performanceSince(LocalDate baseline) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static SaveValuationPort noopSave() {
        return new SaveValuationPort() {
            @Override
            public void upsert(IntradayValuation valuation) {}

            @Override
            public void deleteBefore(Instant cutoff) {}
        };
    }

    private static Performance performanceOf(String change, Optional<BigDecimal> ratio) {
        return new Performance(
                Optional.of(PerformanceRange.D1),
                LocalDate.parse("2026-09-24"),
                LocalDate.parse("2026-09-24"),
                false,
                Optional.empty(),
                Money.eur(new BigDecimal("25950")),
                Money.eur(new BigDecimal(change)),
                ratio,
                List.of());
    }
}
