package com.roucoux.cairn.infrastructure.transaction;

import com.roucoux.cairn.domain.model.Holding;
import com.roucoux.cairn.domain.model.NewInstrument;
import com.roucoux.cairn.domain.port.in.ManageHoldingUseCase;
import com.roucoux.cairn.domain.service.PortfolioAdjustmentService;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class HoldingTransaction {

    private final ManageHoldingUseCase manageHolding;
    private final PortfolioAdjustmentService adjustments;

    HoldingTransaction(ManageHoldingUseCase manageHolding, PortfolioAdjustmentService adjustments) {
        this.manageHolding = manageHolding;
        this.adjustments = adjustments;
    }

    @Transactional
    public Holding create(UUID accountId, UUID instrumentId, BigDecimal quantity, BigDecimal averageCost) {
        return adjustments.measure(() -> manageHolding.create(accountId, instrumentId, quantity, averageCost));
    }

    @Transactional
    public Holding createWithNewInstrument(
            UUID accountId, NewInstrument instrument, BigDecimal quantity, BigDecimal averageCost) {
        return adjustments.measure(
                () -> manageHolding.createWithNewInstrument(accountId, instrument, quantity, averageCost));
    }

    @Transactional
    public Holding update(UUID id, BigDecimal quantity, BigDecimal averageCost) {
        return adjustments.measure(() -> manageHolding.update(id, quantity, averageCost));
    }

    @Transactional
    public Holding buy(UUID id, BigDecimal quantity, BigDecimal unitPrice) {
        return adjustments.measure(() -> manageHolding.buy(id, quantity, unitPrice));
    }

    @Transactional
    public void delete(UUID id) {
        adjustments.measure(() -> manageHolding.delete(id));
    }

    @Transactional
    public Optional<Holding> sell(UUID id, BigDecimal quantity) {
        return adjustments.measure(() -> manageHolding.sell(id, quantity));
    }
}
