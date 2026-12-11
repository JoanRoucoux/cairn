package com.roucoux.cairn.adapter.persistence.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.IntradayValuation;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@TestPropertySource(
        properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.datasource.hikari.connection-timeout=250"})
@Import(ValuationPersistenceAdapter.class)
class ValuationPersistenceAdapterIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired
    ValuationPersistenceAdapter valuations;

    @Test
    void replacesTheValuationOfAMinuteInsteadOfDuplicatingIt() {
        Instant at = Instant.parse("2026-09-24T13:47:00Z");
        valuations.upsert(new IntradayValuation(at, new BigDecimal("25950.0000")));

        valuations.upsert(new IntradayValuation(at, new BigDecimal("26000.0000")));

        assertThat(valuations.findBetween(at, at.plus(Duration.ofMinutes(1))))
                .hasSize(1)
                .extracting(IntradayValuation::totalEur)
                .containsExactly(new BigDecimal("26000.0000"));
    }

    @Test
    void replacesTheTotalOfAnExistingPoint() {
        Instant at = Instant.parse("2026-09-24T13:48:00Z");
        valuations.upsert(new IntradayValuation(at, new BigDecimal("1.0000")));

        valuations.upsert(new IntradayValuation(at, new BigDecimal("2.5000")));

        assertThat(valuations.findBetween(at, at.plus(Duration.ofMinutes(1))))
                .singleElement()
                .satisfies(point -> assertThat(point.totalEur()).isEqualByComparingTo("2.5"));
    }

    @Test
    void findsPointsSortedAscendingWithFromIncludedAndToExcluded() {
        Instant first = Instant.parse("2026-09-24T13:45:00Z");
        Instant second = Instant.parse("2026-09-24T13:46:00Z");
        Instant outOfRange = Instant.parse("2026-09-24T13:50:00Z");
        valuations.upsert(new IntradayValuation(second, new BigDecimal("100")));
        valuations.upsert(new IntradayValuation(first, new BigDecimal("90")));
        valuations.upsert(new IntradayValuation(outOfRange, new BigDecimal("200")));

        assertThat(valuations.findBetween(first, second))
                .extracting(IntradayValuation::at)
                .containsExactly(first);
    }

    @Test
    void aPointAtTheUpperBoundIsNotIncluded() {
        Instant startOfDay = Instant.parse("2026-09-24T00:00:00Z");
        Instant startOfNextDay = Instant.parse("2026-09-25T00:00:00Z");
        valuations.upsert(new IntradayValuation(startOfNextDay, new BigDecimal("100")));

        assertThat(valuations.findBetween(startOfDay, startOfNextDay)).isEmpty();
    }

    @Test
    void aPointAtTheLowerBoundIsIncluded() {
        Instant startOfDay = Instant.parse("2026-09-24T00:00:00Z");
        Instant startOfNextDay = Instant.parse("2026-09-25T00:00:00Z");
        valuations.upsert(new IntradayValuation(startOfDay, new BigDecimal("100")));

        assertThat(valuations.findBetween(startOfDay, startOfNextDay))
                .extracting(IntradayValuation::at)
                .containsExactly(startOfDay);
    }

    @Test
    void findHighestBeforeExcludesTheGivenInstantAndLater() {
        Instant early = Instant.parse("2026-09-24T13:45:00Z");
        Instant middle = Instant.parse("2026-09-24T13:46:00Z");
        Instant bound = Instant.parse("2026-09-24T13:47:00Z");
        valuations.upsert(new IntradayValuation(early, new BigDecimal("90")));
        valuations.upsert(new IntradayValuation(middle, new BigDecimal("100")));
        valuations.upsert(new IntradayValuation(bound, new BigDecimal("500")));
        valuations.upsert(new IntradayValuation(bound.plus(Duration.ofMinutes(1)), new BigDecimal("900")));

        assertThat(valuations.findHighestBefore(bound)).hasValueSatisfying(highest -> {
            assertThat(highest.at()).isEqualTo(middle);
            assertThat(highest.totalEur()).isEqualByComparingTo("100");
        });
    }

    @Test
    void findHighestBeforeReturnsTheEarliestInstantOnATie() {
        Instant first = Instant.parse("2026-09-24T13:45:00Z");
        Instant second = Instant.parse("2026-09-24T13:46:00Z");
        Instant third = Instant.parse("2026-09-24T13:47:00Z");
        Instant bound = Instant.parse("2026-09-24T13:48:00Z");
        valuations.upsert(new IntradayValuation(third, new BigDecimal("100")));
        valuations.upsert(new IntradayValuation(first, new BigDecimal("100")));
        valuations.upsert(new IntradayValuation(second, new BigDecimal("100")));

        assertThat(valuations.findHighestBefore(bound))
                .hasValueSatisfying(highest -> assertThat(highest.at()).isEqualTo(first));
    }

    @Test
    void findHighestBeforeIsEmptyWhenNothingPrecedesTheInstant() {
        Instant at = Instant.parse("2026-09-24T13:45:00Z");
        valuations.upsert(new IntradayValuation(at, new BigDecimal("90")));

        assertThat(valuations.findHighestBefore(at)).isEmpty();
    }

    @Test
    void deletesOnlyPointsStrictlyBeforeTheCutoff() {
        Instant kept = Instant.parse("2026-09-24T13:47:00Z");
        Instant removed = Instant.parse("2026-08-25T13:47:00Z");
        valuations.upsert(new IntradayValuation(kept, new BigDecimal("100")));
        valuations.upsert(new IntradayValuation(removed, new BigDecimal("50")));

        valuations.deleteBefore(kept);

        assertThat(valuations.findBetween(Instant.EPOCH, kept.plus(Duration.ofMinutes(1))))
                .extracting(IntradayValuation::at)
                .containsExactly(kept);
    }
}
