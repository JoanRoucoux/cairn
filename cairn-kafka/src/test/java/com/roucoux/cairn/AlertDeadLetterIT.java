package com.roucoux.cairn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.roucoux.cairn.domain.exception.technical.NotificationDeliveryException;
import com.roucoux.cairn.domain.model.LinkedChat;
import com.roucoux.cairn.domain.model.Recipient;
import com.roucoux.cairn.domain.model.TelegramLink;
import com.roucoux.cairn.domain.model.event.Alert;
import com.roucoux.cairn.domain.port.out.SendNotificationPort;
import com.roucoux.cairn.domain.port.out.TelegramLinkPort;
import com.roucoux.cairn.events.AllTimeHighAlertEvent;
import com.roucoux.cairn.events.EventMetadata;
import com.roucoux.cairn.events.Topics;
import com.roucoux.cairn.kafka.AlertItSupport;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@TestPropertySource(
        properties = {
            "spring.liquibase.change-log=classpath:db/changelog/changelog-master.xml",
            "app.alerts.delivery.initial-interval=20ms",
            "app.alerts.delivery.multiplier=2"
        })
@Testcontainers
class AlertDeadLetterIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:4.3.1").withStartupAttempts(3);

    @Container
    static GenericContainer<?> apicurio = new GenericContainer<>("apicurio/apicurio-registry:3.3.5")
            .withExposedPorts(8080, 9000)
            .waitingFor(Wait.forHttp("/health/ready").forPort(9000).withStartupTimeout(Duration.ofSeconds(120)));

    @DynamicPropertySource
    static void registerRegistryUrl(DynamicPropertyRegistry properties) {
        properties.add(
                "APICURIO_REGISTRY_URL",
                () -> "http://" + apicurio.getHost() + ":" + apicurio.getMappedPort(8080) + "/apis/registry/v3");
    }

    @MockitoBean
    private SendNotificationPort sendNotification;

    @Autowired
    private KafkaTemplate<String, SpecificRecord> kafkaTemplate;

    @Autowired
    private KafkaListenerEndpointRegistry registry;

    @Autowired
    private ConsumerFactory<Object, Object> consumerFactory;

    @Autowired
    private TelegramLinkPort telegramLink;

    @BeforeEach
    void linkAChat() {
        telegramLink.save(new TelegramLink(new LinkedChat(4242L, "Alex", Instant.parse("2026-01-01T09:00:00Z")), null));
        AlertItSupport.awaitAssignment(registry, "cairn-alert-notifier");
    }

    @Test
    void aFailingDeliveryIsRetriedFourTimesThenDeadLettered() {
        doThrow(new NotificationDeliveryException("telegram unavailable"))
                .when(sendNotification)
                .send(any(Recipient.class), any(Alert.class));
        Instant at = Instant.parse("2026-12-10T10:15:00Z");

        kafkaTemplate.send(
                Topics.ALERTS,
                AllTimeHighAlertEvent.newBuilder()
                        .setMetadata(EventMetadata.newBuilder()
                                .setId(UUID.fromString("55555555-5555-5555-5555-555555555555"))
                                .setOccurredAt(at)
                                .setSource("cairn-kafka")
                                .build())
                        .setAt(at)
                        .setTotal(new BigDecimal("105000.0000"))
                        .setPreviousPeak(new BigDecimal("104000.0000"))
                        .build());

        List<ConsumerRecord<String, Object>> deadLetters = AlertItSupport.readFrom(
                consumerFactory,
                Topics.ALERTS_DLT,
                false,
                Duration.ofSeconds(60),
                record -> record.value() instanceof AllTimeHighAlertEvent);

        assertThat(deadLetters).hasSize(1);
        assertThat(deadLetters.getFirst().value()).isInstanceOfSatisfying(AllTimeHighAlertEvent.class, event -> {
            assertThat(event.getTotal()).isEqualByComparingTo("105000");
            assertThat(event.getPreviousPeak()).isEqualByComparingTo("104000");
        });
        verify(sendNotification, times(5)).send(any(Recipient.class), any(Alert.class));
    }

    @Test
    void aPoisonRecordIsDeadLetteredAfterASingleAttempt() {
        byte[] poison = "not avro".getBytes();

        AlertItSupport.sendRaw(kafka.getBootstrapServers(), Topics.ALERTS, poison);

        List<ConsumerRecord<String, Object>> deadLetters = AlertItSupport.readFrom(
                consumerFactory,
                Topics.ALERTS_DLT,
                true,
                Duration.ofSeconds(60),
                record -> record.value() instanceof byte[] bytes && Arrays.equals(bytes, poison));

        assertThat(deadLetters).hasSize(1);
        assertThat(deadLetters.getFirst().value()).isEqualTo(poison);
        verifyNoInteractions(sendNotification);
    }
}
