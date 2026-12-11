package com.roucoux.cairn.infrastructure.transaction;

import com.roucoux.cairn.domain.port.in.ManageAccountUseCase;
import com.roucoux.cairn.domain.service.PortfolioAdjustmentService;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AccountDeletionTransaction {

    private final ManageAccountUseCase manageAccount;
    private final PortfolioAdjustmentService adjustments;

    AccountDeletionTransaction(ManageAccountUseCase manageAccount, PortfolioAdjustmentService adjustments) {
        this.manageAccount = manageAccount;
        this.adjustments = adjustments;
    }

    @Transactional
    public void run(UUID id) {
        adjustments.measure(() -> manageAccount.delete(id));
    }
}
