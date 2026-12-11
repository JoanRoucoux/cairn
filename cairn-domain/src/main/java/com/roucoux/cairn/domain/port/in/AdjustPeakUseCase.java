package com.roucoux.cairn.domain.port.in;

import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;

public interface AdjustPeakUseCase {

    void adjust(PortfolioAdjusted adjustment);
}
