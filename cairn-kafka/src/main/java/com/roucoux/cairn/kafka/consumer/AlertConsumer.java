package com.roucoux.cairn.kafka.consumer;

import com.roucoux.cairn.domain.port.in.AdjustPeakUseCase;
import com.roucoux.cairn.domain.port.in.EvaluateAlertsUseCase;
import com.roucoux.cairn.events.PortfolioAdjustedEvent;
import com.roucoux.cairn.events.Topics;
import com.roucoux.cairn.events.ValuationRecordedEvent;
import org.springframework.kafka.annotation.KafkaHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@KafkaListener(id = "cairn-alerts", topics = Topics.PORTFOLIO, groupId = "cairn-alerts")
public class AlertConsumer {

    private final EvaluateAlertsUseCase evaluateAlerts;

    private final AdjustPeakUseCase adjustPeak;

    public AlertConsumer(EvaluateAlertsUseCase evaluateAlerts, AdjustPeakUseCase adjustPeak) {
        this.evaluateAlerts = evaluateAlerts;
        this.adjustPeak = adjustPeak;
    }

    @KafkaHandler
    void onValuationRecorded(ValuationRecordedEvent event) {
        evaluateAlerts.evaluate(AlertEventMapper.toDomain(event));
    }

    @KafkaHandler
    void onPortfolioAdjusted(PortfolioAdjustedEvent event) {
        adjustPeak.adjust(AlertEventMapper.toDomain(event));
    }

    @KafkaHandler(isDefault = true)
    void ignore(Object other) {}
}
