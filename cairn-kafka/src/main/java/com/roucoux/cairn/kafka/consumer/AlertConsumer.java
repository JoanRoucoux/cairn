package com.roucoux.cairn.kafka.consumer;

import com.roucoux.cairn.domain.port.in.EvaluateAlertsUseCase;
import com.roucoux.cairn.events.Topics;
import com.roucoux.cairn.events.ValuationRecordedEvent;
import org.springframework.kafka.annotation.KafkaHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@KafkaListener(id = "cairn-alerts", topics = Topics.PORTFOLIO, groupId = "cairn-alerts")
public class AlertConsumer {

    private final EvaluateAlertsUseCase evaluateAlerts;

    public AlertConsumer(EvaluateAlertsUseCase evaluateAlerts) {
        this.evaluateAlerts = evaluateAlerts;
    }

    @KafkaHandler
    void onValuationRecorded(ValuationRecordedEvent event) {
        evaluateAlerts.evaluate(AlertEventMapper.toDomain(event));
    }

    @KafkaHandler(isDefault = true)
    void ignore(Object other) {}
}
