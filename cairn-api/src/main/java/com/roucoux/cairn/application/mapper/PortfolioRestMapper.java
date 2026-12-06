package com.roucoux.cairn.application.mapper;

import com.roucoux.cairn.domain.model.Allocation;
import com.roucoux.cairn.domain.model.ImportReport;
import com.roucoux.cairn.domain.model.Money;
import com.roucoux.cairn.domain.model.Portfolio;
import com.roucoux.cairn.domain.model.ValuedHolding;
import com.roucoux.cairn.generated.model.AllocationResponse;
import com.roucoux.cairn.generated.model.ImportReportResponse;
import com.roucoux.cairn.generated.model.PortfolioResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Component;

@Component
public class PortfolioRestMapper {

    private static final int AMOUNT_SCALE = 2;
    private static final int RATIO_SCALE = 6;

    private final Clock clock;
    private final HoldingRestMapper holdingRestMapper;

    public PortfolioRestMapper(Clock clock, HoldingRestMapper holdingRestMapper) {
        this.clock = clock;
        this.holdingRestMapper = holdingRestMapper;
    }

    public PortfolioResponse toResponse(Portfolio portfolio) {
        PortfolioResponse response = new PortfolioResponse();
        response.setTotalEur(amount(portfolio.total()));
        response.setDayChangeEur(amount(portfolio.dayChange()));
        response.setDayChangeRatio(ratio(portfolio.dayChange().amount(), previousTotal(portfolio)));
        portfolio.unrealizedGain().ifPresent(gain -> {
            response.setUnrealizedGainEur(amount(gain));
            response.setUnrealizedGainRatio(ratio(gain.amount(), costBasisTotal(portfolio, gain)));
        });
        response.setStaleCount(portfolio.staleCount());
        response.setUnvaluedCount(portfolio.unvaluedCount());
        response.setNonEurCount(portfolio.nonEurCount());
        response.setSessionDate(portfolio.sessionDate());
        response.setGeneratedAt(OffsetDateTime.now(clock));
        response.setByAssetClass(
                portfolio.byAssetClass().stream().map(this::toAllocation).toList());
        response.setByAccount(
                portfolio.byAccount().stream().map(this::toAllocation).toList());
        response.setHoldings(
                portfolio.holdings().stream().map(holdingRestMapper::toResponse).toList());
        return response;
    }

    private AllocationResponse toAllocation(Allocation allocation) {
        AllocationResponse response = new AllocationResponse();
        response.setLabel(allocation.label());
        response.setValueEur(amount(allocation.value()));
        response.setShare(share(allocation.share()));
        return response;
    }

    public ImportReportResponse toResponse(ImportReport report) {
        ImportReportResponse response = new ImportReportResponse();
        response.setAccountsCreated(report.accountsCreated());
        response.setInstrumentsCreated(report.instrumentsCreated());
        response.setHoldingsCreated(report.holdingsCreated());
        response.setHoldingsUpdated(report.holdingsUpdated());
        return response;
    }

    private static BigDecimal previousTotal(Portfolio portfolio) {
        return portfolio.holdings().stream()
                .filter(line ->
                        line.marketValue().isPresent() && line.previousQuote().isPresent())
                .map(PortfolioRestMapper::previousValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal previousValue(ValuedHolding line) {
        return line.holding()
                .quantity()
                .multiply(line.previousQuote().orElseThrow().price());
    }

    private static BigDecimal costBasisTotal(Portfolio portfolio, Money unrealizedGain) {
        return portfolio.total().amount().subtract(unrealizedGain.amount());
    }

    private static BigDecimal ratio(BigDecimal numerator, BigDecimal denominator) {
        return denominator.signum() == 0 ? null : numerator.divide(denominator, RATIO_SCALE, RoundingMode.HALF_UP);
    }

    static BigDecimal share(BigDecimal share) {
        return share.setScale(RATIO_SCALE, RoundingMode.HALF_UP);
    }

    static BigDecimal amount(Money money) {
        return scaledAmount(money.amount());
    }

    private static BigDecimal scaledAmount(BigDecimal amount) {
        return amount.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
    }
}
