package com.roucoux.cairn.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.event.ValuationRecorded;
import com.roucoux.cairn.domain.port.in.EvaluateAlertsUseCase;
import com.roucoux.cairn.events.EventMetadata;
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
    private final AlertConsumer consumer = new AlertConsumer(evaluateAlerts);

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
    void anyOtherRecordEvaluatesNothing() {
        consumer.ignore("something else");
        consumer.ignore(null);

        assertThat(evaluated).isEmpty();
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
