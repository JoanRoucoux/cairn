package com.roucoux.cairn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.roucoux.cairn.adapter.client.adapter.YahooQuoteAdapter;
import com.roucoux.cairn.domain.model.Account;
import com.roucoux.cairn.domain.model.AccountType;
import com.roucoux.cairn.domain.model.AlertState;
import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.Holding;
import com.roucoux.cairn.domain.model.Instrument;
import com.roucoux.cairn.domain.model.LinkedChat;
import com.roucoux.cairn.domain.model.PriceSource;
import com.roucoux.cairn.domain.model.Quote;
import com.roucoux.cairn.domain.model.Recipient;
import com.roucoux.cairn.domain.model.TelegramLink;
import com.roucoux.cairn.domain.model.event.Alert;
import com.roucoux.cairn.domain.model.event.DrawdownAlert;
import com.roucoux.cairn.domain.model.event.RefreshTrigger;
import com.roucoux.cairn.domain.port.in.RefreshQuotesUseCase;
import com.roucoux.cairn.domain.port.out.AlertStatePort;
import com.roucoux.cairn.domain.port.out.SaveAccountPort;
import com.roucoux.cairn.domain.port.out.SaveHoldingPort;
import com.roucoux.cairn.domain.port.out.SaveInstrumentPort;
import com.roucoux.cairn.domain.port.out.SendNotificationPort;
import com.roucoux.cairn.domain.port.out.TelegramLinkPort;
import com.roucoux.cairn.events.EventMetadata;
import com.roucoux.cairn.events.PortfolioAdjustedEvent;
import com.roucoux.cairn.events.Topics;
import com.roucoux.cairn.kafka.AlertItSupport;
import com.roucoux.cairn.kafka.RefreshCompletedEvents;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.apache.avro.specific.SpecificRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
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
class AlertRoundTripIT {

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

    @MockitoBean
    private YahooQuoteAdapter yahoo;

    @Autowired
    private ObjectProvider<RefreshQuotesUseCase> refreshQuotes;

    @Autowired
    private KafkaTemplate<String, SpecificRecord> kafkaTemplate;

    @Autowired
    private KafkaListenerEndpointRegistry registry;

    @Autowired
    private ConsumerFactory<Object, Object> consumerFactory;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SaveAccountPort saveAccount;

    @Autowired
    private SaveInstrumentPort saveInstrument;

    @Autowired
    private SaveHoldingPort saveHolding;

    @Autowired
    private AlertStatePort alertState;

    @Autowired
    private TelegramLinkPort telegramLink;

    @BeforeEach
    void seedAPortfolioNinetyFourPercentOfItsStoredPeak() {
        jdbc.execute("delete from holdings");
        jdbc.execute("delete from quotes");
        jdbc.execute("delete from accounts");
        jdbc.execute("delete from instruments");
        jdbc.execute("delete from alert_state");
        jdbc.execute("delete from intraday_valuations");
        Account account =
                saveAccount.save(new Account(UUID.randomUUID(), "Contoso brokerage", AccountType.CTO, "Contoso"));
        Instrument cash = saveInstrument.save(new Instrument(
                UUID.randomUUID(), "Euro cash", null, "EUR", AssetClass.CASH, PriceSource.MANUAL, "EUR", null));
        saveHolding.save(new Holding(
                UUID.randomUUID(),
                account.id(),
                cash.id(),
                new BigDecimal("9400"),
                null,
                Instant.parse("2026-01-02T10:00:00Z")));
        alertState.save(new AlertState(
                Instant.parse("2026-01-02T10:00:00Z"),
                new BigDecimal("10000.0000"),
                Instant.parse("2026-01-02T10:00:00Z"),
                0,
                null,
                LocalDate.parse("2026-01-02"),
                0,
                0,
                null));
    }

    @Test
    void aSixPercentDrawdownReachesTheNotifierAndAdvancesTheTier() {
        telegramLink.save(new TelegramLink(new LinkedChat(4242L, "Alex", Instant.parse("2026-01-01T09:00:00Z")), null));
        awaitTheThreeListeners();

        kafkaTemplate.send(Topics.PORTFOLIO, RefreshCompletedEvents.sample());

        ArgumentCaptor<Alert> alert = ArgumentCaptor.forClass(Alert.class);
        verify(sendNotification, timeout(30_000)).send(any(Recipient.class), alert.capture());
        assertThat(alert.getValue()).isInstanceOfSatisfying(DrawdownAlert.class, drawdown -> {
            assertThat(drawdown.tierPercent()).isEqualTo(5);
            assertThat(drawdown.total()).isEqualByComparingTo("9400");
            assertThat(drawdown.peak()).isEqualByComparingTo("10000");
            assertThat(drawdown.drawdownRatio()).isEqualByComparingTo("0.06");
        });
        assertThat(jdbc.queryForObject("select drawdown_tier from alert_state", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void withoutALinkedChatNothingIsSentAndNothingIsDeadLettered() {
        telegramLink.save(TelegramLink.NONE);
        awaitTheThreeListeners();

        long alertsBefore = AlertItSupport.endOffset(kafka.getBootstrapServers(), Topics.ALERTS);
        kafkaTemplate.send(Topics.PORTFOLIO, RefreshCompletedEvents.sample());

        AlertItSupport.awaitUntil(
                () -> Integer.valueOf(1)
                        .equals(jdbc.queryForObject("select drawdown_tier from alert_state", Integer.class)),
                "the drawdown tier never advanced");
        AlertItSupport.awaitGroupCaughtUpPast(
                kafka.getBootstrapServers(), "cairn-alert-notifier", Topics.ALERTS, alertsBefore);
        verifyNoInteractions(sendNotification);
        assertThat(AlertItSupport.readFrom(
                        consumerFactory, Topics.ALERTS_DLT, true, Duration.ofSeconds(3), record -> true))
                .isEmpty();
    }

    @Test
    void anAdjustmentThenAValuationFiresNothing() {
        telegramLink.save(new TelegramLink(new LinkedChat(4242L, "Alex", Instant.parse("2026-01-01T09:00:00Z")), null));
        awaitTheThreeListeners();

        kafkaTemplate.send(
                Topics.PORTFOLIO,
                PortfolioAdjustedEvent.newBuilder()
                        .setMetadata(EventMetadata.newBuilder()
                                .setId(UUID.randomUUID())
                                .setOccurredAt(Instant.parse("2026-01-02T10:30:00Z"))
                                .setSource("cairn-api")
                                .build())
                        .setAt(Instant.parse("2026-01-02T10:30:00Z"))
                        .setTotalBefore(new BigDecimal("10000.0000"))
                        .setDelta(new BigDecimal("-600.0000"))
                        .build());
        kafkaTemplate.send(Topics.PORTFOLIO, RefreshCompletedEvents.sample());

        AlertItSupport.awaitUntil(
                () -> jdbc.queryForObject("select count(*) from alert_state where peak_eur = 9400", Integer.class)
                                .equals(1)
                        && jdbc.queryForObject("select last_adjusted_at is not null from alert_state", Boolean.class)
                                .equals(true)
                        && jdbc.queryForObject(
                                        "select last_evaluated_at > timestamptz '2026-01-02 10:00:00+00' from alert_state",
                                        Boolean.class)
                                .equals(true),
                "the adjustment and the valuation were never both applied");
        verifyNoInteractions(sendNotification);
        assertThat(jdbc.queryForObject("select drawdown_tier from alert_state", Integer.class))
                .isZero();
    }

    @Test
    void aFirstQuoteOfANewLineFiresNothing() {
        telegramLink.save(new TelegramLink(new LinkedChat(4242L, "Alex", Instant.parse("2026-01-01T09:00:00Z")), null));
        jdbc.update("update alert_state set peak_eur = 9500");
        Account account =
                saveAccount.save(new Account(UUID.randomUUID(), "Northwind ISA", AccountType.CTO, "Northwind"));
        Instrument etf = saveInstrument.save(new Instrument(
                UUID.randomUUID(),
                "Woodgrove World ETF",
                null,
                "EUR",
                AssetClass.ETF,
                PriceSource.YAHOO,
                "WGW.PA",
                null));
        saveHolding.save(
                new Holding(UUID.randomUUID(), account.id(), etf.id(), new BigDecimal("10"), null, Instant.now()));
        when(yahoo.supports(PriceSource.YAHOO)).thenReturn(true);
        when(yahoo.fetch(any(Instrument.class)))
                .thenReturn(new Quote(
                        etf.id(), LocalDate.now(), new BigDecimal("100"), "EUR", PriceSource.YAHOO, Instant.now()));
        awaitTheThreeListeners();

        refreshQuotes.getObject().refreshAll(Set.of(AssetClass.ETF), RefreshTrigger.SCHEDULER);

        AlertItSupport.awaitUntil(
                () -> jdbc.queryForObject("select peak_eur between 10510 and 10511 from alert_state", Boolean.class)
                                .equals(true)
                        && jdbc.queryForObject(
                                        "select last_evaluated_at > timestamptz '2026-01-02 10:00:00+00' from alert_state",
                                        Boolean.class)
                                .equals(true),
                "the first quote was never counted as an adjustment and evaluated");
        verifyNoInteractions(sendNotification);
        assertThat(jdbc.queryForObject("select drawdown_tier from alert_state", Integer.class))
                .isZero();
    }

    private void awaitTheThreeListeners() {
        AlertItSupport.awaitAssignment(registry, "cairn-valuation");
        AlertItSupport.awaitAssignment(registry, "cairn-alerts");
        AlertItSupport.awaitAssignment(registry, "cairn-alert-notifier");
    }
}
