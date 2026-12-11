package com.roucoux.cairn.infrastructure.transaction;

import com.roucoux.cairn.domain.port.in.SetCashBalanceUseCase;
import com.roucoux.cairn.domain.service.PortfolioAdjustmentService;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class CashBalanceTransaction {

    private final SetCashBalanceUseCase setCashBalance;
    private final PortfolioAdjustmentService adjustments;

    CashBalanceTransaction(SetCashBalanceUseCase setCashBalance, PortfolioAdjustmentService adjustments) {
        this.setCashBalance = setCashBalance;
        this.adjustments = adjustments;
    }

    @Transactional
    public void run(UUID accountId, BigDecimal amount) {
        adjustments.measure(() -> setCashBalance.setCashBalance(accountId, amount));
    }
}
