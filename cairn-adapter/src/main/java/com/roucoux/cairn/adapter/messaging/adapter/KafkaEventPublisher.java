package com.roucoux.cairn.adapter.messaging.adapter;

import com.roucoux.cairn.domain.model.event.AllTimeHighAlert;
import com.roucoux.cairn.domain.model.event.DayMoveAlert;
import com.roucoux.cairn.domain.model.event.DomainEvent;
import com.roucoux.cairn.domain.model.event.DrawdownAlert;
import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;
import com.roucoux.cairn.domain.model.event.RefreshCompleted;
import com.roucoux.cairn.domain.model.event.ValuationRecorded;
import com.roucoux.cairn.domain.port.out.PublishEventPort;
import com.roucoux.cairn.events.EventMetadata;
import com.roucoux.cairn.events.Topics;
import java.time.Instant;
import java.util.UUID;
import org.apache.avro.specific.SpecificRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public class KafkaEventPublisher implements PublishEventPort {

    private static final Logger log = LoggerFactory.getLogger(KafkaEventPublisher.class);

    private final KafkaTemplate<String, SpecificRecord> kafkaTemplate;
    private final String source;

    public KafkaEventPublisher(KafkaTemplate<String, SpecificRecord> kafkaTemplate, String source) {
        this.kafkaTemplate = kafkaTemplate;
        this.source = source;
    }

    @Override
    public void publish(DomainEvent event) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send(event);
                }
            });
            return;
        }
        send(event);
    }

    private void send(DomainEvent event) {
        try {
            EventMetadata metadata = EventMetadata.newBuilder()
                    .setId(UUID.randomUUID())
                    .setOccurredAt(Instant.now())
                    .setSource(source)
                    .build();
            switch (event) {
                case RefreshCompleted refreshCompleted ->
                    kafkaTemplate.send(Topics.PORTFOLIO, null, EventRecordMapper.toRecord(refreshCompleted, metadata));
                case ValuationRecorded valuationRecorded ->
                    kafkaTemplate.send(Topics.PORTFOLIO, null, EventRecordMapper.toRecord(valuationRecorded, metadata));
                case PortfolioAdjusted portfolioAdjusted ->
                    kafkaTemplate.send(Topics.PORTFOLIO, null, EventRecordMapper.toRecord(portfolioAdjusted, metadata));
                case DayMoveAlert alert ->
                    kafkaTemplate.send(Topics.ALERTS, null, EventRecordMapper.toRecord(alert, metadata));
                case AllTimeHighAlert alert ->
                    kafkaTemplate.send(Topics.ALERTS, null, EventRecordMapper.toRecord(alert, metadata));
                case DrawdownAlert alert ->
                    kafkaTemplate.send(Topics.ALERTS, null, EventRecordMapper.toRecord(alert, metadata));
            }
        } catch (RuntimeException failure) {
            log.warn("failed to publish a {} event", event.getClass().getSimpleName(), failure);
        }
    }
}
