package com.roucoux.cairn.infrastructure.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.Holding;
import com.roucoux.cairn.domain.model.Money;
import com.roucoux.cairn.domain.model.NewInstrument;
import com.roucoux.cairn.domain.model.Portfolio;
import com.roucoux.cairn.domain.model.PriceSource;
import com.roucoux.cairn.domain.port.in.ManageHoldingUseCase;
import com.roucoux.cairn.domain.service.PortfolioAdjustmentService;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

class HoldingTransactionTest {

    private static final UUID ACCOUNT_ID = UUID.randomUUID();
    private static final UUID INSTRUMENT_ID = UUID.randomUUID();

    private final ManageHoldingUseCase manageHolding = mock(ManageHoldingUseCase.class);
    private final PortfolioAdjustmentService adjustments = new PortfolioAdjustmentService(
            () -> new Portfolio(
                    Money.zeroEur(), Money.zeroEur(), Optional.empty(), List.of(), List.of(), List.of(), 0, 0, 0),
            event -> {},
            Clock.systemUTC());
    private final HoldingTransaction transaction = new HoldingTransaction(manageHolding, adjustments);

    @Test
    void createsOnAnExistingInstrumentThroughTheUseCase() {
        Holding holding =
                new Holding(UUID.randomUUID(), ACCOUNT_ID, INSTRUMENT_ID, BigDecimal.ONE, null, Instant.EPOCH);
        when(manageHolding.create(ACCOUNT_ID, INSTRUMENT_ID, BigDecimal.ONE, null))
                .thenReturn(holding);

        assertThat(transaction.create(ACCOUNT_ID, INSTRUMENT_ID, BigDecimal.ONE, null))
                .isSameAs(holding);
    }

    @Test
    void createsOnANewInstrumentThroughTheUseCase() {
        NewInstrument instrument = new NewInstrument(
                "Woodgrove Notes", AssetClass.BOND, PriceSource.MANUAL, null, null, null, BigDecimal.TEN);
        Holding holding =
                new Holding(UUID.randomUUID(), ACCOUNT_ID, INSTRUMENT_ID, BigDecimal.ONE, null, Instant.EPOCH);
        when(manageHolding.createWithNewInstrument(ACCOUNT_ID, instrument, BigDecimal.ONE, null))
                .thenReturn(holding);

        assertThat(transaction.createWithNewInstrument(ACCOUNT_ID, instrument, BigDecimal.ONE, null))
                .isSameAs(holding);
    }

    @Test
    void deletesThroughTheUseCase() {
        transaction.delete(INSTRUMENT_ID);

        verify(manageHolding).delete(INSTRUMENT_ID);
    }

    @Test
    void sellsThroughTheUseCase() {
        when(manageHolding.sell(INSTRUMENT_ID, BigDecimal.ONE)).thenReturn(Optional.empty());

        assertThat(transaction.sell(INSTRUMENT_ID, BigDecimal.ONE)).isEmpty();
    }

    @Test
    void updatesThroughTheUseCase() {
        Holding holding = new Holding(
                UUID.randomUUID(), ACCOUNT_ID, INSTRUMENT_ID, BigDecimal.TEN, BigDecimal.ONE, Instant.EPOCH);
        when(manageHolding.update(INSTRUMENT_ID, BigDecimal.TEN, BigDecimal.ONE))
                .thenReturn(holding);

        assertThat(transaction.update(INSTRUMENT_ID, BigDecimal.TEN, BigDecimal.ONE))
                .isSameAs(holding);
    }

    @Test
    void buysThroughTheUseCase() {
        Holding holding = new Holding(
                UUID.randomUUID(), ACCOUNT_ID, INSTRUMENT_ID, BigDecimal.TEN, BigDecimal.ONE, Instant.EPOCH);
        when(manageHolding.buy(INSTRUMENT_ID, BigDecimal.TEN, BigDecimal.ONE)).thenReturn(holding);

        assertThat(transaction.buy(INSTRUMENT_ID, BigDecimal.TEN, BigDecimal.ONE))
                .isSameAs(holding);
    }

    @Test
    void everyWriteRunsInsideATransaction() {
        assertThat(Arrays.stream(HoldingTransaction.class.getDeclaredMethods())
                        .filter(method -> Modifier.isPublic(method.getModifiers()))
                        .allMatch(method -> method.isAnnotationPresent(Transactional.class)))
                .isTrue();
    }
}
