package com.roucoux.cairn.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.roucoux.cairn.domain.model.Money;
import com.roucoux.cairn.domain.model.Portfolio;
import com.roucoux.cairn.domain.model.event.DomainEvent;
import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PortfolioAdjustmentServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-10T10:00:00Z");

    private BigDecimal total = new BigDecimal("1000");
    private final List<DomainEvent> published = new ArrayList<>();
    private final PortfolioAdjustmentService service = new PortfolioAdjustmentService(
            () -> new Portfolio(
                    Money.eur(total), Money.zeroEur(), Optional.empty(), List.of(), List.of(), List.of(), 0, 0, 0),
            published::add,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void measurePublishesTheDifference() {
        service.measure(() -> total = new BigDecimal("1500"));

        assertThat(published)
                .singleElement()
                .isEqualTo(new PortfolioAdjusted(NOW, new BigDecimal("1000"), new BigDecimal("500")));
    }

    @Test
    void aZeroDifferenceIsNotPublished() {
        service.measure(() -> total = new BigDecimal("1000.00"));

        assertThat(published).isEmpty();
    }

    @Test
    void aFailingEditPublishesNothingAndRethrows() {
        assertThatThrownBy(() -> service.measure(() -> {
                    total = new BigDecimal("1500");
                    throw new IllegalStateException("refused");
                }))
                .isInstanceOf(IllegalStateException.class);

        assertThat(published).isEmpty();
    }

    @Test
    void measureReturnsTheEditResult() {
        String result = service.measure(() -> {
            total = new BigDecimal("900");
            return "done";
        });

        assertThat(result).isEqualTo("done");
        assertThat(published)
                .singleElement()
                .isEqualTo(new PortfolioAdjusted(NOW, new BigDecimal("1000"), new BigDecimal("-100")));
    }
}
