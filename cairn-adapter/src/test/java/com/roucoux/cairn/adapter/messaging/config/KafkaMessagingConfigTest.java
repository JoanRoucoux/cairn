package com.roucoux.cairn.adapter.messaging.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.adapter.messaging.adapter.KafkaEventPublisher;
import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.event.RefreshCompleted;
import com.roucoux.cairn.domain.model.event.RefreshTrigger;
import com.roucoux.cairn.domain.port.out.PublishEventPort;
import com.roucoux.cairn.events.RefreshCompletedEvent;
import com.roucoux.cairn.events.Topics;
import java.util.Set;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

class KafkaMessagingConfigTest {

    @Test
    void wiresAKafkaEventPublisher() {
        MockProducer<String, SpecificRecord> mockProducer = mockProducer();

        PublishEventPort port =
                new KafkaMessagingConfig().publishEventPort(new KafkaTemplate<>(() -> mockProducer), "cairn-api");

        assertThat(port).isInstanceOf(KafkaEventPublisher.class);
    }

    @Test
    void theWiredPublisherSendsTheRecordOnThePortfolioTopic() {
        MockProducer<String, SpecificRecord> mockProducer = mockProducer();
        PublishEventPort port =
                new KafkaMessagingConfig().publishEventPort(new KafkaTemplate<>(() -> mockProducer), "cairn-api");

        port.publish(new RefreshCompleted(Set.of(AssetClass.CRYPTO), 3, 0, RefreshTrigger.MANUAL));

        ProducerRecord<String, SpecificRecord> sent = mockProducer.history().getFirst();
        assertThat(sent.topic()).isEqualTo(Topics.PORTFOLIO);
        assertThat(((RefreshCompletedEvent) sent.value()).getRefreshed()).isEqualTo(3);
    }

    private static MockProducer<String, SpecificRecord> mockProducer() {
        return new MockProducer<>(true, null, new StringSerializer(), (topic, record) -> new byte[0]);
    }
}
