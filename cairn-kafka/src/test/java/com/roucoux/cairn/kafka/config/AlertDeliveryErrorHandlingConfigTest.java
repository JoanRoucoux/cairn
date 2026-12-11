package com.roucoux.cairn.kafka.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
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
}
