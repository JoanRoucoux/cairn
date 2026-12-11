package com.roucoux.cairn.kafka.config;

import com.roucoux.cairn.events.Topics;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.kafka.autoconfigure.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

@Configuration(proxyBeanMethods = false)
class AlertDeliveryErrorHandlingConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger(AlertDeliveryErrorHandlingConfig.class);
    private static final long MAX_INTERVAL_MS = 60_000L;
    private static final int DEAD_LETTER_PARTITION = 0;
    private static final int DEAD_LETTER_MAX_BLOCK_MS = 10_000;

    @Bean
    ConcurrentKafkaListenerContainerFactory<Object, Object> alertDeliveryContainerFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer,
            ConsumerFactory<Object, Object> consumerFactory,
            KafkaTemplate<String, SpecificRecord> avroTemplate,
            @Value("${app.alerts.delivery.max-retries}") int maxRetries,
            @Value("${app.alerts.delivery.initial-interval}") Duration initialInterval,
            @Value("${app.alerts.delivery.multiplier}") double multiplier) {
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        configurer.configure(factory, consumerFactory);
        factory.setCommonErrorHandler(new DefaultErrorHandler(
                loggingRecoverer(recoverer(avroTemplate)), backOff(maxRetries, initialInterval, multiplier)));
        return factory;
    }

    static ExponentialBackOffWithMaxRetries backOff(int maxRetries, Duration initialInterval, double multiplier) {
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(maxRetries);
        backOff.setInitialInterval(initialInterval.toMillis());
        backOff.setMultiplier(multiplier);
        backOff.setMaxInterval(MAX_INTERVAL_MS);
        return backOff;
    }

    static ConsumerRecordRecoverer loggingRecoverer(ConsumerRecordRecoverer delegate) {
        return (ConsumerRecord<?, ?> record, Exception exception) -> {
            Throwable cause = exception.getCause() != null ? exception.getCause() : exception;
            LOGGER.warn(
                    "alert dead-lettered from {}-{} offset {} ({})",
                    record.topic(),
                    record.partition(),
                    record.offset(),
                    cause.getClass().getSimpleName());
            delegate.accept(record, exception);
        };
    }

    private static DeadLetterPublishingRecoverer recoverer(KafkaTemplate<String, SpecificRecord> avroTemplate) {
        Map<String, Object> bytesProducerConfig =
                new LinkedHashMap<>(avroTemplate.getProducerFactory().getConfigurationProperties());
        bytesProducerConfig.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
        bytesProducerConfig.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, DEAD_LETTER_MAX_BLOCK_MS);
        Map<Class<?>, KafkaOperations<?, ?>> templates = new LinkedHashMap<>();
        templates.put(byte[].class, new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(bytesProducerConfig)));
        templates.put(
                SpecificRecord.class,
                new KafkaTemplate<>(avroTemplate
                        .getProducerFactory()
                        .copyWithConfigurationOverride(
                                Map.of(ProducerConfig.MAX_BLOCK_MS_CONFIG, DEAD_LETTER_MAX_BLOCK_MS))));
        return new DeadLetterPublishingRecoverer(
                templates, (record, exception) -> new TopicPartition(Topics.ALERTS_DLT, DEAD_LETTER_PARTITION));
    }
}
