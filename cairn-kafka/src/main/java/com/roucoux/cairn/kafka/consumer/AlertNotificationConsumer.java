package com.roucoux.cairn.kafka.consumer;

import com.roucoux.cairn.domain.port.in.NotifyAlertUseCase;
import com.roucoux.cairn.events.AllTimeHighAlertEvent;
import com.roucoux.cairn.events.DayMoveAlertEvent;
import com.roucoux.cairn.events.DrawdownAlertEvent;
import com.roucoux.cairn.events.Topics;
import org.springframework.kafka.annotation.KafkaHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@KafkaListener(
        id = "cairn-alert-notifier",
        topics = Topics.ALERTS,
        groupId = "cairn-alert-notifier",
        containerFactory = "alertDeliveryContainerFactory")
public class AlertNotificationConsumer {

    private final NotifyAlertUseCase notifyAlert;

    public AlertNotificationConsumer(NotifyAlertUseCase notifyAlert) {
        this.notifyAlert = notifyAlert;
    }

    @KafkaHandler
    void onDayMove(DayMoveAlertEvent event) {
        notifyAlert.notify(AlertEventMapper.toDomain(event));
    }

    @KafkaHandler
    void onAllTimeHigh(AllTimeHighAlertEvent event) {
        notifyAlert.notify(AlertEventMapper.toDomain(event));
    }

    @KafkaHandler
    void onDrawdown(DrawdownAlertEvent event) {
        notifyAlert.notify(AlertEventMapper.toDomain(event));
    }
}
