package com.roucoux.cairn.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.event.Alert;
import com.roucoux.cairn.domain.model.event.AllTimeHighAlert;
import com.roucoux.cairn.domain.model.event.DayMoveAlert;
import com.roucoux.cairn.domain.model.event.DrawdownAlert;
import com.roucoux.cairn.domain.port.in.NotifyAlertUseCase;
import com.roucoux.cairn.events.AllTimeHighAlertEvent;
import com.roucoux.cairn.events.DayMoveAlertEvent;
import com.roucoux.cairn.events.DrawdownAlertEvent;
import com.roucoux.cairn.events.EventMetadata;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AlertNotificationConsumerTest {

    private static final Instant AT = Instant.parse("2026-12-10T10:15:00Z");
    private static final Instant PEAK_AT = Instant.parse("2026-12-01T16:30:00Z");
    private static final EventMetadata METADATA = EventMetadata.newBuilder()
            .setId(UUID.fromString("44444444-4444-4444-4444-444444444444"))
            .setOccurredAt(AT)
            .setSource("cairn-kafka")
            .build();

    private final List<Alert> notified = new ArrayList<>();
    private final NotifyAlertUseCase notifyAlert = notified::add;
    private final AlertNotificationConsumer consumer = new AlertNotificationConsumer(notifyAlert);

    @Test
    void aDayMoveEventIsMappedFieldByFieldAndNotified() {
        consumer.onDayMove(DayMoveAlertEvent.newBuilder()
                .setMetadata(METADATA)
                .setAt(AT)
                .setTotal(new BigDecimal("98000.0000"))
                .setDayChange(new BigDecimal("-2000.0000"))
                .setDayChangeRatio(new BigDecimal("-0.020000"))
                .setTierPercent(2)
                .build());

        assertThat(notified)
                .containsExactly(new DayMoveAlert(
                        AT,
                        new BigDecimal("98000.0000"),
                        new BigDecimal("-2000.0000"),
                        new BigDecimal("-0.020000"),
                        2));
    }

    @Test
    void anAllTimeHighEventIsMappedFieldByFieldAndNotified() {
        consumer.onAllTimeHigh(AllTimeHighAlertEvent.newBuilder()
                .setMetadata(METADATA)
                .setAt(AT)
                .setTotal(new BigDecimal("105000.0000"))
                .setPreviousPeak(new BigDecimal("104000.0000"))
                .build());

        assertThat(notified)
                .containsExactly(
                        new AllTimeHighAlert(AT, new BigDecimal("105000.0000"), new BigDecimal("104000.0000")));
    }

    @Test
    void aDrawdownEventIsMappedFieldByFieldAndNotified() {
        consumer.onDrawdown(DrawdownAlertEvent.newBuilder()
                .setMetadata(METADATA)
                .setAt(AT)
                .setTotal(new BigDecimal("94000.0000"))
                .setPeak(new BigDecimal("100000.0000"))
                .setPeakAt(PEAK_AT)
                .setDrawdownRatio(new BigDecimal("0.060000"))
                .setTierPercent(5)
                .build());

        assertThat(notified)
                .containsExactly(new DrawdownAlert(
                        AT,
                        new BigDecimal("94000.0000"),
                        new BigDecimal("100000.0000"),
                        PEAK_AT,
                        new BigDecimal("0.060000"),
                        5));
    }
}
