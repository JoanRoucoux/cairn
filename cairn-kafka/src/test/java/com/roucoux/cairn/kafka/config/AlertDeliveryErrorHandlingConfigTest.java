package com.roucoux.cairn.kafka.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.Map;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.kafka.autoconfigure.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.BackOffExecution;

class AlertDeliveryErrorHandlingConfigTest {

    @Test
    void theBackOffRetriesFourTimesWithATripledDelayThenStops() {
        BackOff backOff = AlertDeliveryErrorHandlingConfig.backOff(4, Duration.ofSeconds(2), 3);
        BackOffExecution execution = backOff.start();

        assertThat(execution.nextBackOff()).isEqualTo(2_000L);
        assertThat(execution.nextBackOff()).isEqualTo(6_000L);
        assertThat(execution.nextBackOff()).isEqualTo(18_000L);
        assertThat(execution.nextBackOff()).isEqualTo(54_000L);
        assertThat(execution.nextBackOff()).isEqualTo(BackOffExecution.STOP);
    }

    @Test
    void theDeliveryFactoryCarriesItsOwnDefaultErrorHandler() {
        KafkaTemplate<String, SpecificRecord> avroTemplate =
                new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(Map.of(
                        ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,
                        "localhost:1",
                        ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG,
                        StringSerializer.class,
                        ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG,
                        ByteArraySerializer.class)));
        @SuppressWarnings("unchecked")
        ConsumerFactory<Object, Object> consumerFactory = mock(ConsumerFactory.class);

        ConcurrentKafkaListenerContainerFactoryConfigurer configurer =
                mock(ConcurrentKafkaListenerContainerFactoryConfigurer.class);
        doAnswer(call -> {
                    call.<ConcurrentKafkaListenerContainerFactory<Object, Object>>getArgument(0)
                            .setConsumerFactory(consumerFactory);
                    return null;
                })
                .when(configurer)
                .configure(any(), any());

        ConcurrentKafkaListenerContainerFactory<Object, Object> factory = new AlertDeliveryErrorHandlingConfig()
                .alertDeliveryContainerFactory(configurer, consumerFactory, avroTemplate, 4, Duration.ofSeconds(2), 3);

        ConcurrentMessageListenerContainer<Object, Object> container = factory.createContainer("cairn.alerts");
        assertThat(container.getCommonErrorHandler()).isInstanceOf(DefaultErrorHandler.class);
    }
}
