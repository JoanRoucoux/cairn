package com.roucoux.cairn.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;
import com.roucoux.cairn.domain.model.event.ValuationRecorded;
import com.roucoux.cairn.domain.port.in.AdjustPeakUseCase;
import com.roucoux.cairn.domain.port.in.EvaluateAlertsUseCase;
import com.roucoux.cairn.events.EventMetadata;
import com.roucoux.cairn.events.PortfolioAdjustedEvent;
import com.roucoux.cairn.events.ValuationRecordedEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AlertConsumerTest {

    private static final Instant AT = Instant.parse("2026-12-10T10:15:00Z");

    private final List<ValuationRecorded> evaluated = new ArrayList<>();
    private final EvaluateAlertsUseCase evaluateAlerts = evaluated::add;
    private final List<PortfolioAdjusted> adjusted = new ArrayList<>();
    private final AdjustPeakUseCase adjustPeak = adjusted::add;
    private final AlertConsumer consumer = new AlertConsumer(evaluateAlerts, adjustPeak);

    @Test
    void aValuationRecordedEventIsMappedFieldByFieldAndEvaluated() {
        consumer.onValuationRecorded(event(new BigDecimal("0.021500")));

        assertThat(evaluated)
                .containsExactly(new ValuationRecorded(
                        AT,
                        new BigDecimal("100000.0000"),
                        new BigDecimal("2150.0000"),
                        Optional.of(new BigDecimal("0.021500"))));
    }

    @Test
    void anAbsentDayRatioStaysAbsent() {
        consumer.onValuationRecorded(event(null));

        assertThat(evaluated.getFirst().dayChangeRatio()).isEmpty();
    }

    @Test
    void aPortfolioAdjustedEventIsMappedAndAdjustsThePeak() {
        consumer.onPortfolioAdjusted(PortfolioAdjustedEvent.newBuilder()
                .setMetadata(EventMetadata.newBuilder()
                        .setId(UUID.fromString("44444444-4444-4444-4444-444444444444"))
                        .setOccurredAt(AT)
                        .setSource("cairn-api")
                        .build())
                .setAt(AT)
                .setTotalBefore(new BigDecimal("108000.0000"))
                .setDelta(new BigDecimal("-8000.0000"))
                .build());

        assertThat(adjusted)
                .containsExactly(
                        new PortfolioAdjusted(AT, new BigDecimal("108000.0000"), new BigDecimal("-8000.0000")));
        assertThat(evaluated).isEmpty();
    }

    @Test
    void anyOtherRecordEvaluatesNothing() {
        consumer.ignore("something else");
        consumer.ignore(null);

        assertThat(evaluated).isEmpty();
        assertThat(adjusted).isEmpty();
    }

    private static ValuationRecordedEvent event(BigDecimal ratio) {
        return ValuationRecordedEvent.newBuilder()
                .setMetadata(EventMetadata.newBuilder()
                        .setId(UUID.fromString("33333333-3333-3333-3333-333333333333"))
                        .setOccurredAt(AT)
                        .setSource("cairn-kafka")
                        .build())
                .setAt(AT)
                .setTotal(new BigDecimal("100000.0000"))
                .setDayChange(new BigDecimal("2150.0000"))
                .setDayChangeRatio(ratio)
                .build();
    }
}
