package com.roucoux.cairn.adapter.persistence.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.AlertState;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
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
@Import(AlertStatePersistenceAdapter.class)
class AlertStatePersistenceAdapterIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired
    AlertStatePersistenceAdapter alertState;

    @Test
    void loadIsEmptyBeforeTheFirstSave() {
        assertThat(alertState.load()).isEmpty();
    }

    @Test
    void saveThenLoadReturnsTheSameState() {
        AlertState state = new AlertState(
                Instant.parse("2026-12-10T09:15:00Z"),
                new BigDecimal("125000.5000"),
                Instant.parse("2026-12-01T10:00:00Z"),
                2,
                null,
                LocalDate.of(2026, 12, 10),
                1,
                0,
                Instant.parse("2026-12-10T08:00:00Z"));

        alertState.save(state);

        assertThat(alertState.load()).contains(state);
    }

    @Test
    void aSecondSaveReplacesTheRow() {
        AlertState first = new AlertState(
                Instant.parse("2026-12-10T09:15:00Z"),
                new BigDecimal("100000.0000"),
                Instant.parse("2026-12-01T10:00:00Z"),
                1,
                LocalDate.of(2026, 12, 9),
                LocalDate.of(2026, 12, 10),
                0,
                1,
                null);
        AlertState second = new AlertState(
                Instant.parse("2026-12-10T09:30:00Z"),
                new BigDecimal("101000.0000"),
                Instant.parse("2026-12-10T09:30:00Z"),
                0,
                LocalDate.of(2026, 12, 10),
                LocalDate.of(2026, 12, 10),
                1,
                0,
                null);
        alertState.save(first);

        alertState.save(second);

        assertThat(alertState.load()).contains(second);
    }
}
