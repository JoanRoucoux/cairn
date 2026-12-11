package com.roucoux.cairn.adapter.messaging.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.event.AllTimeHighAlert;
import com.roucoux.cairn.domain.model.event.DayMoveAlert;
import com.roucoux.cairn.domain.model.event.DrawdownAlert;
import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;
import com.roucoux.cairn.domain.model.event.RefreshCompleted;
import com.roucoux.cairn.domain.model.event.RefreshTrigger;
import com.roucoux.cairn.domain.model.event.ValuationRecorded;
import com.roucoux.cairn.events.AllTimeHighAlertEvent;
import com.roucoux.cairn.events.DayMoveAlertEvent;
import com.roucoux.cairn.events.DrawdownAlertEvent;
import com.roucoux.cairn.events.PortfolioAdjustedEvent;
import com.roucoux.cairn.events.RefreshCompletedEvent;
import com.roucoux.cairn.events.Topics;
import com.roucoux.cairn.events.ValuationRecordedEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class KafkaEventPublisherTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(KafkaEventPublisher.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attach() {
        appender.start();
        logger.addAppender(appender);
        logger.setAdditive(false);
    }

    @AfterEach
    void detach() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
        logger.detachAppender(appender);
        logger.setAdditive(true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void anAsyncSendFailureNeverReachesTheCaller() {
        KafkaTemplate<String, SpecificRecord> template = mock(KafkaTemplate.class);
        when(template.send(anyString(), any(), any(SpecificRecord.class)))
                .thenReturn(CompletableFuture.<SendResult<String, SpecificRecord>>failedFuture(
                        new TimeoutException("broker down")));
        KafkaEventPublisher publisher = new KafkaEventPublisher(template, "cairn-api");

        assertThatCode(() ->
                        publisher.publish(new RefreshCompleted(Set.of(AssetClass.ETF), 1, 0, RefreshTrigger.MANUAL)))
                .doesNotThrowAnyException();

        assertThat(appender.list).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void aSynchronousSendFailureIsLoggedOnceAtWarnAndSwallowed() {
        KafkaTemplate<String, SpecificRecord> template = mock(KafkaTemplate.class);
        when(template.send(anyString(), any(), any(SpecificRecord.class)))
                .thenThrow(new IllegalStateException("registry down"));
        KafkaEventPublisher publisher = new KafkaEventPublisher(template, "cairn-api");

        assertThatCode(() ->
                        publisher.publish(new RefreshCompleted(Set.of(AssetClass.ETF), 1, 0, RefreshTrigger.MANUAL)))
                .doesNotThrowAnyException();

        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.getFirst().getLevel()).isEqualTo(Level.WARN);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aRefreshGoesToThePortfolioTopicWithNoKey() {
        KafkaTemplate<String, SpecificRecord> template = mock(KafkaTemplate.class);
        KafkaEventPublisher publisher = new KafkaEventPublisher(template, "cairn-batch");

        publisher.publish(new RefreshCompleted(Set.of(AssetClass.CRYPTO), 3, 2, RefreshTrigger.BATCH));

        ArgumentCaptor<SpecificRecord> value = ArgumentCaptor.forClass(SpecificRecord.class);
        verify(template).send(eq(Topics.PORTFOLIO), isNull(), value.capture());
        RefreshCompletedEvent record = (RefreshCompletedEvent) value.getValue();
        assertThat(record.getRefreshed()).isEqualTo(3);
        assertThat(record.getFailed()).isEqualTo(2);
        assertThat(record.getMetadata().getSource()).isEqualTo("cairn-batch");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aValuationGoesToThePortfolioTopicWithNoKey() {
        KafkaTemplate<String, SpecificRecord> template = mock(KafkaTemplate.class);
        KafkaEventPublisher publisher = new KafkaEventPublisher(template, "cairn-kafka");

        publisher.publish(new ValuationRecorded(
                Instant.parse("2026-10-25T09:30:00Z"),
                new BigDecimal("1000"),
                new BigDecimal("12"),
                Optional.of(new BigDecimal("0.012"))));

        ArgumentCaptor<SpecificRecord> value = ArgumentCaptor.forClass(SpecificRecord.class);
        verify(template).send(eq(Topics.PORTFOLIO), isNull(), value.capture());
        ValuationRecordedEvent record = (ValuationRecordedEvent) value.getValue();
        assertThat(record.getTotal()).isEqualTo(new BigDecimal("1000.0000"));
        assertThat(record.getMetadata().getSource()).isEqualTo("cairn-kafka");
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesAlertsOnTheAlertsTopic() {
        KafkaTemplate<String, SpecificRecord> template = mock(KafkaTemplate.class);
        KafkaEventPublisher publisher = new KafkaEventPublisher(template, "cairn-kafka");
        Instant at = Instant.parse("2026-10-25T09:30:00Z");

        publisher.publish(
                new DayMoveAlert(at, new BigDecimal("1000"), new BigDecimal("-60"), new BigDecimal("0.06"), 6));
        publisher.publish(new AllTimeHighAlert(at, new BigDecimal("1000"), new BigDecimal("990")));
        publisher.publish(
                new DrawdownAlert(at, new BigDecimal("900"), new BigDecimal("1000"), at, new BigDecimal("0.1"), 10));

        ArgumentCaptor<SpecificRecord> value = ArgumentCaptor.forClass(SpecificRecord.class);
        verify(template, times(3)).send(eq(Topics.ALERTS), isNull(), value.capture());
        assertThat(value.getAllValues())
                .hasExactlyElementsOfTypes(
                        DayMoveAlertEvent.class, AllTimeHighAlertEvent.class, DrawdownAlertEvent.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aPortfolioAdjustmentGoesToThePortfolioTopicWithNoKey() {
        KafkaTemplate<String, SpecificRecord> template = mock(KafkaTemplate.class);
        KafkaEventPublisher publisher = new KafkaEventPublisher(template, "cairn-api");

        publisher.publish(new PortfolioAdjusted(
                Instant.parse("2026-10-25T09:30:00Z"), new BigDecimal("12500"), new BigDecimal("-2500")));

        ArgumentCaptor<SpecificRecord> value = ArgumentCaptor.forClass(SpecificRecord.class);
        verify(template).send(eq(Topics.PORTFOLIO), isNull(), value.capture());
        assertThat(((PortfolioAdjustedEvent) value.getValue()).getDelta()).isEqualTo(new BigDecimal("-2500.0000"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesImmediatelyOutsideATransaction() {
        KafkaTemplate<String, SpecificRecord> template = mock(KafkaTemplate.class);
        KafkaEventPublisher publisher = new KafkaEventPublisher(template, "cairn-api");

        publisher.publish(new PortfolioAdjusted(Instant.parse("2026-10-25T09:30:00Z"), BigDecimal.ONE, BigDecimal.TEN));

        verify(template).send(eq(Topics.PORTFOLIO), isNull(), any(SpecificRecord.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void defersTheSendUntilCommitInsideATransaction() {
        KafkaTemplate<String, SpecificRecord> template = mock(KafkaTemplate.class);
        KafkaEventPublisher publisher = new KafkaEventPublisher(template, "cairn-api");
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        publisher.publish(new PortfolioAdjusted(Instant.parse("2026-10-25T09:30:00Z"), BigDecimal.ONE, BigDecimal.TEN));

        verify(template, never()).send(anyString(), any(), any(SpecificRecord.class));
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(template).send(eq(Topics.PORTFOLIO), isNull(), any(SpecificRecord.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsImmediatelyWhenSynchronizationIsActiveWithoutAnActualTransaction() {
        KafkaTemplate<String, SpecificRecord> template = mock(KafkaTemplate.class);
        KafkaEventPublisher publisher = new KafkaEventPublisher(template, "cairn-api");
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(false);

        publisher.publish(new PortfolioAdjusted(Instant.parse("2026-10-25T09:30:00Z"), BigDecimal.ONE, BigDecimal.TEN));

        verify(template).send(eq(Topics.PORTFOLIO), isNull(), any(SpecificRecord.class));
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsNothingWhenTheTransactionRollsBack() {
        KafkaTemplate<String, SpecificRecord> template = mock(KafkaTemplate.class);
        KafkaEventPublisher publisher = new KafkaEventPublisher(template, "cairn-api");
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        publisher.publish(new PortfolioAdjusted(Instant.parse("2026-10-25T09:30:00Z"), BigDecimal.ONE, BigDecimal.TEN));
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(synchronization ->
                        synchronization.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(template, never()).send(anyString(), any(), any(SpecificRecord.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aFailureInTheDeferredSendIsLoggedAndNeverPropagated() {
        KafkaTemplate<String, SpecificRecord> template = mock(KafkaTemplate.class);
        when(template.send(anyString(), any(), any(SpecificRecord.class)))
                .thenThrow(new IllegalStateException("registry down"));
        KafkaEventPublisher publisher = new KafkaEventPublisher(template, "cairn-api");
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        publisher.publish(new PortfolioAdjusted(Instant.parse("2026-10-25T09:30:00Z"), BigDecimal.ONE, BigDecimal.TEN));

        assertThatCode(() -> TransactionSynchronizationManager.getSynchronizations()
                        .forEach(TransactionSynchronization::afterCommit))
                .doesNotThrowAnyException();
        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.getFirst().getLevel()).isEqualTo(Level.WARN);
    }
}
