package com.roucoux.cairn.domain.service;

import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;
import com.roucoux.cairn.domain.port.in.GetPortfolioUseCase;
import com.roucoux.cairn.domain.port.out.PublishEventPort;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.function.Supplier;

public class PortfolioAdjustmentService {

    private final GetPortfolioUseCase getPortfolio;
    private final PublishEventPort publishEvent;
    private final Clock clock;

    public PortfolioAdjustmentService(GetPortfolioUseCase getPortfolio, PublishEventPort publishEvent, Clock clock) {
        this.getPortfolio = getPortfolio;
        this.publishEvent = publishEvent;
        this.clock = clock;
    }

    public <T> T measure(Supplier<T> edit) {
        BigDecimal before = total();
        T result = edit.get();
        BigDecimal difference = total().subtract(before);
        if (difference.signum() != 0) {
            publishEvent.publish(new PortfolioAdjusted(clock.instant(), before, difference));
        }
        return result;
    }

    public void measure(Runnable edit) {
        measure(() -> {
            edit.run();
            return null;
        });
    }

    private BigDecimal total() {
        return getPortfolio.get().total().amount();
    }
}
